/* Active meteor showers and a sketch of each radiant.
 * Polls /api/meteor-showers. Streaks follow the zenithal hourly rate.
 * They are a drawing, not a count of meteors overhead.
 */
(function () {
  'use strict';

  var POLL_MS = 30 * 60 * 1000;
  var URL = '/api/meteor-showers';

  var report = null;
  var chosen = null;
  var paused = false;
  var userSet = false;
  var meteors = [];
  var spawnAcc = 0;
  var raf = 0;
  var field = [];
  var fieldKey = '';
  var viewW = 0;
  var viewH = 0;
  var canvas = null;
  var ctx = null;

  function tr(key) {
    if (!window.I18n) return key;
    return I18n.t.apply(I18n, arguments);
  }

  function plural(key, n) {
    if (window.I18n && I18n.plural) return I18n.plural(key, n);
    return String(n);
  }

  function lang() {
    return window.I18n ? I18n.lang : undefined;
  }

  function motionReduced() {
    return window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  function hash(text) {
    var h = 2166136261;
    var s = String(text || '');
    for (var i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function mulberry32(seed) {
    var a = seed >>> 0;
    return function () {
      a |= 0;
      a = a + 0x6D2B79F5 | 0;
      var t = Math.imul(a ^ a >>> 15, 1 | a);
      t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t;
      return ((t ^ t >>> 14) >>> 0) / 4294967296;
    };
  }

  function showers() {
    return report && report.showers ? report.showers : [];
  }

  function find(id) {
    var list = showers();
    for (var i = 0; i < list.length; i++) {
      if (list[i] && list[i].id === id) return list[i];
    }
    return null;
  }

  function current() {
    return find(chosen) || showers()[0] || null;
  }

  function cardShown() {
    var card = document.getElementById('card-radiant');
    return !!(card && !card.hidden && !card.classList.contains('is-layout-hidden'));
  }

  function dayLabel(iso, withYear) {
    var match = String(iso || '').match(/^(\d{4})-(\d{2})-(\d{2})/);
    if (!match) return '';
    var date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
    var opts = { day: 'numeric', month: 'short', timeZone: 'UTC' };
    if (withYear) opts.year = 'numeric';
    return new Intl.DateTimeFormat(lang(), opts).format(date);
  }

  function showerName(shower) {
    var key = 'shower_' + shower.id;
    var name = tr(key);
    return name === key ? shower.name : name;
  }

  function statusLabel(status) {
    var key = 'rad_status_' + status;
    var text = tr(key);
    return text === key ? status : text;
  }

  function moonWord(rating) {
    var key = 'rad_moon_' + rating;
    var text = tr(key);
    return text === key ? rating : text;
  }

  function whenText(shower) {
    if (shower.daysToPeak === 0) return tr('rad_peak_tonight');
    if (shower.status === 'upcoming') {
      if (shower.daysUntilActive <= 1) return tr('rad_starts_tomorrow');
      return plural('rad_starts_in', shower.daysUntilActive);
    }
    if (shower.daysToPeak === 1) return tr('rad_peak_tomorrow');
    if (shower.daysToPeak > 1) return plural('rad_peak_in', shower.daysToPeak);
    if (shower.daysRemaining <= 0) return tr('rad_ends_tonight');
    return plural('rad_peak_ago', -shower.daysToPeak);
  }

  function intervalFor(zhr) {
    var z = Math.max(1, Number(zhr) || 1);
    return Math.max(180, 2200 / Math.pow(z, 0.55));
  }

  function tangent(raDeg, decDeg, ra0, dec0) {
    var toR = Math.PI / 180;
    var a = raDeg * toR;
    var d = decDeg * toR;
    var a0 = ra0 * toR;
    var d0 = dec0 * toR;
    var cosc = Math.sin(d0) * Math.sin(d) + Math.cos(d0) * Math.cos(d) * Math.cos(a - a0);
    if (cosc <= 0.08) return null;
    return {
      x: Math.cos(d) * Math.sin(a - a0) / cosc,
      y: (Math.cos(d0) * Math.sin(d) - Math.sin(d0) * Math.cos(d) * Math.cos(a - a0)) / cosc
    };
  }

  function project(shower) {
    var centerDec = Math.max(-68, Math.min(68, Number(shower.radiantDecDeg) - 16));
    var centerRa = Number(shower.radiantRaDeg);
    var raw = [];
    (shower.guideStars || []).forEach(function (star) {
      if (!star) return;
      var t = tangent(star.raDeg, star.decDeg, centerRa, centerDec);
      if (!t) return;
      raw.push({ name: star.name, mag: Number(star.magnitude), t: t });
    });
    var radiantT = tangent(shower.radiantRaDeg, shower.radiantDecDeg, centerRa, centerDec) || { x: 0, y: 0 };
    var maxX = Math.max(0.18, Math.abs(radiantT.x));
    var maxY = Math.max(0.18, Math.abs(radiantT.y));
    raw.forEach(function (star) {
      maxX = Math.max(maxX, Math.abs(star.t.x));
      maxY = Math.max(maxY, Math.abs(star.t.y));
    });
    var scale = Math.min((viewW * 0.5 - 28) / maxX, (viewH * 0.34) / maxY);
    function place(t) {
      return { x: viewW * 0.5 + t.x * scale, y: viewH * 0.5 - t.y * scale };
    }
    return {
      radiant: place(radiantT),
      stars: raw.map(function (star) {
        var p = place(star.t);
        return { name: star.name, mag: star.mag, x: p.x, y: p.y };
      })
    };
  }

  function ensureField(shower) {
    var key = (shower ? shower.id : 'sky') + ':' + Math.round(viewW) + 'x' + Math.round(viewH);
    if (key === fieldKey) return;
    fieldKey = key;
    var rng = mulberry32(hash(shower ? shower.id : 'sky'));
    var count = Math.max(90, Math.min(380, Math.round((viewW * viewH) / 2600)));
    field = [];
    for (var i = 0; i < count; i++) {
      field.push({
        x: rng(),
        y: rng() * 0.86,
        r: rng() < 0.08 ? 1.15 : (rng() < 0.3 ? 0.8 : 0.45),
        a: 0.25 + rng() * 0.65
      });
    }
  }

  function starRadius(mag) {
    if (mag < 0.2) return 2.15;
    if (mag < 1) return 1.8;
    if (mag < 1.6) return 1.5;
    if (mag < 2.5) return 1.25;
    return 1.05;
  }

  function horizonY(x) {
    return viewH * 0.905
      - Math.sin(x * 0.012 + 0.5) * viewH * 0.011
      - Math.sin(x * 0.0037) * viewH * 0.018;
  }

  function drawHorizon() {
    ctx.beginPath();
    ctx.moveTo(0, viewH);
    var steps = 40;
    for (var i = 0; i <= steps; i++) {
      var x = (viewW * i) / steps;
      ctx.lineTo(x, horizonY(x));
    }
    ctx.lineTo(viewW, viewH);
    ctx.closePath();
    ctx.fillStyle = '#04060c';
    ctx.fill();
    ctx.beginPath();
    ctx.moveTo(0, horizonY(0));
    for (var j = 1; j <= steps; j++) {
      var hx = (viewW * j) / steps;
      ctx.lineTo(hx, horizonY(hx));
    }
    ctx.strokeStyle = 'rgba(190, 202, 216, 0.28)';
    ctx.lineWidth = 1;
    ctx.stroke();
  }

  function drawLabels(stars) {
    var size = viewW > 720 ? 14 : 12;
    ctx.font = '500 ' + size + 'px system-ui, -apple-system, "Segoe UI", sans-serif';
    ctx.textBaseline = 'middle';
    ctx.shadowColor = 'rgba(0, 0, 0, 0.9)';
    ctx.shadowBlur = 3;
    ctx.fillStyle = '#f7f9fc';
    var placed = [];
    stars.forEach(function (star) {
      var width = ctx.measureText(star.name).width;
      var rightSide = star.x + 8 + width <= viewW - 8;
      var anchor = rightSide ? star.x + 8 : star.x - 8;
      var left = rightSide ? anchor : anchor - width;
      var y = star.y;
      var guard = 0;
      while (guard < 6 && placed.some(function (p) {
        return Math.abs(p.y - y) < size && left < p.right && left + width > p.left;
      })) {
        y += size;
        guard++;
      }
      placed.push({ y: y, left: left, right: left + width });
      ctx.textAlign = rightSide ? 'left' : 'right';
      ctx.fillText(star.name, anchor, y);
    });
    ctx.shadowBlur = 0;
  }

  function drawMeteors(origin) {
    meteors.forEach(function (m) {
      var x2 = origin.x + Math.cos(m.ang) * m.dist;
      var y2 = origin.y + Math.sin(m.ang) * m.dist;
      var x1 = origin.x + Math.cos(m.ang) * (m.dist - m.len);
      var y1 = origin.y + Math.sin(m.ang) * (m.dist - m.len);
      var grad = ctx.createLinearGradient(x1, y1, x2, y2);
      grad.addColorStop(0, 'rgba(255,255,255,0)');
      grad.addColorStop(1, m.fireball ? 'rgba(255, 244, 220, 0.98)' : 'rgba(255,255,255,0.92)');
      ctx.strokeStyle = grad;
      ctx.lineWidth = m.fireball ? 2.2 : 1.15;
      ctx.lineCap = 'round';
      ctx.beginPath();
      ctx.moveTo(x1, y1);
      ctx.lineTo(x2, y2);
      ctx.stroke();
      if (m.fireball) {
        var glow = ctx.createRadialGradient(x2, y2, 0, x2, y2, 16);
        glow.addColorStop(0, 'rgba(255, 236, 200, 0.95)');
        glow.addColorStop(0.45, 'rgba(255, 220, 160, 0.35)');
        glow.addColorStop(1, 'rgba(255, 220, 160, 0)');
        ctx.fillStyle = glow;
        ctx.beginPath();
        ctx.arc(x2, y2, 16, 0, Math.PI * 2);
        ctx.fill();
      }
    });
  }

  function draw() {
    if (!ctx || viewW < 2 || viewH < 2) return;
    var shower = current();
    var sky = ctx.createLinearGradient(0, 0, 0, viewH);
    sky.addColorStop(0, '#02030a');
    sky.addColorStop(0.62, '#07101c');
    sky.addColorStop(1, '#0b1424');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, viewW, viewH);

    ensureField(shower);
    field.forEach(function (star) {
      ctx.globalAlpha = star.a;
      ctx.fillStyle = '#fff';
      ctx.beginPath();
      ctx.arc(star.x * viewW, star.y * viewH, star.r, 0, Math.PI * 2);
      ctx.fill();
    });
    ctx.globalAlpha = 1;

    if (!shower) {
      drawHorizon();
      return;
    }
    var plot = project(shower);
    drawMeteors(plot.radiant);
    plot.stars.forEach(function (star) {
      var alpha = star.mag < 1.4 ? 1 : star.mag < 2.4 ? 0.92 : 0.78;
      ctx.fillStyle = 'rgba(255,255,255,' + alpha + ')';
      ctx.beginPath();
      ctx.arc(star.x, star.y, starRadius(star.mag), 0, Math.PI * 2);
      ctx.fill();
    });
    ctx.strokeStyle = 'rgba(255,255,255,0.88)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.arc(plot.radiant.x, plot.radiant.y, 6.5, 0, Math.PI * 2);
    ctx.stroke();
    ctx.fillStyle = '#fff';
    ctx.beginPath();
    ctx.arc(plot.radiant.x, plot.radiant.y, 1.5, 0, Math.PI * 2);
    ctx.fill();
    drawLabels(plot.stars);
    drawHorizon();
  }

  function spawn(shower) {
    var fast = Math.max(0, Math.min(1, (Number(shower.velocityKmS) || 30) / 70));
    var fireball = Math.random() < (shower.zhr >= 40 ? 0.09 : 0.045);
    var ang = Math.random() < 0.22
      ? Math.random() * Math.PI * 2
      : (0.08 + Math.random() * 0.84) * Math.PI;
    return {
      ang: ang,
      dist: 8 + Math.random() * 20,
      len: (fireball ? 76 : 40) + (1 - fast) * 28,
      speed: (0.1 + fast * 0.2) * (fireball ? 0.8 : 1),
      fireball: fireball
    };
  }

  function step(dt) {
    var shower = current();
    if (!shower) return;
    spawnAcc += dt;
    var every = intervalFor(shower.zhr);
    var guard = 0;
    while (spawnAcc >= every && meteors.length < 16 && guard < 4) {
      spawnAcc -= every;
      meteors.push(spawn(shower));
      guard++;
    }
    var limit = Math.hypot(viewW, viewH) + 40;
    for (var i = meteors.length - 1; i >= 0; i--) {
      meteors[i].dist += meteors[i].speed * dt;
      if (meteors[i].dist - meteors[i].len > limit) meteors.splice(i, 1);
    }
  }

  function stop() {
    if (raf) cancelAnimationFrame(raf);
    raf = 0;
  }

  function pump() {
    if (raf || paused || !cardShown() || !current()) return;
    var last = performance.now();
    function frame(now) {
      var dt = Math.min(50, now - last);
      last = now;
      if (paused || !cardShown()) {
        raf = 0;
        draw();
        return;
      }
      step(dt);
      draw();
      raf = requestAnimationFrame(frame);
    }
    raf = requestAnimationFrame(frame);
  }

  function fit() {
    if (!canvas) return;
    var rect = canvas.getBoundingClientRect();
    var dpr = Math.min(window.devicePixelRatio || 1, 2);
    viewW = Math.max(0, rect.width);
    viewH = Math.max(0, rect.height);
    var w = Math.max(2, Math.round(viewW * dpr));
    var h = Math.max(2, Math.round(viewH * dpr));
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w;
      canvas.height = h;
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    fieldKey = '';
  }

  function paintMotion() {
    var btn = document.getElementById('radiant-motion');
    if (!btn) return;
    btn.textContent = tr(paused ? 'rad_play' : 'rad_pause');
    btn.setAttribute('aria-pressed', paused ? 'false' : 'true');
  }

  function setText(id, text) {
    var node = document.getElementById(id);
    if (!node) return;
    node.textContent = text || '';
    node.hidden = !text;
  }

  function setMoon(id, key, shower, percent, rating) {
    var node = document.getElementById(id);
    if (!node) return;
    node.textContent = tr(key, percent, moonWord(rating));
    node.hidden = false;
    node.setAttribute('data-rating', rating || '');
  }

  function renderList(shower) {
    var list = document.getElementById('radiant-list');
    if (!list) return;
    var restoreFocus = list.contains(document.activeElement);
    var scroll = list.scrollTop;
    list.textContent = '';
    showers().forEach(function (item) {
      var li = document.createElement('li');
      var btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'radiant-pick' + (item.id === shower.id ? ' is-selected' : '');
      btn.setAttribute('aria-pressed', item.id === shower.id ? 'true' : 'false');
      var name = document.createElement('span');
      name.className = 'radiant-pick-name';
      name.textContent = showerName(item);
      var when = document.createElement('span');
      when.className = 'radiant-pick-when';
      when.textContent = statusLabel(item.status);
      btn.appendChild(name);
      btn.appendChild(when);
      btn.addEventListener('click', function () { select(item.id); });
      li.appendChild(btn);
      list.appendChild(li);
    });
    list.scrollTop = scroll;
    if (restoreFocus) {
      var selected = list.querySelector('.is-selected');
      if (selected) selected.focus();
    }
  }

  function render() {
    var shower = current();
    var detail = document.getElementById('radiant-detail');
    var empty = document.getElementById('radiant-empty');
    if (canvas) {
      var label = shower ? tr('rad_canvas_named', showerName(shower)) : tr('rad_canvas');
      canvas.setAttribute('aria-label', label);
    }
    if (!shower) {
      if (detail) detail.hidden = true;
      if (empty) empty.hidden = report ? true : empty.hidden;
      draw();
      return;
    }
    if (detail) detail.hidden = false;
    if (empty) empty.hidden = true;
    var name = document.getElementById('radiant-name');
    if (name) name.textContent = showerName(shower);
    var status = document.getElementById('radiant-status');
    if (status) {
      status.textContent = statusLabel(shower.status);
      status.setAttribute('data-status', shower.status || '');
    }
    setText('radiant-when', whenText(shower));
    setText('radiant-peak', tr('rad_peak', dayLabel(shower.peakDate, true)));
    setText('radiant-window', tr('rad_window', dayLabel(shower.activeStart, false), dayLabel(shower.activeEnd, false)));
    var constellation = tr('const_' + shower.constellation);
    setText('radiant-constellation', tr('meteor_radiant', constellation));
    setText('radiant-facts', tr('rad_facts', shower.zhr, shower.velocityKmS));
    setText('radiant-parent', tr('rad_parent', shower.parentBody));
    setMoon('radiant-moon', 'rad_moon_today', shower, shower.moonIlluminationPercent, shower.moonRating);
    setMoon('radiant-peak-moon', 'rad_moon_peak', shower, shower.peakMoonIlluminationPercent, shower.peakMoonRating);
    var hintKey = 'meteor_view_' + shower.viewingHint;
    var hint = tr(hintKey);
    setText('radiant-tip', hint === hintKey ? '' : hint);
    renderList(shower);
    paintMotion();
    draw();
  }

  function select(id) {
    if (!find(id) || chosen === id) return;
    chosen = id;
    meteors = [];
    spawnAcc = 0;
    fieldKey = '';
    render();
    pump();
  }

  function showEmpty() {
    var detail = document.getElementById('radiant-detail');
    var empty = document.getElementById('radiant-empty');
    if (detail) detail.hidden = true;
    if (empty) empty.hidden = false;
    draw();
  }

  function onData(body) {
    var data = body && body.data;
    if (!data || !data.showers || !data.showers.length) {
      if (!report) showEmpty();
      return;
    }
    report = data;
    if (!find(chosen)) chosen = data.highlightId;
    render();
    pump();
  }

  function onError() {
    if (!report) showEmpty();
  }

  function bind() {
    canvas = document.getElementById('radiant-sky');
    if (!canvas || !canvas.getContext) return;
    ctx = canvas.getContext('2d');
    paused = motionReduced();
    paintMotion();
    var motion = document.getElementById('radiant-motion');
    if (motion) {
      motion.addEventListener('click', function () {
        userSet = true;
        paused = !paused;
        paintMotion();
        if (paused) {
          stop();
          draw();
        } else {
          pump();
        }
      });
    }
    var query = window.matchMedia ? window.matchMedia('(prefers-reduced-motion: reduce)') : null;
    if (query && query.addEventListener) {
      query.addEventListener('change', function () {
        if (userSet) return;
        paused = query.matches;
        paintMotion();
        if (paused) {
          stop();
          draw();
        } else {
          pump();
        }
      });
    }
    if (window.ResizeObserver) {
      var frame = canvas.parentNode;
      if (frame) new ResizeObserver(function () { fit(); draw(); }).observe(frame);
    } else {
      window.addEventListener('resize', function () { fit(); draw(); });
    }
    document.addEventListener('orbitly:card-layout', function () {
      fit();
      draw();
      pump();
    });
    document.addEventListener('orbitly:translated', function () {
      paintMotion();
      render();
    });
    fit();
    draw();
    if (window.OrbitlyFeeds) {
      OrbitlyFeeds.poll(URL, { intervalMs: POLL_MS, onData: onData, onError: onError });
    } else {
      fetch(URL, { headers: { 'Accept': 'application/json' } })
        .then(function (res) {
          if (!res.ok) throw new Error('HTTP ' + res.status);
          return res.json();
        })
        .then(onData)
        .catch(onError);
    }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', bind);
  else bind();
})();
