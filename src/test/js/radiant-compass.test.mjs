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
  'rad_compass_align', 'rad_compass_align_aria', 'rad_compass_denied', 'rad_compass_heading',
  'rad_compass_noloc', 'rad_compass_north', 'rad_compass_north_aria',
  'rad_compass_pause', 'rad_compass_pause_aria', 'rad_compass_tracking', 'rad_compass_unsupported',
  'rad_compass_use', 'rad_compass_use_aria',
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
  assert.equal(loadI18n('en').t('rad_compass_use'), 'Use phone compass');
  assert.equal(loadI18n('en').t('rad_compass_pause'), 'Pause compass');
  assert.equal(loadI18n('en').t('rad_compass_heading', 'N', 12), 'Compass tracking · N 12°');
});

test('iOS webkitCompassHeading is a clockwise compass and ignores alpha', () => {
  const portrait = Compass.headingFromEvent({
    webkitCompassHeading: 12,
    alpha: 200,
    beta: 40,
    gamma: 10
  }, 0);
  assert.equal(portrait.heading, 12);
  assert.equal(portrait.absolute, true);
  assert.equal(portrait.source, 'webkit');

  const landscape = Compass.headingFromEvent({ webkitCompassHeading: 20, alpha: 5 }, 90);
  assert.equal(landscape.heading, 110);

  const clockwise = Compass.headingFromEvent({ webkitCompassHeading: 20 }, -90);
  assert.equal(clockwise.heading, 290);

  const north = Compass.headingFromEvent({ webkitCompassHeading: 0, alpha: 90 }, 0);
  assert.equal(north.heading, 0);
});

test('Android absolute and relative alpha both produce a heading, and absolute wins once seen', () => {
  const uprightEast = {
    type: 'deviceorientationabsolute',
    absolute: true,
    alpha: 270,
    beta: 90,
    gamma: 0
  };
  const absolute = Compass.headingFromEvent(uprightEast, 0);
  assert.equal(absolute.source, 'absolute');
  assert.equal(absolute.absolute, true);
  closeTo(absolute.heading, 90, 0.05);

  const tilted = Compass.headingFromEvent({
    type: 'deviceorientationabsolute',
    absolute: true,
    alpha: 270,
    beta: 40,
    gamma: 0
  }, 0);
  closeTo(tilted.heading, 90, 0.05);

  const relative = Compass.headingFromEvent({ type: 'deviceorientation', absolute: false, alpha: 20, beta: 70, gamma: 0 }, 0);
  assert.equal(relative.absolute, false);
  assert.equal(relative.source, 'alpha');
  closeTo(relative.heading, Compass.wrap360(360 - 20), 0.05);

  const first = Compass.acceptHeading(relative, false);
  assert.equal(first.accept, true);
  assert.equal(first.absoluteSeen, false);
  const promoted = Compass.acceptHeading(absolute, false);
  assert.equal(promoted.accept, true);
  assert.equal(promoted.absoluteSeen, true);
  const ignored = Compass.acceptHeading(relative, true);
  assert.equal(ignored.accept, false);
  assert.equal(ignored.absoluteSeen, true);
  assert.equal(Compass.acceptHeading(null, true).accept, false);
});

test('screen orientation is added so portrait and landscape share a screen-up heading', () => {
  assert.equal(Compass.readScreenAngle({ orientation: { angle: 90 } }, 0), 90);
  assert.equal(Compass.readScreenAngle({ orientation: { angle: 0 } }, 180), 0);
  assert.equal(Compass.readScreenAngle(null, -90), -90);
  assert.equal(Compass.readScreenAngle({}, undefined), 0);
  assert.equal(Compass.readScreenAngle(null, null), 0);

  const event = { absolute: true, alpha: 0, beta: 90, gamma: 0 };
  assert.equal(Compass.headingFromEvent(event, 0).heading, 0);
  assert.equal(Compass.headingFromEvent(event, 90).heading, 90);
  assert.equal(Compass.headingFromEvent(event, -90).heading, 270);
  assert.equal(Compass.headingFromEvent(event, 180).heading, 180);
});

test('tilt toward the sky keeps the same facing and does not flip near the zenith', () => {
  closeTo(Compass.tiltCompensatedHeading(270, 90, 0), 90, 0.05);
  closeTo(Compass.tiltCompensatedHeading(270, 40, 0), 90, 0.05);
  assert.equal(Compass.tiltCompensatedHeading(270, 5, 0), null);
  assert.equal(Compass.tiltCompensatedHeading(270, -5, 0), null);
  assert.equal(Compass.tiltCompensatedHeading(10, null, 0), null);

  const lookingUp = Compass.headingFromEvent({ absolute: true, alpha: 270, beta: 40, gamma: 0 }, 0);
  const nearZenith = Compass.headingFromEvent({ absolute: true, alpha: 270, beta: -5, gamma: 0 }, 0);
  closeTo(lookingUp.heading, 90, 0.05);
  closeTo(nearZenith.heading, 90, 0.05);

  const rolled = Compass.tiltCompensatedHeading(15, 70, 25);
  assert.equal(Number.isFinite(rolled), true);
  assert.ok(Math.abs(Compass.signedDelta(rolled, Compass.wrap360(360 - 15))) > 5);
});

test('smoothing crosses north along the short arc', () => {
  let eastward = 350;
  const eastSteps = [];
  for (let i = 0; i < 6; i++) {
    eastward = Compass.smoothHeading(eastward, 10, 0.5);
    eastSteps.push(eastward);
  }
  assert.equal(eastSteps[0], 0);
  eastSteps.forEach((step) => {
    assert.ok(step >= 350 || step <= 10, step);
  });
  assert.ok(eastSteps[eastSteps.length - 1] <= 10);
  assert.ok(eastSteps[eastSteps.length - 1] > 8);

  let westward = 10;
  const westSteps = [];
  for (let i = 0; i < 6; i++) {
    westward = Compass.smoothHeading(westward, 350, 0.5);
    westSteps.push(westward);
  }
  assert.equal(westSteps[0], 0);
  westSteps.forEach((step) => {
    assert.ok(step <= 10 || step >= 350, step);
  });
  assert.equal(Compass.smoothHeading(10, 350, 1), 350);
  assert.equal(Compass.smoothHeading(null, 350, 0.5), 350);
  assert.equal(Number.isNaN(Compass.smoothHeading(null, Number.NaN, 1)), true);

  const readout = Compass.headingReadout(359.6);
  assert.equal(readout.cardinal, 'N');
  assert.equal(readout.degrees, 0);
});

test('phones without a permission gesture track while the card is visible, and iOS waits for a tap', () => {
  const android = Compass.compassControl({
    mobile: true,
    needsGesture: false,
    cardVisible: true,
    permission: 'unknown',
    userPaused: false
  });
  assert.equal(android.listen, true);
  assert.equal(android.button, 'pause');
  assert.equal(android.prompt, false);
  assert.equal(android.note, '');

  const hidden = Compass.compassControl({
    mobile: true,
    needsGesture: false,
    cardVisible: false,
    permission: 'unknown',
    userPaused: false
  });
  assert.equal(hidden.listen, false);
  assert.equal(hidden.button, 'hidden');

  const ios = Compass.compassControl({
    mobile: true,
    needsGesture: true,
    cardVisible: true,
    permission: 'unknown',
    userPaused: false
  });
  assert.equal(ios.listen, false);
  assert.equal(ios.button, 'use');
  assert.equal(ios.prompt, true);
  assert.equal(Compass.needsCompassGesture({ requestPermission() {} }), true);
  assert.equal(Compass.needsCompassGesture({}), false);
  assert.equal(Compass.needsCompassGesture(null), false);

  const granted = Compass.compassControl({
    mobile: true,
    needsGesture: true,
    cardVisible: true,
    permission: 'granted',
    userPaused: false
  });
  assert.equal(granted.listen, true);
  assert.equal(granted.button, 'pause');
  assert.equal(granted.prompt, false);

  const desktop = Compass.compassControl({
    mobile: false,
    needsGesture: true,
    cardVisible: true,
    permission: 'unknown',
    userPaused: false
  });
  assert.equal(desktop.listen, false);
  assert.equal(desktop.button, 'hidden');
  assert.equal(desktop.note, '');
  assert.equal(desktop.prompt, false);
});

test('pause and resume, and a denied or missing sensor stays quiet', () => {
  const paused = Compass.toggleCompass({ tracking: true, needsGesture: false, permission: 'unknown' });
  assert.deepEqual(paused, { tracking: false, paused: true, permission: 'unknown', request: false });
  const resumed = Compass.toggleCompass({ tracking: false, needsGesture: false, permission: 'unknown' });
  assert.equal(resumed.tracking, true);
  assert.equal(resumed.paused, false);
  assert.equal(resumed.request, false);

  const ask = Compass.toggleCompass({ tracking: false, needsGesture: true, permission: 'unknown' });
  assert.equal(ask.request, true);
  assert.equal(ask.tracking, false);
  const allowed = Compass.applyCompassPermission(ask, 'granted');
  assert.equal(allowed.tracking, true);
  assert.equal(allowed.permission, 'granted');
  const refused = Compass.applyCompassPermission(ask, 'denied');
  assert.equal(refused.tracking, false);
  assert.equal(refused.permission, 'denied');

  const afterPause = Compass.compassControl({
    mobile: true,
    needsGesture: false,
    cardVisible: true,
    permission: 'unknown',
    userPaused: true
  });
  assert.equal(afterPause.listen, false);
  assert.equal(afterPause.button, 'use');
  assert.equal(afterPause.prompt, false);

  const denied = Compass.compassControl({
    mobile: true,
    needsGesture: true,
    cardVisible: true,
    permission: 'denied',
    userPaused: false
  });
  assert.equal(denied.listen, false);
  assert.equal(denied.note, 'denied');
  assert.equal(denied.button, 'use');

  const missing = Compass.compassControl({
    mobile: true,
    needsGesture: false,
    cardVisible: true,
    permission: 'unsupported',
    userPaused: false
  });
  assert.equal(missing.listen, false);
  assert.equal(missing.button, 'hidden');
  assert.equal(missing.note, 'unsupported');
});

test('turning the phone moves the radiant toward the opposite side of the sky', () => {
  assert.equal(Compass.skyShiftPx(90, 90, 400, 30), 0);
  const turnedRight = Compass.skyShiftPx(90, 100, 400, 30);
  assert.ok(turnedRight < 0);
  const turnedLeft = Compass.skyShiftPx(90, 80, 400, 30);
  assert.ok(turnedLeft > 0);
  closeTo(turnedRight, -turnedLeft, 1e-9);
  assert.equal(Compass.skyShiftPx(10, 350, 400, 30) > 0, true);
});
