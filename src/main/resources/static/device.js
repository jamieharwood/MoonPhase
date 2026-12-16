/* A virtual display. It pairs, heartbeats and releases like a board. */
(function () {
  'use strict';

  var t = function (key) {
    if (!window.I18n) return key;
    var value = I18n.t.apply(I18n, arguments);
    return value === key ? arguments[1] || key : value;
  };
  if (window.I18n) I18n.apply(document);

  function slot() {
    var params = new URLSearchParams(location.search);
    var n = parseInt(params.get('slot') || '0', 10);
    if (!isFinite(n) || n < 0 || n > 20) n = 0;
    return n;
  }

  var storageKey = 'orbitly-device-' + slot();

  function loadState() {
    try { return JSON.parse(localStorage.getItem(storageKey) || '{}') || {}; }
    catch (e) { return {}; }
  }

  function saveState(state) {
    localStorage.setItem(storageKey, JSON.stringify(state));
  }

  var state = loadState();
  if (!state.deviceId) {
    state.deviceId = crypto.randomUUID();
    saveState(state);
  }

  var heartbeatTimer = 0;
  var pollTimer = 0;
  var pinned = false;
  var released = false;

  var pairPanel = document.getElementById('pair-panel');
  var waitPanel = document.getElementById('wait-panel');
  var stage = document.getElementById('stage');
  var card = document.getElementById('card');
  var caption = document.getElementById('caption');
  var note = document.getElementById('note');

  function deviceHeaders() {
    return { Authorization: 'Device ' + state.deviceId + ' ' + state.secret, 'Content-Type': 'application/json' };
  }

  function captionText() {
    var name = slot() === 0 ? 'Browser' : 'Browser ' + slot();
    return name + ' · ' + t('dev_virtual');
  }

  function showPair(code) {
    pairPanel.hidden = false;
    waitPanel.hidden = true;
    stage.hidden = true;
    document.getElementById('pair-code').textContent = code;
    drawQr(document.getElementById('pair-qr'), location.origin + '/devices#pair=' + code);
    caption.textContent = captionText();
  }

  function showWait(position) {
    pairPanel.hidden = true;
    waitPanel.hidden = false;
    stage.hidden = true;
    var place = document.getElementById('wait-place');
    place.textContent = position ? t('board_place').replace('%1$d', position) : '';
    caption.textContent = captionText();
  }

  function showCard(body) {
    pairPanel.hidden = true;
    waitPanel.hidden = true;
    stage.hidden = false;
    if (body.micro) card.payload = body.micro;
    pinned = !!body.pinned;
    if (pinned) card.setAttribute('pinned', '');
    else card.removeAttribute('pinned');
    caption.textContent = captionText() + (pinned ? ' · ' + t('dev_pinned') : '');
    if (body.note === 'none_free') flash(t('dev_none_free'));
    else if (body.note === 'pinned') flash(t('dev_pinned'));
  }

  function flash(text) {
    note.hidden = false;
    note.textContent = text;
    clearTimeout(flash.timer);
    flash.timer = setTimeout(function () { note.hidden = true; }, 2200);
  }

  function drawQr(canvas, text) {
    if (typeof qrcode !== 'function') return;
    var qr = qrcode(0, 'M');
    qr.addData(text);
    qr.make();
    var n = qr.getModuleCount();
    var cell = Math.floor(canvas.width / (n + 2));
    var offset = Math.floor((canvas.width - cell * n) / 2);
    var ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = '#030a1a';
    for (var r = 0; r < n; r++) {
      for (var c = 0; c < n; c++) {
        if (qr.isDark(r, c)) ctx.fillRect(offset + c * cell, offset + r * cell, cell, cell);
      }
    }
  }

  function fail(message) {
    caption.textContent = message || t('board_offline');
  }

  function startPair() {
    clearInterval(pollTimer);
    var name = slot() === 0 ? 'Browser' : 'Browser ' + slot();
    fetch('/api/devices/pair/start', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceId: state.deviceId, model: 'virtual', firmware: 'web', name: name })
    }).then(function (response) { return response.json().then(function (body) {
      if (response.status === 409 && body.error === 'already_paired') {
        fail(t('board_revoked'));
        return;
      }
      if (!response.ok) { fail(response.status === 429 ? t('dev_pair_rate') : t('board_offline')); return; }
      state.pollToken = body.pollToken;
      state.code = body.code;
      delete state.secret;
      saveState(state);
      showPair(body.code);
      pollTimer = setInterval(poll, 2000);
      poll();
    }); }).catch(function () { fail(t('board_offline')); });
  }

  function poll() {
    if (!state.pollToken) return;
    fetch('/api/devices/pair/status', { headers: { Authorization: 'Pair ' + state.pollToken }, cache: 'no-store' })
      .then(function (response) { return response.json().then(function (body) {
        if (response.status === 410 || response.status === 404) {
          clearInterval(pollTimer);
          delete state.pollToken;
          saveState(state);
          startPair();
          return;
        }
        if (body.secret) {
          clearInterval(pollTimer);
          state.secret = body.secret;
          delete state.pollToken;
          saveState(state);
          openSession();
        }
      }); })
      .catch(function () { fail(t('board_offline')); });
  }

  function openSession() {
    post('/api/devices/session').then(function (body) {
      apply(body);
      schedule(body.heartbeatSeconds || 30);
    });
  }

  function beat() {
    if (!state.secret || released) return;
    post('/api/devices/session/heartbeat').then(apply);
  }

  function post(url, extra) {
    return fetch(url, {
      method: 'POST',
      headers: deviceHeaders(),
      body: JSON.stringify(extra || {}),
      cache: 'no-store'
    }).then(function (response) {
      if (response.status === 401) {
        clearInterval(heartbeatTimer);
        delete state.secret;
        saveState(state);
        startPair();
        return null;
      }
      if (!response.ok) { fail(t('board_offline')); return null; }
      return response.json();
    }).catch(function () { fail(t('board_offline')); return null; });
  }

  function apply(body) {
    if (!body) return;
    if (body.state === 'waiting') showWait(body.queuePosition);
    else showCard(body);
  }

  function schedule(seconds) {
    clearInterval(heartbeatTimer);
    heartbeatTimer = setInterval(beat, Math.max(5, seconds) * 1000);
  }

  function act(action) {
    if (!state.secret) return;
    post('/api/devices/session/card', { action: action }).then(apply);
  }

  function release() {
    if (!state.secret || released) return;
    released = true;
    var payload = JSON.stringify({ deviceId: state.deviceId, secret: state.secret });
    var blob = new Blob([payload], { type: 'application/json' });
    if (navigator.sendBeacon) navigator.sendBeacon('/api/devices/session/release', blob);
  }

  var hold = 0;
  document.addEventListener('keydown', function (event) {
    if (event.key === 'ArrowRight') { event.preventDefault(); act('next'); }
    else if (event.key === 'ArrowLeft') { event.preventDefault(); act('previous'); }
    else if (event.key === 'Enter' && !event.repeat && !hold) {
      hold = setTimeout(function () { hold = 0; act(pinned ? 'unpin' : 'pin'); }, 600);
    }
  });
  document.addEventListener('keyup', function (event) {
    if (event.key === 'Enter' && hold) { clearTimeout(hold); hold = 0; }
  });

  var touch = null;
  stage.addEventListener('pointerdown', function (event) {
    touch = { x: event.clientX, y: event.clientY, at: Date.now() };
    stage.setPointerCapture && stage.setPointerCapture(event.pointerId);
  });
  stage.addEventListener('pointerup', function (event) {
    if (!touch) return;
    var dx = event.clientX - touch.x;
    var dy = event.clientY - touch.y;
    var held = Date.now() - touch.at;
    touch = null;
    if (Math.abs(dx) < 24 && Math.abs(dy) < 24 && held > 550) act(pinned ? 'unpin' : 'pin');
    else if (dx <= -48 && Math.abs(dx) > Math.abs(dy)) act('next');
    else if (dx >= 48 && Math.abs(dx) > Math.abs(dy)) act('previous');
    else if (held < 400) beat();
  });
  stage.addEventListener('pointercancel', function () { touch = null; });

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) return;
    if (state.secret) beat();
    else if (state.pollToken) poll();
  });

  window.addEventListener('pagehide', release);

  caption.textContent = captionText();
  if (state.secret) openSession();
  else if (state.pollToken) { showPair(state.code || ''); pollTimer = setInterval(poll, 2000); poll(); }
  else startPair();
})();
