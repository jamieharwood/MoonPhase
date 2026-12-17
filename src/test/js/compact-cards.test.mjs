import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const root = new URL('../../main/resources/static/', import.meta.url);
const compact = require('../../main/resources/static/compact-cards.js');

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

const KEYS = [
  'mc_kicker_moon', 'mc_kicker_tides', 'mc_kicker_tonight', 'mc_kicker_aurora', 'mc_kicker_solar', 'mc_kicker_launches',
  'mc_kicker_radiant', 'mc_kicker_system', 'mc_kicker_earth', 'mc_kicker_near', 'mc_kicker_passes',
  'mc_kicker_deep', 'mc_kicker_seasons', 'mc_kicker_sky', 'mc_kicker_asteroids', 'mc_kicker_comets',
  'mc_kicker_history', 'mc_in_days', 'mc_per_hour', 'mc_km', 'mc_au', 'mc_sun_earth', 'mc_people',
  'mc_add_location', 'mc_next_pass', 'mc_next_eclipse', 'eclipse_solar_total', 'eclipse_lunar_total',
  'mc_miss', 'mc_magnitude', 'mc_latest', 'mc_moon_lit', 'mc_tidal'
];

test('every dashboard card has one micro-card, in page order', () => {
  const html = read('index.html');
  const ids = [...html.matchAll(/class="card(?:\s[^"]*)?" id="([^"]+)"/g)].map((match) => match[1]);
  assert.deepEqual(ids, compact.dashboardIds());
  assert.equal(new Set(ids).size, ids.length);
  assert.equal(compact.microId('card-solar'), 'system');
  assert.equal(compact.microId('solar-activity'), 'solar');
  assert.equal(compact.microId('card-events'), 'seasons');
  assert.equal(compact.microId('card-sky'), 'sky');
  assert.equal(compact.microId('swx'), 'aurora');
});

test('an unchanged compact order is a no-op and a new card does not move the others', () => {
  const same = compact.reconcile(['card-moon', 'card-tides'], ['card-moon', 'card-tides']);
  assert.equal(same.unchanged, true);
  assert.deepEqual(same.remove, []);
  assert.deepEqual(same.create, []);
  assert.deepEqual(same.move, []);
  const added = compact.reconcile(['card-moon', 'card-earth'], ['card-moon', 'card-tides', 'card-earth']);
  assert.equal(added.unchanged, false);
  assert.deepEqual(added.create, ['card-tides']);
  assert.deepEqual(added.move, []);
  assert.deepEqual(added.remove, []);
  const dropped = compact.reconcile(['card-moon', 'solar-activity', 'card-earth'], ['card-moon', 'card-earth']);
  assert.deepEqual(dropped.remove, ['solar-activity']);
  assert.deepEqual(dropped.move, []);
  const swapped = compact.reconcile(['card-moon', 'card-earth'], ['card-earth', 'card-moon']);
  assert.deepEqual(swapped.move, ['card-earth']);
  assert.deepEqual(swapped.create, []);
});

test('compact order follows the dashboard and skips hidden cards', () => {
  const cards = [
    { id: 'card-history', hidden: false, layoutHidden: false },
    { id: 'card-moon', hidden: false, layoutHidden: true },
    { id: 'solar-activity', hidden: true, layoutHidden: false },
    { id: 'card-tides', hidden: false, layoutHidden: false },
    { id: 'not-a-card', hidden: false, layoutHidden: false }
  ];
  assert.deepEqual(compact.sequence(cards), [
    { id: 'card-history', card: 'history' },
    { id: 'card-tides', card: 'tides' }
  ]);
  const shown = compact.dashboardIds().map((id) => ({ id: id, hidden: false, layoutHidden: false }));
  assert.deepEqual(compact.sequence(shown).map((item) => item.card), compact.ORDER.map((row) => row[1]));
});

test('the page builds that strip from the dashboard and the new faces are translated', () => {
  const app = read('app.js');
  const html = read('index.html');
  const css = read('devices.css');
  const worker = read('service-worker.js');
  const face = read('micro-card.js');
  assert.match(app, /OrbitlyCompact\.sequence\(readDashboard\(\)\)/);
  assert.match(app, /OrbitlyCompact\.reconcile\(/);
  assert.match(app, /OrbitlyMicroCard\.loadAll\(\)/);
  assert.doesNotMatch(app, /replaceChildren/);
  assert.match(app, /Retry-After/);
  assert.match(html, /id="compact-grid" class="compact-grid" hidden><\/div>/);
  assert.match(html, /compact-cards\.js\?v=/);
  assert.match(worker, /\/compact-cards\.js/);
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.match(css, /@media \(max-width: 420px\)/);
  assert.match(face, /function paintRadiant/);
  assert.match(face, /function paintSeasons/);
  assert.match(face, /function paintSky/);
  assert.doesNotMatch(face, /sunrise|sunset/i);
  const context = { console, navigator: { language: 'en', languages: ['en'] }, localStorage: { getItem() { return null; } } };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(read('i18n.js'), context);
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    context.localStorage = { getItem() { return lang; } };
    vm.runInContext(read('i18n.js'), context);
    for (const key of KEYS) {
      const value = context.I18n.t(key, 2);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(typeof value, 'string', lang + ' ' + key);
    }
  }
});
