import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Astronomy = require('../../main/resources/static/vendor/astronomy.browser.min.js');
const Compass = require('../../main/resources/static/meteor-showers.js');

const WHITSTABLE = { lat: 51.36, lon: 1.03 };
const SYDNEY = { lat: -33.87, lon: 151.21 };
const QUADRANTIDS = { ra: 230 / 15, dec: 49 };
const GEMINIDS = { ra: 112 / 15, dec: 33 };
const POLARIS = { ra: 2.5303, dec: 89.2641 };
const ACHERNAR = { ra: 1.6285, dec: -57.2368 };

const COPY_KEYS = [
  'rad_alt', 'rad_bearing', 'rad_below_rises', 'rad_below_stays',
  'rad_compass_align', 'rad_compass_align_aria', 'rad_compass_noloc',
  'rad_compass_north', 'rad_compass_north_aria',
  'rad_face', 'rad_look', 'rad_look_down', 'rad_look_rise'
];

const DIR_KEYS = [
  'rad_dir_n', 'rad_dir_nne', 'rad_dir_ne', 'rad_dir_ene', 'rad_dir_e', 'rad_dir_ese',
  'rad_dir_se', 'rad_dir_sse', 'rad_dir_s', 'rad_dir_ssw', 'rad_dir_sw', 'rad_dir_wsw',
  'rad_dir_w', 'rad_dir_wnw', 'rad_dir_nw', 'rad_dir_nnw'
];

function loadI18n(lang) {
  const context = {
    console,
    navigator: { language: lang, languages: [lang] },
    localStorage: { getItem() { return lang; }, setItem() {} },
    document: { documentElement: { lang }, querySelectorAll() { return []; } }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('../../main/resources/static/i18n.js', import.meta.url), 'utf8'), context);
  return context.I18n;
}

function fixAt(when, site, radiant) {
  return Compass.bearing(Astronomy, new Date(when), site.lat, site.lon, radiant.ra, radiant.dec);
}

function closeTo(actual, expected, tolerance) {
  assert.ok(Math.abs(actual - expected) <= tolerance, actual + ' not within ' + tolerance + ' of ' + expected);
}

test('16-point and 8-point labels follow the compass rose', () => {
  assert.equal(Compass.cardinal16(0), 'N');
  assert.equal(Compass.cardinal16(11), 'N');
  assert.equal(Compass.cardinal16(12), 'NNE');
  assert.equal(Compass.cardinal16(74), 'ENE');
  assert.equal(Compass.cardinal16(90), 'E');
  assert.equal(Compass.cardinal16(180), 'S');
  assert.equal(Compass.cardinal16(359), 'N');
  assert.equal(Compass.cardinal16(-10), 'N');
  assert.equal(Compass.cardinal8(0), 'N');
  assert.equal(Compass.cardinal8(22), 'N');
  assert.equal(Compass.cardinal8(23), 'NE');
  assert.equal(Compass.cardinal8(74), 'E');
  assert.equal(Compass.cardinal8(180), 'S');
  assert.equal(Compass.cardinal8(359), 'N');
});

test('Quadrantids from Whitstable before dawn are up in the ENE', () => {
  const when = new Date('2026-01-03T05:00:00Z');
  const fix = fixAt(when, WHITSTABLE, QUADRANTIDS);
  const hor = Astronomy.Horizon(when, new Astronomy.Observer(WHITSTABLE.lat, WHITSTABLE.lon, 0), QUADRANTIDS.ra, QUADRANTIDS.dec, 'normal');
  closeTo(fix.azimuth, hor.azimuth, 0.02);
  closeTo(fix.altitude, hor.altitude, 0.02);
  assert.equal(fix.up, true);
  assert.equal(fix.staysDown, false);
  assert.equal(fix.rise, null);
  assert.equal(fix.azimuthDeg, 74);
  assert.equal(fix.altitudeDeg, 58);
  assert.equal(fix.cardinal, 'ENE');
  assert.equal(fix.cardinal8, 'E');
  assert.ok(fix.altitude > 40);

  const copy = Compass.phrases(fix, loadI18n('en').t, '');
  assert.equal(copy.bearing, 'ENE · 74°');
  assert.equal(copy.alt, 'Alt 58°');
  assert.equal(copy.look, 'Look toward ENE');
  assert.equal(copy.status, 'Face ENE (74°) · 58° above horizon');
});

test('Geminids from Whitstable at noon are below the horizon and rise in the NNE', () => {
  const when = new Date('2026-12-14T12:00:00Z');
  const fix = fixAt(when, WHITSTABLE, GEMINIDS);
  assert.equal(fix.up, false);
  assert.equal(fix.staysDown, false);
  assert.ok(fix.altitude < 0);
  assert.equal(fix.cardinal, 'NNW');
  assert.ok(fix.rise);
  assert.equal(fix.rise.cardinal, 'NNE');
  assert.ok(fix.rise.azimuth > 15 && fix.rise.azimuth < 45);
  const expected = Date.parse('2026-12-14T16:05:29Z');
  assert.ok(Math.abs(fix.rise.time.getTime() - expected) < 8 * 60 * 1000);

  const clock = Compass.clockAtLongitude(fix.rise.time, WHITSTABLE.lon);
  const copy = Compass.phrases(fix, loadI18n('en').t, clock);
  assert.equal(copy.status, 'Below horizon · rises in the NNE · ~' + clock);
  assert.equal(copy.look, 'Rises toward NNE');
  assert.match(clock, /^\d{2}:\d{2}$/);
});

test('Polaris is north and above the horizon in England, and stays down in Sydney', () => {
  const when = '2026-06-21T00:00:00Z';
  const north = fixAt(when, WHITSTABLE, POLARIS);
  assert.equal(north.up, true);
  assert.equal(north.cardinal, 'N');
  assert.ok(north.altitude > 45 && north.altitude < 60);
  assert.ok(north.azimuth < 5 || north.azimuth > 355);

  const south = fixAt(when, SYDNEY, POLARIS);
  assert.equal(south.up, false);
  assert.equal(south.staysDown, true);
  assert.equal(south.rise, null);
  assert.equal(south.cardinal, 'N');
  assert.ok(south.altitude < -25 && south.altitude > -45);
  const copy = Compass.phrases(south, loadI18n('en').t, '');
  assert.equal(copy.status, 'Below horizon · stays below the horizon from here');
  assert.equal(copy.look, 'Below the horizon');
});

test('a southern star is high in the south from Sydney and stays down from Whitstable', () => {
  const when = '2026-11-15T12:00:00Z';
  const sydney = fixAt(when, SYDNEY, ACHERNAR);
  assert.equal(sydney.up, true);
  assert.equal(sydney.cardinal, 'S');
  assert.ok(sydney.altitude > 50);
  assert.ok(sydney.azimuth > 160 && sydney.azimuth < 200);

  const whitstable = fixAt('2026-11-15T22:00:00Z', WHITSTABLE, ACHERNAR);
  assert.equal(whitstable.up, false);
  assert.equal(whitstable.staysDown, true);
  assert.equal(whitstable.cardinal, 'S');
  assert.ok(whitstable.altitude < 0);
});

test('Geminids seen from Sydney while the radiant is down still name a rise direction', () => {
  const fix = fixAt('2026-12-14T02:00:00Z', SYDNEY, GEMINIDS);
  assert.equal(fix.up, false);
  assert.ok(fix.altitude < -50);
  assert.equal(fix.cardinal, 'W');
  assert.ok(fix.rise);
  assert.equal(fix.rise.cardinal, 'NE');
  const expected = Date.parse('2026-12-14T11:30:15Z');
  assert.ok(Math.abs(fix.rise.time.getTime() - expected) < 8 * 60 * 1000);
});

test('horizon span is centered on the radiant and azimuth increases to the right', () => {
  const half = 30 * Math.PI / 180;
  const scale = 200 / Math.tan(half);
  const span = Compass.horizonSpan(74, 400, scale);
  closeTo(span.center, 74, 1e-9);
  closeTo(span.halfDeg, 30, 0.05);
  const ticks = Compass.horizonTicks(span);
  const east = ticks.find((tick) => tick.code === 'E');
  const northEast = ticks.find((tick) => tick.code === 'NE');
  const center = ticks.find((tick) => tick.center);
  assert.ok(east);
  assert.ok(east.u > 0);
  assert.ok(northEast);
  assert.ok(northEast.u < 0);
  assert.ok(center);
  assert.equal(center.u, 0);
  assert.equal(ticks.some((tick) => tick.code === 'SE'), false);
});

test('bearing rejects a missing place or a declination off the sky', () => {
  const when = new Date('2026-01-03T05:00:00Z');
  assert.equal(Compass.bearing(null, when, 51, 0, 1, 10), null);
  assert.equal(Compass.bearing(Astronomy, when, 91, 0, 1, 10), null);
  assert.equal(Compass.bearing(Astronomy, when, 51, 0, 1, 120), null);
  assert.equal(Compass.bearing(Astronomy, when, Number.NaN, 0, 1, 10), null);
});

test('compass copy exists in every dashboard language', () => {
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    const i18n = loadI18n(lang);
    for (const key of COPY_KEYS.concat(DIR_KEYS)) {
      const text = i18n.t(key);
      assert.notEqual(text, key, lang + ' ' + key);
      assert.equal(/moonphase|real-time|\blive\b/i.test(text), false, text);
    }
  }
  assert.equal(loadI18n('de').t('rad_dir_e'), 'O');
  assert.equal(loadI18n('de').t('rad_dir_ene'), 'ONO');
  assert.equal(loadI18n('es').t('rad_dir_w'), 'O');
  assert.equal(loadI18n('pt').t('rad_dir_e'), 'L');
  const german = Compass.phrases(
    fixAt('2026-01-03T05:00:00Z', WHITSTABLE, QUADRANTIDS),
    loadI18n('de').t,
    ''
  );
  assert.equal(german.status, 'Blick nach ONO (74°) · 58° über dem Horizont');
  assert.equal(german.look, 'Blick nach ONO');
});
