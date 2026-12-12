/* Zenith sky dome for the overhead card.
 *
 * Satellites come from the pass calculation (azimuth, elevation, range).
 * Planets and the Moon are astronomy-engine horizons for the saved place.
 * Radiants are shower positions from /api/sky-events, and only while that
 * shower is within two days of its peak. Nothing is drawn without those inputs.
 */
(function (root) {
  'use strict';

  var HIT_PX = 14;
  var SWEEP_MS = 9000;
  var PLANET_MS = 60 * 1000;

  var CRAFT_KEY = { iss: 'sat_iss', tiangong: 'sat_tiangong', hubble: 'sat_hubble' };
  var BODY_KEY = {
    moon: 'tonight_moon',
    mercury: 'planet_mercury',
    venus: 'planet_venus',
    mars: 'planet_mars',
    jupiter: 'planet_jupiter',
    saturn: 'planet_saturn'
  };

  var model = null;
  var events = [];
  var bodies = [];
  var bodyStamp = 0;
  var hits = [];
  var userPick = null;
  var canvas = null;
  var ctx = null;
  var viewW = 0;
  var viewH = 0;
  var raf = 0;
  var clock = 0;
  var reduced = false;
  var offscreen = false;

  function tr(key) {
    var i18n = root.I18n;
    if (i18n && typeof i18n.t === 'function') return i18n.t.apply(null, arguments);
    return key;
  }

  function nightOn() {
    return typeof document !== 'undefined' && document.documentElement &&
      document.documentElement.getAttribute('data-night') === 'on';
  }

  /**
   * Day keeps distinct sky colours. Night is grey only, separated by luminance,
   * so the red night filter does not leave a coloured glare.
   */
  function palette(night) {
    if (night) {
      return {
        sky0: '#050505',
        sky1: '#141414',
        ring: 'rgba(168,168,168,0.45)',
        ringSoft: 'rgba(140,140,140,0.28)',
        cross: 'rgba(150,150,150,0.2)',
        sweep: 'rgba(210,210,210,0.16)',
        sweepLine: 'rgba(216,216,216,0.55)',
        label: '#c8c8c8',
        muted: 'rgba(154,154,154,0.8)',
        zenith: '#d8d8d8',
        iss: '#d4d4d4',
        tiangong: '#b0b0b0',
        hubble: '#909090',
        moon: '#e0e0e0',
        planet: '#bcbcbc',
        radiant: '#9c9c9c',
        arc: 'rgba(200,200,200,0.45)',
        focus: '#e8e8e8'
      };
    }
    return {
      sky0: '#071018',
      sky1: '#123048',
      ring: 'rgba(186,214,232,0.45)',
      ringSoft: 'rgba(150,184,208,0.28)',
      cross: 'rgba(160,196,216,0.18)',
      sweep: 'rgba(120,196,230,0.16)',
      sweepLine: 'rgba(186,230,248,0.7)',
      label: '#d5e6f2',
      muted: 'rgba(176,204,220,0.75)',
      zenith: '#f4f8fb',
      iss: '#7fd0ff',
      tiangong: '#ffc14d',
      hubble: '#e7eef5',
      moon: '#f3e7b0',
      planet: '#9ecbff',
      radiant: '#d5deea',
      arc: 'rgba(190,220,236,0.55)',
      focus: '#ffffff'
    };
  }

  function inkFor(kind, ink) {
    if (kind === 'iss' || kind === 'tiangong' || kind === 'hubble') return ink[kind];
    if (kind === 'moon') return ink.moon;
    if (kind === 'radiant') return ink.radiant;
    return ink.planet;
  }

  /** North is up, east is right. Elevation 90 sits on the zenith; 0 is the rim. */
  function project(az, el, cx, cy, radius) {
    if (!isFinite(az) || !isFinite(el) || !(radius > 0)) return null;
    if (el < 0 || el > 90) return null;
    var rho = radius * (90 - el) / 90;
    var rad = ((az % 360) + 360) % 360 * Math.PI / 180;
    return {
      x: cx + rho * Math.sin(rad),
      y: cy - rho * Math.cos(rad)
    };
  }

  function hitTest(dots, x, y, slop) {
    var best = null;
    var bestD = slop;
    for (var i = 0; i < (dots ? dots.length : 0); i++) {
      var d = Math.hypot(dots[i].x - x, dots[i].y - y);
      if (d <= bestD) {
        best = dots[i];
        bestD = d;
      }
    }
    return best;
  }

  function passProgress(start, end, now) {
    if (!isFinite(start) || !isFinite(end) || !(end > start) || !isFinite(now)) return null;
    if (now < start || now > end) return null;
    return (now - start) / (end - start);
  }

  function sweepAngle(nowMs, periodMs) {
    var period = periodMs > 0 ? periodMs : SWEEP_MS;
    var u = ((nowMs % period) + period) % period / period;
    return u * 360;
  }

  function clockSpan(ms) {
    var s = Math.round(Number(ms) / 1000);
    if (!isFinite(s) || s < 0) s = 0;
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var sec = s % 60;
    function pad(n) { return (n < 10 ? '0' : '') + n; }
    if (h > 0) return h + 'h ' + pad(m) + 'm';
    if (m > 0) return m + 'm ' + pad(sec) + 's';
    return sec + 's';
  }

  function skyBodies(astronomy, observer, when) {
    var names = ['Moon', 'Mercury', 'Venus', 'Mars', 'Jupiter', 'Saturn'];
    var out = [];
    if (!astronomy || !observer || !when) return out;
    names.forEach(function (name) {
      try {
        var equ = astronomy.Equator(name, when, observer, true, true);
        var hor = astronomy.Horizon(when, observer, equ.ra, equ.dec, 'normal');
        var illum = astronomy.Illumination(name, when);
        out.push({
          id: name.toLowerCase(),
          kind: name === 'Moon' ? 'moon' : 'planet',
          az: hor.azimuth,
          el: hor.altitude,
          mag: illum.mag
        });
      } catch (e) {}
    });
    return out;
  }

  function radiantLook(astronomy, observer, when, raHours, decDeg) {
    if (!astronomy || !observer || !isFinite(raHours) || !isFinite(decDeg)) return null;
    try {
      var hor = astronomy.Horizon(when, observer, raHours, decDeg, 'normal');
      return { az: hor.azimuth, el: hor.altitude };
    } catch (e) {
      return null;
    }
  }

  function activeShowers(list) {
    return (list || []).filter(function (event) {
      if (!event || event.kind !== 'meteor_shower') return false;
      var days = Number(event.daysFromToday);
      return isFinite(days) && days >= -2 && days <= 2 && isFinite(event.radiantRaHours) && isFinite(event.radiantDecDeg);
    });
  }

  function eventName(event) {
    var key = 'shower_' + event.key;
    var value = tr(key);
    return value === key ? (event.name || '') : value;
  }

  function compassText(az) {
    if (root.OrbitlyPasses && typeof root.OrbitlyPasses.compassKey === 'function') {
      return tr(root.OrbitlyPasses.compassKey(az));
    }
    var names = ['passes_compass_n', 'passes_compass_e', 'passes_compass_s', 'passes_compass_w'];
    var idx = Math.round((((az % 360) + 360) % 360) / 90) % 4;
    return tr(names[idx]);
  }

  function shown() {
    if (typeof document === 'undefined') return false;
    if (document.visibilityState === 'hidden') return false;
    var card = document.getElementById('card-passes');
    if (!card || card.hidden || card.classList.contains('is-layout-hidden')) return false;
    if (offscreen) return false;
    return true;
  }

  function passEnd(pass) {
    if (!pass || pass.end == null) return NaN;
    return pass.end.getTime ? pass.end.getTime() : Number(pass.end);
  }

  function passStart(pass) {
    if (!pass || pass.start == null) return NaN;
    return pass.start.getTime ? pass.start.getTime() : Number(pass.start);
  }

  function craftPasses(key) {
    return ((model && model.passes) || []).filter(function (pass) { return pass && pass.key === key; })
      .slice().sort(function (a, b) { return passStart(a) - passStart(b); });
  }

  function relevantPass(key, now) {
    var rows = craftPasses(key);
    var i;
    for (i = 0; i < rows.length; i++) {
      var start = passStart(rows[i]);
      var end = passEnd(rows[i]);
      if (isFinite(end) && now >= start && now <= end) return rows[i];
    }
    for (i = 0; i < rows.length; i++) {
      if (passStart(rows[i]) >= now - 60 * 1000) return rows[i];
    }
    return rows.length ? rows[rows.length - 1] : null;
  }

  function refreshBodies(force) {
    var now = Date.now();
    if (!force && bodies.length && now - bodyStamp < PLANET_MS) return;
    bodyStamp = now;
    bodies = [];
    if (!model || !model.observer || !root.Astronomy) return;
    var when = new Date();
    var observer = new root.Astronomy.Observer(model.observer.lat, model.observer.lon, 0);
    skyBodies(root.Astronomy, observer, when).forEach(function (body) {
      bodies.push(body);
    });
    activeShowers(events).forEach(function (shower) {
      var look = radiantLook(root.Astronomy, observer, when, shower.radiantRaHours, shower.radiantDecDeg);
      if (!look) return;
      bodies.push({
        id: 'radiant:' + shower.key,
        kind: 'radiant',
        label: eventName(shower),
        az: look.az,
        el: look.el
      });
    });
  }

  function targets() {
    refreshBodies(false);
    var rows = [];
    ((model && model.crafts) || []).forEach(function (craft) {
      if (!craft || !isFinite(craft.az) || !isFinite(craft.el)) return;
      rows.push({
        id: 'sat:' + craft.key,
        craft: craft.key,
        kind: craft.key,
        label: tr(CRAFT_KEY[craft.key] || craft.key),
        az: craft.az,
        el: craft.el,
        rangeKm: craft.rangeKm,
        sunlit: craft.sunlit
      });
    });
    bodies.forEach(function (body) {
      rows.push({
        id: body.kind === 'radiant' ? body.id : (body.kind === 'moon' ? 'moon' : 'planet:' + body.id),
        kind: body.kind,
        label: body.label || tr(BODY_KEY[body.id] || body.id),
        az: body.az,
        el: body.el,
        mag: body.mag
      });
    });
    return rows;
  }

  function autoChoice(rows, now) {
    var up = rows.filter(function (row) { return row.el >= 0; });
    up.sort(function (a, b) { return b.el - a.el; });
    if (up.length) {
      var best = up[0];
      var pass = best.craft ? relevantPass(best.craft, now) : null;
      return { id: best.id, craft: best.craft || '', start: pass ? passStart(pass) : NaN, row: best, pass: pass };
    }
    var passes = (model && model.passes) || [];
    var soon = null;
    passes.forEach(function (pass) {
      var start = passStart(pass);
      if (!isFinite(start) || start < now - 60 * 1000) return;
      if (!soon || start < passStart(soon)) soon = pass;
    });
    if (!soon) return null;
    var craftRow = null;
    rows.forEach(function (row) { if (row.craft === soon.key) craftRow = row; });
    return {
      id: 'sat:' + soon.key,
      craft: soon.key,
      start: passStart(soon),
      row: craftRow,
      pass: soon
    };
  }

  function selection() {
    var now = Date.now();
    var rows = targets();
    if (userPick) {
      var found = null;
      rows.forEach(function (row) { if (row.id === userPick.id) found = row; });
      var pass = null;
      if (userPick.craft) {
        craftPasses(userPick.craft).forEach(function (row) {
          if (passStart(row) === userPick.start) pass = row;
        });
        if (!pass) pass = relevantPass(userPick.craft, now);
      }
      if (found || pass) {
        return {
          id: userPick.id,
          craft: userPick.craft || '',
          start: pass ? passStart(pass) : userPick.start,
          row: found,
          pass: pass
        };
      }
    }
    return autoChoice(rows, now);
  }

  function boxFor() {
    var size = Math.min(viewW, viewH);
    return {
      cx: viewW / 2,
      cy: viewH / 2,
      radius: size * 0.36
    };
  }

  function drawFrame(nowMs) {
    if (!ctx || viewW < 2 || viewH < 2) return;
    var ink = palette(nightOn());
    var box = boxFor();
    var sky = ctx.createRadialGradient(box.cx, box.cy, box.radius * 0.15, box.cx, box.cy, box.radius * 1.05);
    sky.addColorStop(0, ink.sky1);
    sky.addColorStop(1, ink.sky0);
    ctx.clearRect(0, 0, viewW, viewH);
    ctx.fillStyle = sky;
    ctx.beginPath();
    ctx.arc(box.cx, box.cy, box.radius, 0, Math.PI * 2);
    ctx.fill();

    ctx.strokeStyle = ink.cross;
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(box.cx - box.radius, box.cy);
    ctx.lineTo(box.cx + box.radius, box.cy);
    ctx.moveTo(box.cx, box.cy - box.radius);
    ctx.lineTo(box.cx, box.cy + box.radius);
    ctx.stroke();

    [60, 30, 0].forEach(function (el) {
      var rho = box.radius * (90 - el) / 90;
      ctx.strokeStyle = el === 0 ? ink.ring : ink.ringSoft;
      ctx.beginPath();
      ctx.arc(box.cx, box.cy, rho, 0, Math.PI * 2);
      ctx.stroke();
    });

    var sweep = reduced ? 28 : sweepAngle(nowMs, SWEEP_MS);
    ctx.fillStyle = ink.sweep;
    ctx.beginPath();
    ctx.moveTo(box.cx, box.cy);
    var span = 26;
    for (var s = 0; s <= 8; s++) {
      var az = sweep - span + span * s / 8;
      var rim = project(az, 0, box.cx, box.cy, box.radius);
      if (rim) ctx.lineTo(rim.x, rim.y);
    }
    ctx.closePath();
    ctx.fill();
    var edge = project(sweep, 0, box.cx, box.cy, box.radius);
    if (edge) {
      ctx.strokeStyle = ink.sweepLine;
      ctx.beginPath();
      ctx.moveTo(box.cx, box.cy);
      ctx.lineTo(edge.x, edge.y);
      ctx.stroke();
    }

    ctx.fillStyle = ink.zenith;
    ctx.beginPath();
    ctx.arc(box.cx, box.cy, 1.6, 0, Math.PI * 2);
    ctx.fill();

    ctx.fillStyle = ink.label;
    ctx.font = '11px system-ui, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    [['passes_compass_n', 0], ['passes_compass_e', 90], ['passes_compass_s', 180], ['passes_compass_w', 270]]
      .forEach(function (pair) {
        var at = project(pair[1], 0, box.cx, box.cy, box.radius + 14);
        if (!at) return;
        ctx.fillText(tr(pair[0]), at.x, at.y);
      });

    var chosen = selection();
    var arcKey = chosen && chosen.craft;
    var arc = arcKey && model && model.arcs ? model.arcs[arcKey] : null;
    if (arc && arc.points && arc.points.length > 1) {
      ctx.lineWidth = 1.4;
      ctx.strokeStyle = ink.arc;
      ctx.setLineDash([3, 3]);
      strokeArc(arc.points, box, false, nowMs);
      ctx.setLineDash([]);
      ctx.strokeStyle = inkFor(arcKey, ink);
      ctx.lineWidth = 1.8;
      strokeArc(arc.points, box, true, nowMs);
    }

    hits = [];
    var placed = [];
    var rows = targets().filter(function (row) { return row.el >= 0; });
    rows.sort(function (a, b) { return a.el - b.el; });
    rows.forEach(function (row) {
      var at = project(row.az, row.el, box.cx, box.cy, box.radius);
      if (!at) return;
      var on = chosen && chosen.id === row.id;
      hits.push({ id: row.id, craft: row.craft || '', x: at.x, y: at.y, row: row });
      ctx.fillStyle = inkFor(row.kind, ink);
      ctx.globalAlpha = row.sunlit === false ? 0.45 : 1;
      ctx.beginPath();
      ctx.arc(at.x, at.y, on ? 5 : (row.kind === 'moon' ? 4.2 : 3.3), 0, Math.PI * 2);
      ctx.fill();
      ctx.globalAlpha = 1;
      if (on) {
        ctx.strokeStyle = ink.focus;
        ctx.lineWidth = 1.2;
        ctx.beginPath();
        ctx.arc(at.x, at.y, 8, 0, Math.PI * 2);
        ctx.stroke();
      }
      var label = row.label;
      var wanted = on || row.el >= 35 || row.kind === 'moon';
      if (!wanted || !label) return;
      ctx.font = '11px system-ui, sans-serif';
      var width = ctx.measureText(label).width;
      var lx = at.x + 8;
      var ly = at.y - 8;
      if (lx + width > viewW - 4) lx = at.x - width - 8;
      var blocked = placed.some(function (spot) {
        return Math.abs(spot.y - ly) < 12 && lx < spot.right && lx + width > spot.left;
      });
      if (blocked && !on) return;
      placed.push({ left: lx, right: lx + width, y: ly });
      ctx.fillStyle = ink.label;
      ctx.textAlign = 'left';
      ctx.textBaseline = 'bottom';
      ctx.fillText(label, lx, ly);
    });
  }

  function strokeArc(points, box, untilNow, nowMs) {
    var pen = false;
    ctx.beginPath();
    for (var i = 0; i < points.length; i++) {
      var point = points[i];
      if (untilNow && point.t > nowMs) break;
      if (!(point.el >= 0)) {
        pen = false;
        continue;
      }
      var at = project(point.az, point.el, box.cx, box.cy, box.radius);
      if (!at) continue;
      if (!pen) ctx.moveTo(at.x, at.y);
      else ctx.lineTo(at.x, at.y);
      pen = true;
    }
    ctx.stroke();
  }

  function paintReadout() {
    var nameEl = document.getElementById('dome-name');
    var metaEl = document.getElementById('dome-meta');
    var countEl = document.getElementById('dome-count');
    var fill = document.getElementById('dome-progress-fill');
    var bar = document.getElementById('dome-progress');
    if (!nameEl) return;
    var chosen = selection();
    var now = Date.now();
    if (!chosen) {
      nameEl.textContent = tr('dome_empty');
      if (metaEl) metaEl.textContent = '';
      if (countEl) countEl.textContent = '';
      if (fill) fill.style.width = '0%';
      if (bar) bar.setAttribute('aria-valuenow', '0');
      return;
    }
    var row = chosen.row;
    var pass = chosen.pass;
    nameEl.textContent = (row && row.label) || tr(CRAFT_KEY[chosen.craft] || chosen.craft || 'dome_empty');
    var parts = [];
    if (row && isFinite(row.az)) parts.push(tr('dome_az', compassText(row.az)));
    if (row && isFinite(row.el)) {
      parts.push(row.el >= 0 ? tr('dome_alt', row.el) : tr('dome_down'));
    }
    if (row && isFinite(row.rangeKm)) parts.push(tr('dome_range', row.rangeKm));
    else if (row && isFinite(row.mag)) parts.push(tr('tonight_mag', row.mag));
    if (pass && isFinite(pass.maxEl)) parts.push(tr('passes_max', pass.maxEl));
    if (metaEl) metaEl.textContent = parts.join(' · ');
    var start = pass ? passStart(pass) : NaN;
    var end = pass ? passEnd(pass) : NaN;
    var progress = passProgress(start, end, now);
    var count = '';
    if (progress != null) count = tr('dome_in_pass');
    else if (isFinite(start) && start > now) count = tr('dome_countdown', clockSpan(start - now));
    if (countEl) countEl.textContent = count;
    var pct = progress == null ? 0 : Math.round(progress * 100);
    if (fill) fill.style.width = pct + '%';
    if (bar) {
      bar.setAttribute('aria-valuenow', String(pct));
      bar.setAttribute('aria-label', tr('dome_progress', pct));
    }
    if (canvas) {
      canvas.setAttribute('aria-label', tr('dome_canvas') + ' ' + nameEl.textContent);
    }
  }

  function markRows() {
    if (typeof document === 'undefined') return;
    var chosen = selection();
    document.querySelectorAll('#passes-list .passes-row').forEach(function (row) {
      var on = !!(chosen && chosen.pass && row.getAttribute('data-craft') === chosen.craft
        && Number(row.getAttribute('data-start')) === chosen.start);
      row.classList.toggle('is-selected', on);
      row.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
  }

  function select(pick) {
    if (!pick) {
      userPick = null;
    } else {
      userPick = { id: pick.id || '', craft: pick.craft || '', start: Number(pick.start) };
    }
    markRows();
    paintReadout();
    drawFrame(root.performance ? performance.now() : 0);
    try {
      document.dispatchEvent(new CustomEvent('orbitly:dome-select', { detail: selection() }));
    } catch (e) {}
  }

  function sync(next) {
    model = next || { crafts: [], passes: [], arcs: {}, observer: null };
    if (userPick && userPick.craft) {
      var still = craftPasses(userPick.craft).some(function (pass) {
        return passStart(pass) === userPick.start;
      });
      var stillUp = (model.crafts || []).some(function (craft) { return craft.key === userPick.craft; });
      if (!still && !stillUp && userPick.id.indexOf('sat:') === 0) userPick = null;
    }
    refreshBodies(true);
    fit();
    paintReadout();
    markRows();
    drawFrame(root.performance ? performance.now() : 0);
    pump();
    if (root.requestAnimationFrame) {
      root.requestAnimationFrame(function () {
        fit();
        drawFrame(root.performance ? performance.now() : 0);
      });
    }
  }

  function fit() {
    if (!canvas) return;
    var rect = canvas.getBoundingClientRect();
    viewW = Math.max(2, Math.round(rect.width));
    viewH = Math.max(2, Math.round(rect.height));
    var dpr = Math.min(root.devicePixelRatio || 1, 2);
    var bw = Math.round(viewW * dpr);
    var bh = Math.round(viewH * dpr);
    if (canvas.width !== bw || canvas.height !== bh) {
      canvas.width = bw;
      canvas.height = bh;
    }
    ctx = canvas.getContext('2d');
    if (ctx) ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function stop() {
    if (raf) cancelAnimationFrame(raf);
    raf = 0;
  }

  function pump() {
    if (raf || reduced || !shown()) return;
    function frame(now) {
      if (reduced || !shown()) {
        raf = 0;
        drawFrame(now);
        return;
      }
      drawFrame(now);
      raf = requestAnimationFrame(frame);
    }
    raf = requestAnimationFrame(frame);
  }

  function onSecond() {
    if (!shown()) return;
    paintReadout();
    markRows();
    if (reduced || !raf) drawFrame(root.performance ? performance.now() : 0);
  }

  function bind() {
    canvas = document.getElementById('dome-canvas');
    if (!canvas || !canvas.getContext) return;
    reduced = !!(root.matchMedia && root.matchMedia('(prefers-reduced-motion: reduce)').matches);
    canvas.addEventListener('pointermove', function (event) {
      var rect = canvas.getBoundingClientRect();
      var hit = hitTest(hits, event.clientX - rect.left, event.clientY - rect.top, HIT_PX);
      canvas.style.cursor = hit ? 'pointer' : 'default';
    });
    canvas.addEventListener('click', function (event) {
      var rect = canvas.getBoundingClientRect();
      var hit = hitTest(hits, event.clientX - rect.left, event.clientY - rect.top, HIT_PX);
      if (!hit) return;
      var now = Date.now();
      var pass = hit.craft ? relevantPass(hit.craft, now) : null;
      select({ id: hit.id, craft: hit.craft || '', start: pass ? passStart(pass) : NaN });
    });
    canvas.addEventListener('keydown', function (event) {
      if (event.key !== 'Escape') return;
      event.preventDefault();
      select(null);
    });
    if (root.ResizeObserver && canvas.parentNode) {
      new root.ResizeObserver(function () { fit(); drawFrame(performance.now()); }).observe(canvas.parentNode);
    }
    document.addEventListener('orbitly:night', function () { drawFrame(performance.now()); });
    document.addEventListener('orbitly:card-layout', function () {
      fit();
      drawFrame(performance.now());
      pump();
    });
    document.addEventListener('orbitly:translated', function () {
      paintReadout();
      drawFrame(performance.now());
    });
    document.addEventListener('visibilitychange', function () {
      if (shown()) {
        onSecond();
        pump();
      } else stop();
    });
    var card = document.getElementById('card-passes');
    if (card && root.IntersectionObserver) {
      new root.IntersectionObserver(function (entries) {
        var entry = entries && entries[0];
        offscreen = !(entry && entry.isIntersecting);
        if (shown()) {
          fit();
          onSecond();
          pump();
        } else stop();
      }, { threshold: 0.05 }).observe(card);
    }
    if (root.matchMedia) {
      var query = root.matchMedia('(prefers-reduced-motion: reduce)');
      var onMotion = function () {
        reduced = !!query.matches;
        if (reduced) stop();
        else pump();
        drawFrame(performance.now());
      };
      if (query.addEventListener) query.addEventListener('change', onMotion);
    }
    fit();
    drawFrame(0);
    paintReadout();
    if (!clock) clock = root.setInterval(onSecond, 1000);
    pump();
    if (typeof fetch === 'function') {
      fetch('/api/sky-events?count=16', { headers: { 'Accept': 'application/json' } })
        .then(function (res) { return res && res.ok ? res.json() : null; })
        .then(function (data) {
          events = Array.isArray(data) ? data : [];
          refreshBodies(true);
          paintReadout();
          drawFrame(performance.now());
        })
        .catch(function () {});
    }
  }

  var api = {
    palette: palette,
    project: project,
    hitTest: hitTest,
    passProgress: passProgress,
    sweepAngle: sweepAngle,
    clockSpan: clockSpan,
    skyBodies: skyBodies,
    radiantLook: radiantLook,
    activeShowers: activeShowers,
    sync: sync,
    select: select,
    selection: selection
  };

  root.OrbitlySkyDome = api;
  if (typeof module === 'object' && module.exports && typeof document === 'undefined') module.exports = api;

  if (typeof document !== 'undefined' && document.getElementById) {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', bind);
    else bind();
  }
})(typeof globalThis !== 'undefined' ? globalThis : this);
