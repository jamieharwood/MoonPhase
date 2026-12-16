/* Virtual-display slots. Slot 0 is the original /device page; 1–20 are ?slot=N. */
(function () {
  'use strict';

  var MAX_SLOT = 20;
  var STALE_MS = 180000;
  var CHANNEL = 'orbitly-device-slots';
  var CHANGED_KEY = 'orbitly-device-changed';
  var STATE_PREFIX = 'orbitly-device-';
  var OPEN_PREFIX = 'orbitly-device-open-';

  function parseSlot(raw) {
    var n = parseInt(raw == null || raw === '' ? '0' : String(raw), 10);
    if (!isFinite(n) || n < 0 || n > MAX_SLOT) return 0;
    return n;
  }

  function stateKey(slot) {
    return STATE_PREFIX + slot;
  }

  function stateSlot(key) {
    if (!key || key.indexOf(STATE_PREFIX) !== 0) return null;
    var rest = key.substring(STATE_PREFIX.length);
    if (!/^\d+$/.test(rest)) return null;
    var n = parseInt(rest, 10);
    if (n < 0 || n > MAX_SLOT) return null;
    return n;
  }

  function openKey(slot, tabId) {
    return OPEN_PREFIX + slot + '-' + tabId;
  }

  function parseOpenKey(key) {
    if (!key || key.indexOf(OPEN_PREFIX) !== 0) return null;
    var rest = key.substring(OPEN_PREFIX.length);
    var dash = rest.indexOf('-');
    if (dash <= 0) return null;
    var slotText = rest.substring(0, dash);
    if (!/^\d+$/.test(slotText)) return null;
    var slot = parseInt(slotText, 10);
    var tabId = rest.substring(dash + 1);
    if (!tabId || slot < 0 || slot > MAX_SLOT) return null;
    return { slot: slot, tabId: tabId };
  }

  function storedSlots(keys) {
    var slots = [];
    var seen = {};
    for (var i = 0; i < (keys || []).length; i++) {
      var slot = stateSlot(keys[i]);
      if (slot === null || seen[slot]) continue;
      seen[slot] = true;
      slots.push(slot);
    }
    slots.sort(function (a, b) { return a - b; });
    return slots;
  }

  function readPresence(storage) {
    var records = [];
    if (!storage || !storage.length) return records;
    for (var i = 0; i < storage.length; i++) {
      var key = storage.key(i);
      var parsed = parseOpenKey(key);
      if (!parsed) continue;
      var body = {};
      try { body = JSON.parse(storage.getItem(key) || '{}') || {}; }
      catch (e) { body = {}; }
      records.push({
        slot: parsed.slot,
        tabId: parsed.tabId,
        at: typeof body.at === 'number' ? body.at : 0,
        seen: typeof body.seen === 'number' ? body.seen : 0
      });
    }
    return records;
  }

  function fresh(record, now, staleMs) {
    if (!record || record.slot == null || !record.tabId) return false;
    if (record.slot < 0 || record.slot > MAX_SLOT) return false;
    var seen = typeof record.seen === 'number' ? record.seen : record.at;
    if (typeof seen !== 'number') return false;
    return now - seen <= (staleMs == null ? STALE_MS : staleMs);
  }

  function openSlots(records, now, staleMs) {
    var seen = {};
    var slots = [];
    (records || []).forEach(function (record) {
      if (!fresh(record, now, staleMs) || seen[record.slot]) return;
      seen[record.slot] = true;
      slots.push(record.slot);
    });
    slots.sort(function (a, b) { return a - b; });
    return slots;
  }

  function lowestFree(stored, open) {
    var blocked = {};
    (stored || []).forEach(function (n) { if (n >= 0 && n <= MAX_SLOT) blocked[n] = true; });
    (open || []).forEach(function (n) { if (n >= 0 && n <= MAX_SLOT) blocked[n] = true; });
    for (var n = 0; n <= MAX_SLOT; n++) if (!blocked[n]) return n;
    return null;
  }

  function href(slot) {
    return slot ? '/device?slot=' + slot : '/device';
  }

  function displayName(slot, state, serverName) {
    if (serverName && String(serverName).trim()) return String(serverName).trim();
    if (state && state.name && String(state.name).trim()) return String(state.name).trim();
    return slot === 0 ? 'Browser' : 'Browser ' + slot;
  }

  function entries(keys, read, namesById) {
    return storedSlots(keys).map(function (slot) {
      var state = {};
      try { state = (read && read(stateKey(slot))) || {}; }
      catch (e) { state = {}; }
      if (!state || typeof state !== 'object') state = {};
      var server = state.deviceId && namesById ? namesById[state.deviceId] : '';
      return {
        slot: slot,
        deviceId: state.deviceId || '',
        name: displayName(slot, state, server),
        href: href(slot),
        paired: !!state.secret
      };
    });
  }

  /** The earliest fresh claim owns the slot. A later tab must not start a session. */
  function role(slot, tabId, records, now, staleMs) {
    var freshClaims = [];
    (records || []).forEach(function (record) {
      if (!record || record.slot !== slot || !fresh(record, now, staleMs)) return;
      var at = typeof record.at === 'number' ? record.at : record.seen;
      freshClaims.push({ tabId: String(record.tabId), at: at });
    });
    if (!freshClaims.length) return { duplicate: false, holder: null };
    freshClaims.sort(function (a, b) {
      if (a.at !== b.at) return a.at - b.at;
      if (a.tabId < b.tabId) return -1;
      if (a.tabId > b.tabId) return 1;
      return 0;
    });
    var winner = freshClaims[0];
    var ours = String(tabId);
    var present = false;
    for (var i = 0; i < freshClaims.length; i++) if (freshClaims[i].tabId === ours) present = true;
    if (!present) return { duplicate: true, holder: winner.tabId };
    return { duplicate: winner.tabId !== ours, holder: winner.tabId };
  }

  var api = {
    MAX_SLOT: MAX_SLOT,
    STALE_MS: STALE_MS,
    CHANNEL: CHANNEL,
    CHANGED_KEY: CHANGED_KEY,
    parseSlot: parseSlot,
    stateKey: stateKey,
    openKey: openKey,
    parseOpenKey: parseOpenKey,
    storedSlots: storedSlots,
    readPresence: readPresence,
    openSlots: openSlots,
    lowestFree: lowestFree,
    href: href,
    displayName: displayName,
    entries: entries,
    role: role
  };

  if (typeof window !== 'undefined') window.OrbitlyDeviceSlots = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})();
