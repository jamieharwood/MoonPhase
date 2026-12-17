import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const root = new URL('../../main/resources/static/', import.meta.url);
const slots = require('../../main/resources/static/device-slots.js');

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

function storage(map) {
  const keys = Object.keys(map);
  return {
    get length() { return keys.length; },
    key(index) { return keys[index] || null; },
    getItem(key) { return Object.prototype.hasOwnProperty.call(map, key) ? map[key] : null; }
  };
}

test('a missing or out-of-range slot is the original display', () => {
  assert.equal(slots.parseSlot(null), 0);
  assert.equal(slots.parseSlot(''), 0);
  assert.equal(slots.parseSlot('0'), 0);
  assert.equal(slots.parseSlot('1'), 1);
  assert.equal(slots.parseSlot('20'), 20);
  assert.equal(slots.parseSlot('21'), 0);
  assert.equal(slots.parseSlot('-1'), 0);
  assert.equal(slots.parseSlot('nope'), 0);
  assert.equal(slots.parseSlot('2abc'), 2);
});

test('the next display takes the lowest slot that is neither saved nor open', () => {
  assert.equal(slots.lowestFree([], []), 0);
  assert.equal(slots.lowestFree([0], []), 1);
  assert.equal(slots.lowestFree([0, 2, 3], []), 1);
  assert.equal(slots.lowestFree([0, 1, 2], []), 3);
  assert.equal(slots.lowestFree([], [0, 1]), 2);
  assert.equal(slots.lowestFree([0, 1], [4]), 2);
  const full = [];
  for (let n = 0; n <= 20; n++) full.push(n);
  assert.equal(slots.lowestFree(full, []), null);
});

test('saved slots are the orbitly-device-N keys and an open tab is a separate claim', () => {
  const map = {
    'orbitly-device-0': '{"deviceId":"a","secret":"s","name":"Browser"}',
    'orbitly-device-2': '{"deviceId":"b"}',
    'orbitly-device-open-2-tab-a': '{"at":10,"seen":10}',
    'orbitly-device-open-4-tab-b': '{"at":11,"seen":11}',
    'orbitly-device-21': '{}',
    'orbitly-device-open': 'nope'
  };
  assert.deepEqual(slots.storedSlots(Object.keys(map)), [0, 2]);
  const open = slots.openSlots(slots.readPresence(storage(map)), 12, 5);
  assert.deepEqual(open, [2, 4]);
  assert.equal(slots.lowestFree(slots.storedSlots(Object.keys(map)), open), 1);
});

test('a stale claim does not keep a slot open', () => {
  const records = [{ slot: 3, tabId: 'tab-a', at: 0, seen: 0 }];
  assert.deepEqual(slots.openSlots(records, 10_000, 5_000), []);
  assert.deepEqual(slots.openSlots(records, 4_000, 5_000), [3]);
});

test('the earliest claim owns the slot and a later tab must not start a session', () => {
  const records = [
    { slot: 4, tabId: 'tab-b', at: 200, seen: 500 },
    { slot: 4, tabId: 'tab-a', at: 100, seen: 500 }
  ];
  assert.deepEqual(slots.role(4, 'tab-a', records, 500, 1000), { duplicate: false, holder: 'tab-a' });
  assert.deepEqual(slots.role(4, 'tab-b', records, 500, 1000), { duplicate: true, holder: 'tab-a' });
  assert.equal(slots.role(4, 'tab-b', records, 500, 1000).duplicate, true);
});

test('a claim that has gone quiet is ignored and an equal time yields to the smaller tab id', () => {
  const stale = [{ slot: 1, tabId: 'tab-a', at: 0, seen: 0 }];
  assert.deepEqual(slots.role(1, 'tab-b', stale, 10_000, 1000), { duplicate: false, holder: null });
  const tie = [
    { slot: 1, tabId: 'tab-b', at: 50, seen: 50 },
    { slot: 1, tabId: 'tab-a', at: 50, seen: 50 }
  ];
  assert.equal(slots.role(1, 'tab-b', tie, 50, 1000).duplicate, true);
  assert.equal(slots.role(1, 'tab-a', tie, 50, 1000).duplicate, false);
});

test('a tab that has not claimed yet is a duplicate when another tab holds the slot', () => {
  const records = [{ slot: 2, tabId: 'tab-a', at: 10, seen: 20 }];
  assert.equal(slots.role(2, 'tab-b', records, 20, 1000).duplicate, true);
  assert.equal(slots.role(2, 'tab-b', [], 20, 1000).duplicate, false);
});

test('a saved slot the current owner does not list is not paired, and only a listed slot is revoked', () => {
  const keys = ['orbitly-device-0', 'orbitly-device-1', 'orbitly-device-2'];
  const saved = {
    'orbitly-device-0': { deviceId: 'desk', secret: 's', name: 'Browser' },
    'orbitly-device-1': { deviceId: 'old', secret: 'gone', name: 'Browser 1' },
    'orbitly-device-2': { deviceId: 'hall', name: 'Browser 2' }
  };
  const entries = slots.entries(keys, (key) => saved[key], { desk: 'Kitchen' });
  assert.equal(entries[0].onOwner, true);
  assert.equal(entries[0].name, 'Kitchen');
  assert.equal(slots.shouldRevoke(entries[0]), true);
  assert.equal(entries[1].onOwner, false);
  assert.equal(entries[1].paired, true);
  assert.equal(entries[1].name, 'Browser 1');
  assert.equal(slots.shouldRevoke(entries[1]), false);
  assert.equal(entries[2].onOwner, false);
  assert.equal(slots.shouldRevoke(entries[2]), false);
  const unknown = slots.entries(keys, (key) => saved[key], null);
  assert.equal(unknown[0].onOwner, null);
  assert.equal(unknown[1].onOwner, null);
  assert.equal(slots.shouldRevoke(unknown[1]), false);
});

test('removing a slot clears its saved device and its open-tab claims, and no other slot', () => {
  const keys = [
    'orbitly-device-0',
    'orbitly-device-1',
    'orbitly-device-2',
    'orbitly-device-open-1-tab',
    'orbitly-device-open-2-tab-a',
    'orbitly-device-open-2-tab-b',
    'orbitly-device-open-10-tab',
    'orbitly-device-changed',
    'orbitly-owner'
  ];
  assert.deepEqual(slots.keysForSlot(2, keys), [
    'orbitly-device-2',
    'orbitly-device-open-2-tab-a',
    'orbitly-device-open-2-tab-b'
  ]);
  assert.deepEqual(slots.keysForSlot(1, keys), [
    'orbitly-device-1',
    'orbitly-device-open-1-tab'
  ]);
  assert.deepEqual(slots.keysForSlot(0, keys), ['orbitly-device-0']);
  assert.deepEqual(slots.keysForSlot(4, ['orbitly-device-open-4-tab-c']), [
    'orbitly-device-4',
    'orbitly-device-open-4-tab-c'
  ]);
  assert.deepEqual(slots.keysForSlot(21, keys), []);
  assert.deepEqual(slots.keysForSlot(-1, keys), []);
});

test('revoke finds the local slot that saved that device id', () => {
  const keys = ['orbitly-device-0', 'orbitly-device-3'];
  const saved = {
    'orbitly-device-0': { deviceId: 'desk', secret: 's' },
    'orbitly-device-3': { deviceId: 'hall', secret: 's' }
  };
  assert.equal(slots.slotForDevice(keys, (key) => saved[key], 'hall'), 3);
  assert.equal(slots.slotForDevice(keys, (key) => saved[key], 'desk'), 0);
  assert.equal(slots.slotForDevice(keys, (key) => saved[key], 'missing'), null);
  assert.equal(slots.slotForDevice(keys, (key) => saved[key], ''), null);
});

test('reopening a saved slot keeps its address and prefers the name from the server', () => {
  const keys = ['orbitly-device-0', 'orbitly-device-4'];
  const saved = {
    'orbitly-device-0': { deviceId: 'desk', secret: 's', name: 'Browser' },
    'orbitly-device-4': { deviceId: 'hall', name: 'Browser 4' }
  };
  const entries = slots.entries(keys, (key) => saved[key], { desk: 'Kitchen', hall: 'Hall' });
  assert.deepEqual(entries.map((entry) => entry.slot), [0, 4]);
  assert.equal(entries[0].href, '/device');
  assert.equal(entries[0].name, 'Kitchen');
  assert.equal(entries[0].paired, true);
  assert.equal(entries[1].href, '/device?slot=4');
  assert.equal(entries[1].name, 'Hall');
  assert.equal(entries[1].paired, false);
  assert.equal(slots.displayName(3, {}, ''), 'Browser 3');
  assert.equal(slots.href(0), '/device');
  assert.equal(slots.href(7), '/device?slot=7');
});

test('the devices header uses the same pill as the dashboard, and a display page only if it has that control', () => {
  const devices = read('devices.html');
  const dashboard = read('index.html');
  assert.match(devices, /href="style\.css\?v=/);
  assert.match(devices, /href="tour\.css\?v=/);
  assert.match(devices, /<a class="tour-btn" href="\/" data-i18n="dev_home">Dashboard<\/a>/);
  assert.match(dashboard, /<a class="tour-btn" id="devices-link"/);
  for (const name of ['devices.html', 'device.html', 'index.html']) {
    const html = read(name);
    if (html.includes('tour-btn')) assert.match(html, /href="tour\.css\?v=/, name + ' loads the pill style');
  }
});

test('the dashboard hides the Devices link until SHOW_DEVICES_LINK is turned on', () => {
  const dashboard = read('index.html');
  const css = read('devices.css');
  const devices = read('devices.html');
  assert.match(dashboard, /var SHOW_DEVICES_LINK = false;/);
  assert.match(dashboard, /<a class="tour-btn" id="devices-link" href="\/devices"[^>]*\shidden>/);
  assert.match(dashboard, /if \(SHOW_DEVICES_LINK\) document\.getElementById\('devices-link'\)\.hidden = false;/);
  // .tour-btn sets display:inline-flex, which would otherwise beat the hidden attribute.
  assert.match(css, /#devices-link\[hidden\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.match(devices, /data-i18n="dev_home">Dashboard<\/a>/);
  assert.doesNotMatch(devices, /SHOW_DEVICES_LINK|id="devices-link"/);
});

test('the devices page adds a slot instead of linking three fixed ones', () => {
  const html = read('devices.html');
  assert.match(html, /id="virtual-add"/);
  assert.match(html, /data-i18n="dev_virtual_add"/);
  assert.doesNotMatch(html, /slot=2|slot=3|dev_virtual_link|dev_virtual_2/);
  const page = read('devices.js');
  assert.match(page, /lowestFree\(/);
  assert.match(page, /OrbitlyDeviceSlots/);
});

test('a display that loses the slot does not open a second session', () => {
  const src = read('device.js');
  const html = read('device.html');
  assert.match(html, /id="busy-panel"/);
  assert.match(html, /data-i18n="board_already_open"/);
  assert.match(html, /This display is already open in another tab/);
  assert.match(src, /function begin\(\) \{[\s\S]*if \(duplicate\) return;[\s\S]*openSession\(\)/);
  assert.match(src, /BroadcastChannel/);
  assert.match(src, /addEventListener\('storage'/);
  const worker = read('service-worker.js');
  assert.match(worker, /\/device-slots\.js/);
});

test('each virtual slot can be removed, and an open tab is told to stop', () => {
  const page = read('devices.js');
  const html = read('devices.html');
  const css = read('devices.css');
  const display = read('device.js');
  const board = read('device.html');
  assert.match(page, /dev_virtual_remove/);
  assert.match(page, /window\.confirm\(t\('dev_virtual_remove_confirm'\)\)/);
  assert.match(page, /shouldRevoke\(fresh\)/);
  assert.match(page, /keysForSlot\(/);
  assert.match(page, /type: 'removed'/);
  assert.match(page, /dev_virtual_unpaired/);
  assert.match(page, /slotForDevice\(/);
  assert.match(page, /method: 'DELETE'/);
  assert.match(html, /device-slots\.js\?v=/);
  assert.match(html, /devices\.js\?v=/);
  assert.match(css, /\.virtual-list button\.danger/);
  assert.match(css, /\.virtual-badge/);
  assert.match(board, /id="removed-panel"/);
  assert.match(board, /data-i18n="board_removed"/);
  assert.match(board, /This display was removed/);
  assert.match(display, /msg\.type === 'removed'/);
  assert.match(display, /function showRemoved\(\)/);
  assert.match(display, /clearInterval\(heartbeatTimer\)/);
  assert.match(display, /localStorage\.removeItem\(storageKey\)/);
  assert.equal((page.match(/method: 'DELETE'/g) || []).length >= 2, true);
});

test('the new phrases exist in every language and do not say real-time', () => {
  const keys = ['dev_virtual_add', 'dev_virtual_full', 'dev_virtual_open', 'dev_virtual_remove',
    'dev_virtual_remove_confirm', 'dev_virtual_unpaired', 'dev_virtual_slot',
    'dev_virtual_slots', 'board_already_open', 'board_open_next', 'board_no_slot', 'board_removed'];
  const context = {
    console,
    navigator: { language: 'en', languages: ['en'] },
    localStorage: { getItem() { return 'en'; }, setItem() {} },
    document: { documentElement: { lang: 'en' }, querySelectorAll() { return []; } }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(read('i18n.js'), context);
  const bundles = {};
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    context.localStorage = { getItem() { return lang; }, setItem() {} };
    context.navigator = { language: lang, languages: [lang] };
    vm.runInContext(read('i18n.js'), context);
    bundles[lang] = context.I18n;
  }
  assert.equal(bundles.en.t('board_already_open'), 'This display is already open in another tab');
  assert.equal(bundles.en.t('board_removed'), 'This display was removed');
  assert.equal(bundles.en.t('dev_virtual_add'), 'Add a virtual display');
  assert.equal(bundles.en.t('dev_virtual_remove'), 'Remove');
  assert.equal(bundles.en.t('dev_virtual_unpaired'), 'Not paired');
  for (const key of keys) {
    for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
      const value = bundles[lang].t(key, 4);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|live data|moonphase/i.test(value), false, lang + ' ' + value);
    }
  }
});
