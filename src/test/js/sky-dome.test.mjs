import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Dome = require('../../main/resources/static/sky-dome.js');
const Passes = require('../../main/resources/static/passes.js');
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

test('pass progress stays inside one pass and the countdown stays compact', () => {
  assert.equal(Dome.passProgress(0, 100, 25), 0.25);
  assert.equal(Dome.passProgress(0, 100, -1), null);
  assert.equal(Dome.passProgress(0, 100, 100), 1);
  assert.equal(Dome.passProgress(0, 0, 0), null);
  assert.equal(Dome.clockSpan(65000), '1m 05s');
  assert.equal(Dome.clockSpan(3600000), '1h 00m');
});

test('the overhead dial is a fixed compass rose with a bearing needle', () => {
  const marks = Dome.compassMarks();
  assert.equal(marks.length, 72);
  assert.equal(marks.filter((mark) => mark.rank === 'minor').length, 48);
  assert.equal(marks.filter((mark) => mark.rank === 'medium').length, 16);
  assert.equal(marks.filter((mark) => mark.rank === 'major').length, 4);
  assert.equal(marks.filter((mark) => mark.rank === 'cardinal').length, 4);
  assert.deepEqual(marks.find((mark) => mark.deg === 5), { deg: 5, rank: 'minor' });
  assert.deepEqual(marks.find((mark) => mark.deg === 10), { deg: 10, rank: 'minor' });
  assert.deepEqual(marks.find((mark) => mark.deg === 15), { deg: 15, rank: 'medium' });
  assert.deepEqual(marks.find((mark) => mark.deg === 30), { deg: 30, rank: 'medium' });
  assert.deepEqual(marks.find((mark) => mark.deg === 45), { deg: 45, rank: 'major' });
  assert.deepEqual(marks.find((mark) => mark.deg === 0), { deg: 0, rank: 'cardinal' });
  assert.deepEqual(marks.find((mark) => mark.deg === 90), { deg: 90, rank: 'cardinal' });
  assert.equal(marks.some((mark) => mark.deg % 5 !== 0), false);

  const points = Dome.compassPoints();
  assert.deepEqual(points.map((point) => point.deg), [0, 45, 90, 135, 180, 225, 270, 315]);
  assert.deepEqual(points.map((point) => point.key), [
    'passes_compass_n', 'passes_compass_ne', 'passes_compass_e', 'passes_compass_se',
    'passes_compass_s', 'passes_compass_sw', 'passes_compass_w', 'passes_compass_nw'
  ]);
  assert.equal(points[0].north, true);
  assert.equal(points.filter((point) => point.cardinal).length, 4);

  const north = Dome.needleTip(0, 100, 100, 40);
  const east = Dome.needleTip(90, 100, 100, 40);
  const south = Dome.needleTip(180, 100, 100, 40);
  assert.ok(Math.abs(north.x - 100) < 1e-9);
  assert.ok(north.y < 100);
  assert.ok(east.x > 100);
  assert.ok(Math.abs(east.y - 100) < 1e-9);
  assert.ok(Math.abs(south.x - 100) < 1e-6);
  assert.ok(south.y > 100);

  assert.deepEqual(Dome.bearingOf(0), { degrees: 0, key: 'passes_compass_n' });
  assert.deepEqual(Dome.bearingOf(45), { degrees: 45, key: 'passes_compass_ne' });
  assert.deepEqual(Dome.bearingOf(202.4), { degrees: 202, key: 'passes_compass_ssw' });
  assert.deepEqual(Dome.bearingOf(359.6), { degrees: 0, key: 'passes_compass_n' });
  assert.equal(Dome.bearingOf(NaN), null);
  for (let deg = 0; deg < 360; deg += 7.5) {
    assert.equal(Dome.bearingOf(deg).key, Passes.compassKey(deg), String(deg));
  }

  const frame = Dome.frameFor(240, 240);
  assert.ok(frame.horizon < frame.bezel);
  assert.ok(frame.bezel < 120);
  assert.ok(frame.northTip < 120);
  assert.ok(frame.radius === frame.horizon);
  const phone = Dome.frameFor(390, 220);
  assert.ok(phone.northTip < phone.size / 2);
  assert.equal(frame.drawable, true);
  assert.equal(phone.drawable, true);
  // A hidden card measures 0x0 (fit() floors it to 2px): nothing is drawn and no radius goes negative.
  for (const [w, h] of [[0, 0], [2, 2], [20, 20], [NaN, NaN]]) {
    const tiny = Dome.frameFor(w, h);
    assert.equal(tiny.drawable, false, `${w}x${h}`);
    assert.ok(tiny.bezel >= 0 && tiny.horizon >= 0, `${w}x${h}`);
  }
  assert.equal(Dome.frameFor(40, 40).drawable, true);

  assert.equal(Dome.palette(false).sweep, undefined);
  assert.equal(Dome.palette(true).sweep, undefined);
  assert.equal(typeof Dome.palette(true).bezel, 'string');
  assert.equal(typeof Dome.palette(true).north, 'string');
  assert.equal(Dome.sweepAngle, undefined);

  const src = fs.readFileSync(new URL('sky-dome.js', root), 'utf8');
  const css = fs.readFileSync(new URL('sky-views.css', root), 'utf8');
  assert.equal(/sweep|radar/i.test(src), false);
  assert.equal(/sweep|radar/i.test(css), false);
  assert.match(src, /compassMarks/);
  assert.match(src, /drawNeedle/);
  assert.match(src, /visibilitychange/);
  assert.match(src, /prefers-reduced-motion/);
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
  assert.equal(I18n.t('dome_az', 45, 'NE'), 'Azimuth 45° NE');
  assert.equal(I18n.t('dome_canvas'), 'Compass view of the sky, north up. Rings mark 30°, 60° and the horizon.');
  I18n.setLang('de');
  assert.equal(I18n.t('dome_az', 45, 'NO'), 'Azimut 45° NO');
  I18n.setLang('es');
  assert.equal(I18n.t('dome_az', 202, 'SSO'), 'Acimut 202° SSO');
  I18n.setLang('fr');
  assert.equal(I18n.t('dome_az', 270, 'O'), 'Azimut 270° O');
  I18n.setLang('pt');
  assert.equal(I18n.t('dome_az', 180, 'S'), 'Azimute 180° S');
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
