/* Card order and visibility, stored only in this browser.
 *
 * One versioned localStorage record keeps the order and the ids the user
 * hid. Cards a future release adds, and any id missing from a saved order,
 * are appended and shown. Feed cards still use the hidden attribute while
 * they have nothing to show; that stays separate from the user's choice.
 */
(function () {
  'use strict';

  var STORAGE_KEY = 'orbitly.card-layout';
  var VERSION = 1;
  var BAND = { swx: true, 'solar-activity': true };
  var HEADS = '.card-head, .moon-card-head, .history-header, .swx-head, .sol-head';
  var SKIP_DRAG = 'button, a, input, select, textarea, label, summary, [role="tab"], [role="radio"], [role="switch"], .card-head-tools, .history-controls';
  var DRAG_THRESHOLD = 8;
  var SVG_NS = 'http://www.w3.org/2000/svg';

  function parseStored(raw) {
    if (typeof raw !== 'string' || !raw) return null;
    var data;
    try { data = JSON.parse(raw); } catch (e) { return null; }
    if (!data || typeof data !== 'object' || Array.isArray(data)) return null;
    if (data.v !== VERSION) return null;
    if (!Array.isArray(data.order) || !Array.isArray(data.hidden)) return null;
    return { v: VERSION, order: data.order, hidden: data.hidden };
  }

  /** Saved order, plus any current card the record does not mention (shown). */
  function normalize(saved, domIds) {
    var seenDom = {};
    var dom = [];
    (domIds || []).forEach(function (id) {
      if (typeof id !== 'string' || !id || seenDom[id]) return;
      seenDom[id] = true;
      dom.push(id);
    });
    var hiddenMap = {};
    if (saved && Array.isArray(saved.hidden)) {
      saved.hidden.forEach(function (id) {
        if (typeof id === 'string' && seenDom[id]) hiddenMap[id] = true;
      });
    }
    var order = [];
    var seen = {};
    if (saved && Array.isArray(saved.order)) {
      saved.order.forEach(function (id) {
        if (typeof id !== 'string' || !seenDom[id] || seen[id]) return;
        seen[id] = true;
        order.push(id);
      });
    }
    dom.forEach(function (id) {
      if (seen[id]) return;
      order.push(id);
      delete hiddenMap[id];
    });
    return {
      v: VERSION,
      order: order,
      hidden: order.filter(function (id) { return hiddenMap[id]; })
    };
  }

  function move(order, id, delta) {
    var next = (order || []).slice();
    var from = next.indexOf(id);
    var to = from + delta;
    if (from < 0 || to < 0 || to >= next.length) return next;
    var item = next.splice(from, 1)[0];
    next.splice(to, 0, item);
    return next;
  }

  /** Place movingId before beforeId, or at the end when beforeId is empty. */
  function dropBefore(order, movingId, beforeId) {
    var next = (order || []).filter(function (id) { return id !== movingId; });
    if (!beforeId) {
      next.push(movingId);
      return next;
    }
    var at = next.indexOf(beforeId);
    if (at < 0) next.push(movingId);
    else next.splice(at, 0, movingId);
    return next;
  }

  function withHidden(hidden, id, hide) {
    var next = (hidden || []).filter(function (item) { return item !== id; });
    if (hide) next.push(id);
    return next;
  }

  function readStorage(storage) {
    if (!storage) return null;
    try { return parseStored(storage.getItem(STORAGE_KEY)); } catch (e) { return null; }
  }

  function writeStorage(storage, state) {
    if (!storage || !state) return false;
    try {
      storage.setItem(STORAGE_KEY, JSON.stringify({
        v: VERSION,
        order: state.order,
        hidden: state.hidden
      }));
      return true;
    } catch (e) { return false; }
  }

  function removeStorage(storage) {
    if (!storage) return false;
    try { storage.removeItem(STORAGE_KEY); return true; } catch (e) { return false; }
  }

  var api = {
    STORAGE_KEY: STORAGE_KEY,
    VERSION: VERSION,
    parseStored: parseStored,
    normalize: normalize,
    move: move,
    dropBefore: dropBefore,
    withHidden: withHidden,
    readStorage: readStorage,
    writeStorage: writeStorage,
    removeStorage: removeStorage
  };
  if (typeof window !== 'undefined') window.OrbitlyLayout = api;
  if (typeof document === 'undefined' || !document.querySelector) return;

  var mainEl = null;
  var bandEl = null;
  var defaults = [];
  var state = { v: VERSION, order: [], hidden: [] };
  var drag = null;
  var placeholder = null;

  function t(key) {
    if (window.I18n && typeof I18n.t === 'function') return I18n.t.apply(I18n, arguments);
    return key;
  }

  function storage() {
    try { return window.localStorage; } catch (e) { return null; }
  }

  function cssEscape(value) {
    if (window.CSS && typeof CSS.escape === 'function') return CSS.escape(value);
    return String(value).replace(/[^a-zA-Z0-9_-]/g, '');
  }

  function focusEl(el) {
    if (!el || typeof el.focus !== 'function') return;
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
  }

  function cardElements() {
    if (!mainEl) return [];
    return Array.prototype.filter.call(mainEl.querySelectorAll('.card'), function (card) {
      return card.id;
    });
  }

  function cardTitle(card) {
    var heading = card.querySelector('h2');
    if (heading && heading.textContent.trim()) return heading.textContent.trim();
    var label = card.querySelector('.stat-label');
    return label && label.textContent.trim() ? label.textContent.trim() : card.id;
  }

  function gripIcon() {
    var icon = document.createElementNS(SVG_NS, 'svg');
    icon.setAttribute('viewBox', '0 0 16 16');
    icon.setAttribute('aria-hidden', 'true');
    [[5, 3.2], [11, 3.2], [5, 8], [11, 8], [5, 12.8], [11, 12.8]].forEach(function (xy) {
      var dot = document.createElementNS(SVG_NS, 'circle');
      dot.setAttribute('cx', String(xy[0]));
      dot.setAttribute('cy', String(xy[1]));
      dot.setAttribute('r', '1.15');
      dot.setAttribute('fill', 'currentColor');
      icon.appendChild(dot);
    });
    return icon;
  }

  function headFor(card) {
    return card.querySelector(':scope > .moon-card-head, :scope > .history-header, :scope > .sol-head, :scope > .card-head, :scope > .swx > .swx-head');
  }

  function onHandleKey(event) {
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
    var card = event.currentTarget.closest('.card');
    if (!card || !card.id) return;
    event.preventDefault();
    var delta = event.key === 'ArrowUp' ? -1 : 1;
    var next = move(state.order, card.id, delta);
    if (next.join('\n') === state.order.join('\n')) return;
    state.order = next;
    apply({ focus: { id: card.id, kind: 'handle' } });
  }

  function mountHandles() {
    cardElements().forEach(function (card) {
      if (card.querySelector('.card-drag')) return;
      var head = headFor(card);
      if (!head) return;
      var btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'card-drag';
      btn.setAttribute('data-i18n-aria', 'layout_drag');
      btn.setAttribute('data-i18n-title', 'layout_drag');
      btn.setAttribute('aria-keyshortcuts', 'ArrowUp ArrowDown');
      var label = t('layout_drag');
      btn.setAttribute('aria-label', label);
      btn.title = label;
      btn.appendChild(gripIcon());
      btn.addEventListener('keydown', onHandleKey);
      btn.addEventListener('dragstart', function (event) { event.preventDefault(); });
      head.insertBefore(btn, head.firstChild);
    });
  }

  function moveButton(id, dir, name, disabled) {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'layout-move';
    btn.setAttribute('data-move', dir);
    btn.setAttribute('data-id', id);
    var key = dir === 'up' ? 'layout_move_up_card' : 'layout_move_down_card';
    var label = t(key, name);
    btn.setAttribute('aria-label', label);
    btn.title = label;
    if (disabled) btn.disabled = true;
    btn.addEventListener('mousedown', function (event) { event.preventDefault(); });
    var icon = document.createElement('span');
    icon.setAttribute('aria-hidden', 'true');
    icon.textContent = dir === 'up' ? '↑' : '↓';
    btn.appendChild(icon);
    btn.addEventListener('click', function () {
      var delta = dir === 'up' ? -1 : 1;
      var next = move(state.order, id, delta);
      if (next.join('\n') === state.order.join('\n')) return;
      state.order = next;
      apply({ focus: { id: id, kind: dir } });
    });
    return btn;
  }

  function showSwitch(id, name, shown) {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'switch layout-switch';
    btn.setAttribute('role', 'switch');
    btn.setAttribute('data-id', id);
    btn.setAttribute('aria-checked', shown ? 'true' : 'false');
    var label = t('layout_show_card', name);
    btn.setAttribute('aria-label', label);
    btn.title = shown ? t('layout_hide_card', name) : label;
    var knob = document.createElement('span');
    knob.className = 'switch-knob';
    knob.setAttribute('aria-hidden', 'true');
    btn.appendChild(knob);
    btn.addEventListener('mousedown', function (event) { event.preventDefault(); });
    btn.addEventListener('click', function () {
      var hide = btn.getAttribute('aria-checked') === 'true';
      state.hidden = withHidden(state.hidden, id, hide);
      apply({ focus: { id: id, kind: 'show' } });
    });
    return btn;
  }

  function renderSettings(focus) {
    var list = document.getElementById('layout-list');
    if (!list) return;
    list.textContent = '';
    state.order.forEach(function (id, index) {
      var card = document.getElementById(id);
      if (!card || !mainEl.contains(card)) return;
      var name = cardTitle(card);
      var row = document.createElement('li');
      row.className = 'layout-row';
      row.setAttribute('data-id', id);
      var label = document.createElement('span');
      label.className = 'layout-name';
      label.textContent = name;
      label.title = name;
      var actions = document.createElement('span');
      actions.className = 'layout-actions';
      actions.appendChild(moveButton(id, 'up', name, index === 0));
      actions.appendChild(moveButton(id, 'down', name, index === state.order.length - 1));
      actions.appendChild(showSwitch(id, name, state.hidden.indexOf(id) === -1));
      row.appendChild(label);
      row.appendChild(actions);
      list.appendChild(row);
    });
    if (!focus || !focus.id) return;
    if (focus.kind === 'handle') {
      focusEl(document.querySelector('#' + cssEscape(focus.id) + ' .card-drag'));
      return;
    }
    var menu = document.getElementById('menu-dropdown');
    if (menu && menu.hidden) return;
    var row = list.querySelector('.layout-row[data-id="' + cssEscape(focus.id) + '"]');
    if (!row) return;
    var target = null;
    if (focus.kind === 'show') target = row.querySelector('.layout-switch');
    else target = row.querySelector('.layout-move[data-move="' + focus.kind + '"]');
    if (target && target.disabled) target = row.querySelector('button:not(:disabled)');
    focusEl(target);
  }

  function flattenBand() {
    if (!bandEl || !bandEl.parentNode) return;
    var scrollY = window.scrollY || document.documentElement.scrollTop || 0;
    var parent = bandEl.parentNode;
    while (bandEl.firstChild) parent.insertBefore(bandEl.firstChild, bandEl);
    bandEl.remove();
    if ((window.scrollY || 0) !== scrollY) window.scrollTo(0, scrollY);
  }

  function placeCards() {
    var scrollY = window.scrollY || document.documentElement.scrollTop || 0;
    var byId = {};
    cardElements().forEach(function (card) { byId[card.id] = card; });
    flattenBand();
    var sequence = [];
    state.order.forEach(function (id) {
      if (byId[id]) sequence.push(byId[id]);
    });
    cardElements().forEach(function (card) {
      if (state.order.indexOf(card.id) === -1) sequence.push(card);
    });
    var i = 0;
    while (i < sequence.length) {
      if (BAND[sequence[i].id]) {
        var run = [];
        while (i < sequence.length && BAND[sequence[i].id]) run.push(sequence[i++]);
        var bandVisible = run.some(function (card) {
          return !card.classList.contains('is-layout-hidden') && !card.hidden;
        });
        if (run.length >= 2 && bandEl && bandVisible) {
          run.forEach(function (card) { bandEl.appendChild(card); });
          mainEl.appendChild(bandEl);
        } else {
          run.forEach(function (card) { mainEl.appendChild(card); });
        }
      } else {
        mainEl.appendChild(sequence[i++]);
      }
    }
    var empty = document.getElementById('layout-empty');
    if (empty) mainEl.appendChild(empty);
    if ((window.scrollY || 0) !== scrollY) window.scrollTo(0, scrollY);
  }

  function refit(ids) {
    if (!ids.length) return;
    function fire() {
      ids.forEach(function (id) {
        var card = document.getElementById(id);
        if (!card || card.hidden || card.classList.contains('is-layout-hidden')) return;
        document.dispatchEvent(new CustomEvent('orbitly:card-layout', {
          detail: { id: id, maximized: card.classList.contains('is-maximized'), shown: true }
        }));
      });
    }
    requestAnimationFrame(function () {
      fire();
      requestAnimationFrame(fire);
    });
  }

  function apply(opts) {
    opts = opts || {};
    document.dispatchEvent(new CustomEvent('orbitly:layout-prepare', {
      detail: { hidden: state.hidden.slice(), reason: opts.reason || 'apply' }
    }));
    var revealed = [];
    state.order.forEach(function (id) {
      var card = document.getElementById(id);
      if (!card) return;
      var hide = state.hidden.indexOf(id) !== -1;
      var wasHidden = card.classList.contains('is-layout-hidden');
      card.classList.toggle('is-layout-hidden', hide);
      if (hide) card.setAttribute('aria-hidden', 'true');
      else card.removeAttribute('aria-hidden');
      if (wasHidden && !hide) revealed.push(id);
    });
    placeCards();
    var anyShown = state.order.some(function (id) { return state.hidden.indexOf(id) === -1; });
    var empty = document.getElementById('layout-empty');
    if (empty) empty.hidden = anyShown;
    renderSettings(opts.focus);
    if (opts.save !== false) writeStorage(storage(), state);
    if (opts.refit !== false) {
      var visible = state.order.filter(function (id) { return state.hidden.indexOf(id) === -1; });
      refit(revealed.length ? revealed : visible);
    }
  }

  function resetLayout() {
    state = normalize(null, defaults.slice());
    removeStorage(storage());
    var menu = document.getElementById('menu-dropdown');
    var focus = menu && !menu.hidden
      ? { id: state.order[0], kind: 'show' }
      : { id: state.order[0], kind: 'handle' };
    apply({ save: false, focus: focus });
  }

  function openSettings() {
    document.dispatchEvent(new CustomEvent('orbitly:open-settings', { detail: { focus: 'layout' } }));
  }

  function mountEmpty() {
    if (document.getElementById('layout-empty')) return;
    var box = document.createElement('div');
    box.id = 'layout-empty';
    box.className = 'layout-empty';
    box.hidden = true;
    var title = document.createElement('p');
    title.className = 'layout-empty-title';
    title.setAttribute('data-i18n', 'layout_empty');
    title.textContent = t('layout_empty');
    var hint = document.createElement('p');
    hint.className = 'settings-row-hint';
    hint.setAttribute('data-i18n', 'layout_empty_hint');
    hint.textContent = t('layout_empty_hint');
    var actions = document.createElement('div');
    actions.className = 'layout-empty-actions';
    var open = document.createElement('button');
    open.type = 'button';
    open.className = 'location-btn';
    open.id = 'layout-empty-settings';
    open.setAttribute('data-i18n', 'layout_open_settings');
    open.textContent = t('layout_open_settings');
    open.addEventListener('click', function (event) {
      event.stopPropagation();
      openSettings();
    });
    var reset = document.createElement('button');
    reset.type = 'button';
    reset.className = 'location-btn';
    reset.id = 'layout-empty-reset';
    reset.setAttribute('data-i18n', 'layout_reset');
    reset.textContent = t('layout_reset');
    reset.addEventListener('click', function (event) {
      event.stopPropagation();
      resetLayout();
    });
    actions.appendChild(open);
    actions.appendChild(reset);
    box.appendChild(title);
    box.appendChild(hint);
    box.appendChild(actions);
    mainEl.appendChild(box);
  }

  function bindReset() {
    var button = document.getElementById('layout-reset');
    if (!button) return;
    button.addEventListener('mousedown', function (event) { event.preventDefault(); });
    button.addEventListener('click', function (event) {
      event.stopPropagation();
      resetLayout();
    });
  }

  function visibleCards() {
    return cardElements().filter(function (card) {
      return card !== drag.card && !card.hidden && !card.classList.contains('is-layout-hidden');
    });
  }

  function movePlaceholder(x, y) {
    var cards = visibleCards();
    var empty = document.getElementById('layout-empty');
    if (!cards.length) {
      if (empty) mainEl.insertBefore(placeholder, empty);
      else mainEl.appendChild(placeholder);
      return;
    }
    var best = null;
    var bestDist = Infinity;
    cards.forEach(function (card) {
      var rect = card.getBoundingClientRect();
      if (rect.width < 2 || rect.height < 2) return;
      var cx = rect.left + rect.width / 2;
      var cy = rect.top + rect.height / 2;
      var dist = (x - cx) * (x - cx) + (y - cy) * (y - cy);
      if (dist < bestDist) {
        bestDist = dist;
        var sameRow = Math.abs(y - cy) < rect.height * 0.45;
        best = { card: card, after: sameRow ? x > cx : y > cy };
      }
    });
    if (!best) return;
    var parent = best.card.parentNode;
    if (best.after) parent.insertBefore(placeholder, best.card.nextSibling);
    else parent.insertBefore(placeholder, best.card);
  }

  function beginDrag(event) {
    var card = drag.card;
    document.dispatchEvent(new CustomEvent('orbitly:layout-prepare', {
      detail: { hidden: state.hidden.slice(), reason: 'drag' }
    }));
    var rect = card.getBoundingClientRect();
    placeholder = document.createElement('div');
    placeholder.className = 'layout-placeholder';
    placeholder.setAttribute('aria-hidden', 'true');
    if (card.classList.contains('history-card')) placeholder.classList.add('history-card');
    if (card.classList.contains('moon-card')) placeholder.classList.add('moon-card');
    if (card.classList.contains('near-card')) placeholder.classList.add('near-card');
    if (card.classList.contains('tides-card')) placeholder.classList.add('tides-card');
    placeholder.style.height = Math.max(72, Math.round(rect.height)) + 'px';
    if (card.parentNode) card.parentNode.insertBefore(placeholder, card);
    drag.offsetX = event.clientX - rect.left;
    drag.offsetY = event.clientY - rect.top;
    card.classList.add('is-dragging');
    card.style.width = rect.width + 'px';
    card.style.height = rect.height + 'px';
    card.style.left = rect.left + 'px';
    card.style.top = rect.top + 'px';
    document.documentElement.classList.add('is-card-dragging');
    flattenBand();
    drag.started = true;
    var cap = event.target;
    if (cap && cap.setPointerCapture) {
      try { cap.setPointerCapture(event.pointerId); } catch (err) {}
    }
  }

  function clearDragStyles(card) {
    card.classList.remove('is-dragging');
    card.style.width = '';
    card.style.height = '';
    card.style.left = '';
    card.style.top = '';
    document.documentElement.classList.remove('is-card-dragging');
    if (placeholder && placeholder.parentNode) placeholder.parentNode.removeChild(placeholder);
    placeholder = null;
  }

  function swallowClick(event) {
    event.preventDefault();
    event.stopPropagation();
    document.removeEventListener('click', swallowClick, true);
  }

  function beforeIdFromPlaceholder() {
    var node = placeholder ? placeholder.nextElementSibling : null;
    while (node) {
      if (node.classList && node.classList.contains('card') && node.id && node !== drag.card) return node.id;
      node = node.nextElementSibling;
    }
    return null;
  }

  function finishDrag(event, commit) {
    if (!drag || (event && event.pointerId !== drag.pointerId)) return;
    var card = drag.card;
    var started = drag.started;
    var beforeId = started && commit ? beforeIdFromPlaceholder() : null;
    if (started) clearDragStyles(card);
    drag = null;
    if (!started) return;
    if (commit) {
      state.order = dropBefore(state.order, card.id, beforeId);
      document.addEventListener('click', swallowClick, true);
      setTimeout(function () { document.removeEventListener('click', swallowClick, true); }, 0);
      apply({ reason: 'drop' });
    } else {
      apply({ save: false, reason: 'cancel' });
    }
  }

  function onPointerDown(event) {
    if (drag) return;
    if (event.button != null && event.button !== 0) return;
    if (!event.target || !event.target.closest) return;
    var handle = event.target.closest('.card-drag');
    var head = event.target.closest(HEADS);
    if (!head || !mainEl || !mainEl.contains(head)) return;
    var card = head.closest('.card');
    if (!card || !card.id || card.classList.contains('is-maximized')) return;
    if (card.classList.contains('is-layout-hidden') || card.hidden) return;
    if (!handle) {
      if (event.pointerType && event.pointerType !== 'mouse') return;
      if (event.target.closest(SKIP_DRAG)) return;
    }
    drag = {
      card: card,
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      started: false,
      handle: handle
    };
  }

  function onPointerMove(event) {
    if (!drag || event.pointerId !== drag.pointerId) return;
    if (!drag.started) {
      if (Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) < DRAG_THRESHOLD) return;
      beginDrag(event);
    }
    if (!drag.started) return;
    event.preventDefault();
    drag.card.style.left = (event.clientX - drag.offsetX) + 'px';
    drag.card.style.top = (event.clientY - drag.offsetY) + 'px';
    movePlaceholder(event.clientX, event.clientY);
    var edge = 56;
    if (event.clientY < edge) window.scrollBy(0, -14);
    else if (event.clientY > window.innerHeight - edge) window.scrollBy(0, 14);
  }

  function onPointerUp(event) {
    finishDrag(event, event.type !== 'pointercancel');
  }

  function init() {
    mainEl = document.querySelector('main.card-grid');
    if (!mainEl) return;
    bandEl = document.querySelector('.space-weather-band');
    defaults = cardElements().map(function (card) { return card.id; });
    mountHandles();
    mountEmpty();
    bindReset();
    state = normalize(readStorage(storage()), defaults);
    apply({ save: false, refit: false });
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('pointermove', onPointerMove, { passive: false });
    document.addEventListener('pointerup', onPointerUp);
    document.addEventListener('pointercancel', onPointerUp);
    document.addEventListener('orbitly:translated', function () { renderSettings(); });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
