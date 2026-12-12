import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Sky = require('../../main/resources/static/tonight-sky.js');
const root = new URL('../../main/resources/static/', import.meta.url);

const TEXT_KEYS = [
  'tonight_astro', 'tonight_civil', 'tonight_countdown_dawn', 'tonight_countdown_dusk',
  'tonight_countdown_now', 'tonight_dawn', 'tonight_day', 'tonight_dusk', 'tonight_kp',
  'tonight_nautical', 'tonight_no_night', 'tonight_now', 'tonight_sky_label'
];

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
  vm.runInContext(fs.readFileSync(new URL('i18n.js', root), 'utf8'), context);
  return context.I18n;
}

const I18n = loadI18n();

test('twilight follows the Sun altitude, and bands merge a run of the same phase', () => {
  assert.equal(Sky.twilightPhase(2), 'day');
  assert.equal(Sky.twilightPhase(0), 'day');
  assert.equal(Sky.twilightPhase(-0.1), 'civil');
  assert.equal(Sky.twilightPhase(-6), 'civil');
  assert.equal(Sky.twilightPhase(-6.1), 'nautical');
  assert.equal(Sky.twilightPhase(-12), 'nautical');
  assert.equal(Sky.twilightPhase(-12.1), 'astro');

  const bands = Sky.bandsFrom([
    { t: 0, sun: 4 },
    { t: 10, sun: 1 },
    { t: 20, sun: -3 },
    { t: 30, sun: -8 },
    { t: 40, sun: -15 },
    { t: 50, sun: -9 }
  ]);
  assert.deepEqual(bands.map((band) => band.phase), ['day', 'civil', 'nautical', 'astro', 'nautical']);
  assert.equal(bands[0].start, 0);
  assert.equal(bands[0].end, 20);
  assert.equal(bands[3].phase, 'astro');
  assert.deepEqual(Sky.bandsFrom([]), []);
});

test('time runs left to right and altitude runs upward', () => {
  const box = Sky.layoutBox(200, 100);
  assert.equal(Sky.fraction(5, 0, 10), 0.5);
  assert.equal(Sky.fraction(-5, 0, 10), 0);
  assert.equal(Sky.fraction(20, 0, 10), 1);
  const left = Sky.xOf(0, 0, 10, box);
  const right = Sky.xOf(10, 0, 10, box);
  assert.ok(right > left);
  assert.equal(Sky.timeOf(left, 0, 10, box), 0);
  assert.ok(Math.abs(Sky.timeOf((left + right) / 2, 0, 10, box) - 5) < 1e-9);
  const high = Sky.yOf(60, box);
  const horizon = Sky.yOf(0, box);
  const low = Sky.yOf(-8, box);
  assert.ok(high < horizon);
  assert.ok(horizon < low);

  const points = [{ t: 0, alt: 0 }, { t: 10, alt: 10 }];
  assert.equal(Sky.altAt(points, 5), 5);
  assert.equal(Sky.altAt(points, -1), 0);
  assert.equal(Sky.altAt(points, 12), 10);
  assert.equal(Sky.peakPoint(points).alt, 10);
  assert.equal(Sky.peakPoint([]), null);
});

test('a marker hit prefers the nearest dot inside the slop', () => {
  const dots = [{ id: 'Moon', x: 10, y: 10 }, { id: 'Jupiter', x: 40, y: 10 }];
  assert.equal(Sky.hitTest(dots, 12, 11, 16).id, 'Moon');
  assert.equal(Sky.hitTest(dots, 28, 10, 16).id, 'Jupiter');
  assert.equal(Sky.hitTest(dots, 80, 10, 16), null);
  const stars = Sky.starfield(12, 7);
  assert.equal(stars.length, 12);
  assert.deepEqual(stars, Sky.starfield(12, 7));
  assert.notDeepEqual(stars, Sky.starfield(12, 8));
});

test('showers within two days and passes inside the window are the only highlights', () => {
  const showers = Sky.activeShowers([
    { kind: 'meteor_shower', key: 'geminids', daysFromToday: 2, zhr: 150 },
    { kind: 'meteor_shower', key: 'ursids', daysFromToday: 10, zhr: 10 },
    { kind: 'solar_eclipse', key: 'solar_total', daysFromToday: 0 }
  ]);
  assert.deepEqual(showers.map((shower) => shower.key), ['geminids']);

  const passes = Sky.passesInWindow([
    { key: 'iss', start: 100, end: 180, maxEl: 40 },
    { key: 'iss', start: 50, end: 80, maxEl: 20 },
    { key: 'hubble', start: 500, end: 520, maxEl: 15 },
    { key: 'tiangong', start: 5, end: 9, maxEl: 30 }
  ], 40, 200);
  assert.equal(passes.length, 1);
  assert.equal(passes[0].craft, 'iss');
  assert.equal(passes[0].t, 50);
  assert.equal(passes[0].maxEl, 20);
});

test('the countdown clock stays in hours, minutes and seconds', () => {
  assert.equal(Sky.clockSpan(0), '0s');
  assert.equal(Sky.clockSpan(9000), '9s');
  assert.equal(Sky.clockSpan(125000), '2m 05s');
  assert.equal(Sky.clockSpan(2 * 3600000 + 3 * 60000), '2h 03m');
  assert.equal(Sky.clockSpan(-10), '0s');
  assert.equal(Sky.phaseKey(0), 'phase_new_moon');
  assert.equal(Sky.phaseKey(180), 'phase_full_moon');
  assert.equal(Sky.phaseKey(90), 'phase_first_quarter');
});

test('every language has the tonight sky strings and the script adds no English of its own', () => {
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    I18n.setLang(lang);
    for (const key of TEXT_KEYS) {
      const value = I18n.t(key, '2h 03m', 3.2);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-time|realtime|tiempo real|temps réel|tempo real|echtzeit|sunrise|sunset|moonphase/i.test(value), false, value);
      assert.equal(/\blive\b/i.test(value), false, value);
    }
  }
  I18n.setLang('en');
  assert.equal(I18n.t('tonight_now'), 'Now');
  assert.equal(I18n.t('tonight_astro'), 'Dark');
  assert.equal(I18n.t('tonight_countdown_dawn', '6h 02m'), 'Dawn in 6h 02m');
  I18n.setLang('de');
  assert.equal(I18n.t('tonight_dusk'), 'Abenddämmerung');
  assert.equal(I18n.t('tonight_now'), 'Jetzt');

  const src = fs.readFileSync(new URL('tonight-sky.js', root), 'utf8');
  for (const banned of ['real-time', 'realtime', 'sunrise', 'sunset', 'Moonphase', 'getCurrentPosition', 'requestBrowser']) {
    assert.equal(src.includes(banned), false, banned);
  }
  assert.equal(/\blive\b/i.test(src), false);
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.equal(worker.includes("'/tonight-sky.js'"), true);
  assert.equal(worker.includes("'/sky-views.css'"), true);
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  assert.match(html, /id="tonight-canvas"/);
  assert.match(html, /tonight-sky\.js\?v=/);
});
