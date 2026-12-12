import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Dome = require('../../main/resources/static/sky-dome.js');
const Astronomy = require('../../main/resources/static/vendor/astronomy.browser.min.js');
const root = new URL('../../main/resources/static/', import.meta.url);

const TEXT_KEYS = [
  'dome_alt', 'dome_az', 'dome_canvas', 'dome_countdown', 'dome_down', 'dome_empty',
  'dome_in_pass', 'dome_progress', 'dome_range'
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

test('the dome puts north up, east right, and the zenith in the centre', () => {
  const north = Dome.project(0, 0, 100, 100, 40);
  const east = Dome.project(90, 0, 100, 100, 40);
  const south = Dome.project(180, 0, 100, 100, 40);
  const west = Dome.project(270, 30, 100, 100, 40);
  const zenith = Dome.project(45, 90, 100, 100, 40);
  assert.ok(Math.abs(north.x - 100) < 1e-9);
  assert.ok(Math.abs(north.y - 60) < 1e-9);
  assert.ok(Math.abs(east.x - 140) < 1e-9);
  assert.ok(Math.abs(east.y - 100) < 1e-9);
  assert.ok(Math.abs(south.y - 140) < 1e-9);
  assert.ok(west.x < 100);
  assert.ok(Math.abs(west.y - 100) < 1e-6);
  assert.deepEqual(zenith, { x: 100, y: 100 });
  assert.equal(Dome.project(10, -1, 0, 0, 10), null);
  assert.equal(Dome.project(10, 91, 0, 0, 10), null);
  assert.equal(Dome.project(NaN, 10, 0, 0, 10), null);

  const hit = Dome.hitTest([{ id: 'sat:iss', x: 10, y: 10 }], 12, 12, 14);
  assert.equal(hit.id, 'sat:iss');
  assert.equal(Dome.hitTest([{ id: 'sat:iss', x: 10, y: 10 }], 40, 10, 14), null);
});

test('pass progress and the sweep stay inside one turn', () => {
  assert.equal(Dome.passProgress(0, 100, 25), 0.25);
  assert.equal(Dome.passProgress(0, 100, -1), null);
  assert.equal(Dome.passProgress(0, 100, 100), 1);
  assert.equal(Dome.passProgress(0, 0, 0), null);
  assert.equal(Dome.sweepAngle(0, 9000), 0);
  assert.ok(Math.abs(Dome.sweepAngle(4500, 9000) - 180) < 1e-9);
  assert.ok(Math.abs(Dome.sweepAngle(9000, 9000)) < 1e-9);
  assert.equal(Dome.clockSpan(65000), '1m 05s');
  assert.equal(Dome.clockSpan(3600000), '1h 00m');
});

test('planets and a radiant come from astronomy-engine horizons', () => {
  const when = new Date(Date.UTC(2026, 11, 12, 22, 0, 0));
  const observer = new Astronomy.Observer(51.36, 1.03, 0);
  const bodies = Dome.skyBodies(Astronomy, observer, when);
  assert.equal(bodies.length, 6);
  const moon = bodies.find((body) => body.id === 'moon');
  assert.equal(moon.kind, 'moon');
  assert.ok(moon.el >= -90 && moon.el <= 90);
  assert.ok(moon.az >= 0 && moon.az < 360);
  assert.equal(typeof moon.mag, 'number');
  assert.equal(bodies.filter((body) => body.kind === 'planet').length, 5);

  const look = Dome.radiantLook(Astronomy, observer, when, 112 / 15, 33);
  assert.ok(look);
  assert.ok(isFinite(look.az) && isFinite(look.el));
  assert.equal(Dome.radiantLook(Astronomy, observer, when, NaN, 33), null);
  const showers = Dome.activeShowers([
    { kind: 'meteor_shower', key: 'geminids', daysFromToday: 2, radiantRaHours: 7.47, radiantDecDeg: 33 },
    { kind: 'meteor_shower', key: 'ursids', daysFromToday: 12, radiantRaHours: 14, radiantDecDeg: 76 }
  ]);
  assert.deepEqual(showers.map((shower) => shower.key), ['geminids']);
});

test('every language has the dome strings and the script adds no English of its own', () => {
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    I18n.setLang(lang);
    for (const key of TEXT_KEYS) {
      const value = I18n.t(key, 'NW', 42, 30);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-time|realtime|tiempo real|temps réel|tempo real|echtzeit|sunrise|sunset|moonphase/i.test(value), false, value);
      assert.equal(/\blive\b/i.test(value), false, value);
    }
  }
  I18n.setLang('en');
  assert.equal(I18n.t('dome_empty'), 'Nothing above the horizon.');
  assert.equal(I18n.t('dome_countdown', '12m 04s'), 'Pass in 12m 04s');
  assert.equal(I18n.t('dome_progress', 40), '40% of this pass');
  assert.equal(I18n.t('dome_alt', 42), 'Altitude 42°');
  I18n.setLang('de');
  assert.equal(I18n.t('dome_down'), 'Unter dem Horizont');
  assert.equal(I18n.t('dome_in_pass'), 'Im Überflug');

  const src = fs.readFileSync(new URL('sky-dome.js', root), 'utf8');
  for (const banned of ['real-time', 'realtime', 'sunrise', 'sunset', 'Moonphase', 'getCurrentPosition', 'requestBrowser']) {
    assert.equal(src.includes(banned), false, banned);
  }
  assert.equal(/\blive\b/i.test(src), false);
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  assert.match(html, /id="dome-canvas"/);
  assert.match(html, /sky-dome\.js\?v=/);
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  assert.equal(worker.includes("'/sky-dome.js'"), true);
});
