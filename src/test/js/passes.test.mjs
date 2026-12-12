import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const satellite = require('../../main/resources/static/vendor/satellite.min.js');
const Astronomy = require('../../main/resources/static/vendor/astronomy.browser.min.js');
const Sky = require('../../main/resources/static/sky-map.js');
const Passes = require('../../main/resources/static/passes.js');

const WHITSTABLE = { lat: 51.3607, lon: 1.0257 };
const SUN = { x: 149597870.7, y: 0, z: 0 };

const TEXT_KEYS = [
  'card_passes', 'passes_attribution', 'passes_calculated', 'passes_empty', 'passes_epoch_old',
  'passes_list_label', 'passes_map_label', 'passes_max', 'passes_prompt', 'passes_rise_set',
  'passes_visible', 'passes_working', 'passes_you', 'sat_hubble', 'sat_iss', 'sat_tiangong'
].concat(Passes.COMPASS_KEYS);

function loadI18n() {
  const context = {
    console,
    navigator: { language: 'en', languages: ['en'] },
    localStorage: { getItem() { return 'en'; }, setItem() {} },
    document: {
      documentElement: { lang: 'en' },
      querySelectorAll() { return []; }
    }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('../../main/resources/static/i18n.js', import.meta.url), 'utf8'), context);
  return context.I18n;
}

const I18n = loadI18n();

function noAntimeridianJump(segments) {
  for (const segment of segments) {
    for (let i = 1; i < segment.length; i++) {
      assert.ok(Math.abs(segment[i].lon - segment[i - 1].lon) <= 180, JSON.stringify(segment));
    }
  }
}

test('compass points use sixteen headings and wrap at north', () => {
  assert.equal(Passes.compassKey(0), 'passes_compass_n');
  assert.equal(Passes.compassKey(11.24), 'passes_compass_n');
  assert.equal(Passes.compassKey(11.25), 'passes_compass_nne');
  assert.equal(Passes.compassKey(22.5), 'passes_compass_nne');
  assert.equal(Passes.compassKey(90), 'passes_compass_e');
  assert.equal(Passes.compassKey(180), 'passes_compass_s');
  assert.equal(Passes.compassKey(270), 'passes_compass_w');
  assert.equal(Passes.compassKey(359), 'passes_compass_n');
  assert.equal(Passes.compassKey(-22.5), 'passes_compass_nnw');
  assert.equal(Passes.compassKey(720), 'passes_compass_n');
  assert.equal(Passes.COMPASS_KEYS.length, 16);
});

test('ground-track segments stop at the antimeridian', () => {
  const east = Sky.splitAtAntimeridian([
    { lon: 170, lat: 10 },
    { lon: -170, lat: 12 }
  ]);
  assert.equal(east.length, 2);
  assert.equal(east[0][0].lon, 170);
  assert.equal(east[0][east[0].length - 1].lon, 180);
  assert.equal(east[1][0].lon, -180);
  assert.equal(east[1][east[1].length - 1].lon, -170);
  assert.ok(Math.abs(east[0][1].lat - 11) < 0.01);
  noAntimeridianJump(east);

  const west = Sky.splitAtAntimeridian([
    { lon: -170, lat: 0 },
    { lon: 170, lat: 4 }
  ]);
  assert.equal(west.length, 2);
  assert.equal(west[0][west[0].length - 1].lon, -180);
  assert.equal(west[1][0].lon, 180);
  noAntimeridianJump(west);

  const quiet = Sky.splitAtAntimeridian([
    { lon: 1, lat: 51 },
    { lon: 2, lat: 52 },
    { lon: -10, lat: 40 }
  ]);
  assert.equal(quiet.length, 1);
  assert.equal(quiet[0].length, 3);
  assert.deepEqual(Sky.splitAtAntimeridian([]), []);
  assert.deepEqual(Sky.project(-180, 90), { x: 0, y: 0 });
  assert.deepEqual(Sky.project(180, -90), { x: 360, y: 180 });
  assert.deepEqual(Sky.project(0, 0), { x: 180, y: 90 });
});

test('the next overhead arc is the pass still ahead, thinned from the samples', () => {
  const samples = [
    { t: 0, el: -2, az: 10 },
    { t: 1000, el: 5, az: 20 },
    { t: 2000, el: 40, az: 90 },
    { t: 3000, el: -1, az: 180 },
    { t: 4000, el: 12, az: 200 },
    { t: 5000, el: -4, az: 220 }
  ];
  const now = Passes.nextArc(samples, 1500);
  assert.equal(now.start, 1000);
  assert.equal(now.end, 2000);
  assert.equal(now.maxEl, 40);
  assert.ok(now.points.length >= 2);
  assert.ok(now.points.every((point) => point.el >= 0));
  const later = Passes.nextArc(samples, 3500);
  assert.equal(later.start, 4000);
  assert.equal(later.end, 4000);
  assert.equal(Passes.nextArc(samples, 6000), null);
  assert.equal(Passes.nextArc([], 0), null);
});

test('the Earth-shadow test marks the night side and leaves the day side sunlit', () => {
  assert.equal(Passes.sunlit({ x: 7000, y: 0, z: 0 }, SUN), true);
  assert.equal(Passes.inEarthShadow({ x: -7000, y: 0, z: 0 }, SUN), true);
  assert.equal(Passes.sunlit({ x: -8000, y: 500, z: 0 }, SUN), false);
  assert.equal(Passes.sunlit({ x: -1000, y: 12000, z: 0 }, SUN), true);
  assert.equal(Passes.sunlit(null, SUN), false);
});

test('an ISS element set predicts a pass over Whitstable', () => {
  const omm = JSON.parse(fs.readFileSync(new URL('../resources/feeds/omm-iss.json', import.meta.url), 'utf8'))[0];
  const satrec = satellite.json2satrec(omm);
  assert.equal(satrec.error, 0);
  const start = Date.parse(omm.EPOCH.endsWith('Z') ? omm.EPOCH : omm.EPOCH + 'Z');
  const passes = Passes.predictPasses(satrec, WHITSTABLE, start, {
    satellite,
    astronomy: Astronomy,
    key: 'iss'
  });
  assert.ok(passes.length >= 1, 'expected a pass above 10°');
  const best = passes.reduce((a, b) => a.maxEl >= b.maxEl ? a : b);
  assert.equal(best.key, 'iss');
  assert.ok(best.maxEl >= 10 && best.maxEl <= 90, String(best.maxEl));
  assert.ok(best.start.getTime() >= start);
  assert.ok(best.start.getTime() <= start + 48 * 60 * 60 * 1000);
  assert.ok(Passes.COMPASS_KEYS.includes(best.riseKey), best.riseKey);
  assert.ok(Passes.COMPASS_KEYS.includes(best.setKey), best.setKey);
  assert.equal(typeof best.visible, 'boolean');
  assert.ok(best.end instanceof Date);
  assert.ok(best.end.getTime() >= best.start.getTime());
  assert.equal(Object.hasOwn(best, 'sunAlt'), false);
  assert.equal(JSON.stringify(best).toLowerCase().includes('sunrise'), false);
  assert.equal(JSON.stringify(best).toLowerCase().includes('sunset'), false);
});

test('every language has the pass strings and the scripts add no English of their own', () => {
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    I18n.setLang(lang);
    for (const key of TEXT_KEYS) {
      const value = I18n.t(key, 'ISS', 'NW', 'SE');
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-time|realtime|tiempo real|temps réel|tempo real|echtzeit|sunrise|sunset|moonphase/i.test(value), false, value);
      assert.equal(/\blive\b/i.test(value), false, value);
    }
  }
  I18n.setLang('en');
  assert.equal(I18n.t('passes_calculated'), 'Positions are calculated from the latest orbital elements.');
  assert.equal(I18n.t('passes_attribution'), 'Orbital elements by CelesTrak');
  assert.equal(I18n.t('passes_visible'), 'Visible');
  assert.equal(I18n.t('passes_you'), 'You');
  I18n.setLang('de');
  assert.equal(I18n.t('passes_compass_e'), 'O');
  assert.equal(I18n.t('passes_visible'), 'Sichtbar');
  assert.equal(I18n.t('card_passes').includes('Überflüge'), true);

  for (const file of ['passes.js', 'sky-map.js']) {
    const src = fs.readFileSync(new URL('../../main/resources/static/' + file, import.meta.url), 'utf8');
    for (const banned of ['real-time', 'realtime', 'sunrise', 'sunset', 'Moonphase', 'getCurrentPosition', 'requestBrowser', 'Use my location']) {
      assert.equal(src.includes(banned), false, file + ' ' + banned);
    }
    assert.equal(/\blive\b/i.test(src), false, file);
  }

  const worker = fs.readFileSync(new URL('../../main/resources/static/service-worker.js', import.meta.url), 'utf8');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  for (const asset of ['/passes.js', '/sky-map.js', '/vendor/satellite.min.js', '/vendor/world-110m.json']) {
    assert.equal(worker.includes("'" + asset + "'"), true, asset);
  }
});
