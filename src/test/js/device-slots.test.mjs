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

test('the new phrases exist in every language and do not say real-time', () => {
  const keys = ['dev_virtual_add', 'dev_virtual_full', 'dev_virtual_open', 'dev_virtual_slot',
    'dev_virtual_slots', 'board_already_open', 'board_open_next', 'board_no_slot'];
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
  assert.equal(bundles.en.t('dev_virtual_add'), 'Add a virtual display');
  for (const key of keys) {
    for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
      const value = bundles[lang].t(key, 4);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|live data|moonphase/i.test(value), false, lang + ' ' + value);
    }
  }
});
