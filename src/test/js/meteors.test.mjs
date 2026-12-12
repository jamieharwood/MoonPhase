import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Astronomy = require('../../main/resources/static/vendor/astronomy.browser.min.js');
const Meteors = require('../../main/resources/static/meteors.js');

const WHITSTABLE = { lat: 51.36, lon: 1.03 };
const SYDNEY = { lat: -33.87, lon: 151.21 };
const GEMINIDS = { ra: 112 / 15, dec: 33, date: '2026-12-14' };
const QUADRANTIDS = { ra: 230 / 15, dec: 49, date: '2026-01-03' };

const TEXT_KEYS = [
  'meteor_alt', 'meteor_alt_below', 'meteor_below', 'meteor_cloud', 'meteor_cloud_go',
  'meteor_cloud_maybe', 'meteor_cloud_nogo', 'meteor_deg', 'meteor_moon_bright',
  'meteor_moon_dark', 'meteor_moon_some', 'meteor_night_same', 'meteor_night_span',
  'meteor_no_night', 'meteor_noloc', 'meteor_peak_in', 'meteor_peak_tomorrow',
  'meteor_peak_tonight', 'meteor_radiant', 'meteor_radiant_view',
  'meteor_view_after_midnight', 'meteor_view_all_night', 'meteor_view_evening',
  'meteor_view_pre_dawn', 'meteor_view_pre_dawn_south', 'meteor_wx_attr', 'meteor_zhr_note',
  'const_aquarius', 'const_bootes', 'const_draco', 'const_gemini', 'const_leo',
  'const_lyra', 'const_orion', 'const_perseus', 'const_taurus', 'const_ursa_minor'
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
  vm.runInContext(fs.readFileSync(new URL('../../main/resources/static/i18n.js', import.meta.url), 'utf8'), context);
  return context.I18n;
}

const I18n = loadI18n();
globalThis.I18n = I18n;

function track(site, shower) {
  return Meteors.radiantNight(Astronomy, site.lat, site.lon, shower.ra, shower.dec, shower.date);
}

test('moonlight bands use the dark, some and bright thresholds', () => {
  assert.equal(Meteors.moonlightBand(0), 'dark');
  assert.equal(Meteors.moonlightBand(25), 'dark');
  assert.equal(Meteors.moonlightBand(26), 'some');
  assert.equal(Meteors.moonlightBand(60), 'some');
  assert.equal(Meteors.moonlightBand(61), 'bright');
  assert.equal(Meteors.moonlightBand(100), 'bright');
});

test('cloud verdicts use go, maybe and no-go thresholds', () => {
  assert.equal(Meteors.cloudVerdict(0), 'go');
  assert.equal(Meteors.cloudVerdict(30), 'go');
  assert.equal(Meteors.cloudVerdict(31), 'maybe');
  assert.equal(Meteors.cloudVerdict(65), 'maybe');
  assert.equal(Meteors.cloudVerdict(65.1), 'nogo');
  assert.equal(Meteors.cloudVerdict(100), 'nogo');
  assert.equal(Meteors.cloudVerdict(Number.NaN), null);
});

test('peak night is the night ending on the peak date', () => {
  const geminids = Meteors.peakNightParts('2026-12-14');
  assert.equal(geminids.sameMonth, true);
  assert.equal(geminids.startDay, 13);
  assert.equal(geminids.endDay, 14);
  assert.equal(geminids.startIso, '2026-12-13');
  assert.equal(geminids.endIso, '2026-12-14');

  const quadrantids = Meteors.peakNightParts('2026-01-03');
  assert.equal(quadrantids.sameMonth, true);
  assert.equal(quadrantids.startDay, 2);
  assert.equal(quadrantids.endDay, 3);

  const newYear = Meteors.peakNightParts('2027-01-01');
  assert.equal(newYear.sameMonth, false);
  assert.equal(newYear.startIso, '2026-12-31');
  assert.equal(newYear.endIso, '2027-01-01');

  I18n.setLang('en');
  assert.equal(I18n.t('meteor_night_same', 13, 14, 'Dec'), 'the night of 13 to 14 Dec');
  assert.equal(I18n.t('meteor_night_same', 2, 3, 'Jan'), 'the night of 2 to 3 Jan');
  assert.equal(I18n.t('meteor_night_span', '31 Dec', '1 Jan'), 'the night of 31 Dec to 1 Jan');
  assert.equal(
    I18n.t('meteor_night_same', geminids.startDay, geminids.endDay, 'Dec'),
    'the night of 13 to 14 Dec');
});

test('countdown chip names the shower, tonight and tomorrow', () => {
  I18n.setLang('en');
  const shower = { key: 'geminids', name: 'Geminids' };
  assert.equal(Meteors.countdownText({ ...shower, daysFromToday: 2 }), 'Geminids peak in 2 days');
  assert.equal(Meteors.countdownText({ ...shower, daysFromToday: 0 }), 'Peaks tonight');
  assert.equal(Meteors.countdownText({ ...shower, daysFromToday: 1 }), 'Peak tomorrow');
});

test('radiant altitude for Whitstable and Sydney, including a below-horizon night', () => {
  const gemWhit = track(WHITSTABLE, GEMINIDS);
  assert.equal(gemWhit.belowHorizon, false);
  assert.equal(gemWhit.noNight, false);
  assert.ok(gemWhit.maxAlt > 60 && gemWhit.maxAlt < 85, gemWhit.maxAlt);
  assert.equal(gemWhit.sunrise, undefined);
  assert.equal(gemWhit.sunset, undefined);

  const gemSyd = track(SYDNEY, GEMINIDS);
  assert.equal(gemSyd.belowHorizon, false);
  assert.ok(gemSyd.maxAlt > 15 && gemSyd.maxAlt < 35, gemSyd.maxAlt);
  assert.ok(gemSyd.early < 0 || gemSyd.late < 0);

  const quaWhit = track(WHITSTABLE, QUADRANTIDS);
  assert.equal(quaWhit.belowHorizon, false);
  assert.ok(quaWhit.maxAlt > 65, quaWhit.maxAlt);

  const quaSyd = track(SYDNEY, QUADRANTIDS);
  assert.equal(quaSyd.belowHorizon, true);
  assert.ok(quaSyd.maxAlt < 0 && quaSyd.maxAlt > -30, quaSyd.maxAlt);

  I18n.setLang('en');
  assert.equal(Meteors.altitudeText(quaSyd), 'The radiant stays below the horizon all night from here.');
  assert.equal(Meteors.altitudeText(quaSyd).includes('-'), false);
  const shown = Meteors.altitudeText(gemWhit);
  assert.match(shown, /Through the night:/);
  assert.equal(shown.includes('sunrise'), false);
  assert.equal(shown.includes('sunset'), false);
});

test('night cloud average ignores hours outside the dark window', () => {
  const times = ['2026-12-13T16:00', '2026-12-13T18:00', '2026-12-14T06:00', '2026-12-14T08:00'];
  const covers = [90, 10, 20, 80];
  const start = Date.parse('2026-12-13T17:00:00Z');
  const end = Date.parse('2026-12-14T07:00:00Z');
  const average = Meteors.nightCloudAverage(times, covers, start, end);
  assert.equal(average, 15);
  assert.equal(Meteors.cloudVerdict(average), 'go');
  assert.equal(Meteors.nightCloudAverage(times, covers, end, start), null);
});

test('Open-Meteo cache key rounds coordinates and expires after an hour', () => {
  assert.equal(Meteors.tenth(51.36), '51.4');
  assert.equal(Meteors.tenth(1.03), '1.0');
  assert.equal(Meteors.tenth(-33.868), '-33.9');
  assert.equal(Meteors.meteoKey(51.36, 1.03, '2026-12-14'), 'orbitly.meteo.51.4.1.0.2026-12-14');

  const store = {};
  const storage = {
    getItem(key) { return Object.prototype.hasOwnProperty.call(store, key) ? store[key] : null; },
    setItem(key, value) { store[key] = value; }
  };
  const key = Meteors.meteoKey(51.36, 1.03, '2026-12-14');
  const now = Date.parse('2026-12-12T12:00:00Z');
  Meteors.writeCloudCache(storage, key, { hourly: { cloud_cover: [10] } }, now);
  assert.deepEqual(Meteors.readCloudCache(storage, key, now + 59 * 60 * 1000).hourly.cloud_cover, [10]);
  assert.equal(Meteors.readCloudCache(storage, key, now + 60 * 60 * 1000), null);
});

test('clouds are requested only for a saved peak within three days', () => {
  assert.equal(Meteors.cloudEligible({ daysFromToday: 0 }), true);
  assert.equal(Meteors.cloudEligible({ daysFromToday: 3 }), true);
  assert.equal(Meteors.cloudEligible({ daysFromToday: 4 }), false);
  assert.equal(Meteors.cloudEligible(null), false);
  const next = Meteors.nextShower([
    { kind: 'solar_eclipse', daysFromToday: 0 },
    { kind: 'meteor_shower', key: 'ursids', daysFromToday: 10 },
    { kind: 'meteor_shower', key: 'geminids', daysFromToday: 2 }
  ]);
  assert.equal(next.key, 'geminids');
});

test('every language has the meteor strings and the script shows no English of its own', () => {
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    I18n.setLang(lang);
    for (const key of TEXT_KEYS) {
      const value = I18n.t(key, 1, 2, 3);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(value.includes('sunrise'), false, value);
      assert.equal(value.includes('sunset'), false, value);
      assert.equal(value.toLowerCase().includes('real-time'), false, value);
      assert.equal(value.toLowerCase().includes('moonphase'), false, value);
    }
  }
  I18n.setLang('en');
  assert.equal(I18n.t('meteor_wx_attr'), 'Weather data by Open-Meteo.com');
  assert.equal(I18n.t('meteor_zhr_note'), 'ZHR is an ideal maximum under dark, clear skies.');
  assert.equal(I18n.t('meteor_cloud_go'), 'Go');
  assert.equal(I18n.t('meteor_cloud_maybe'), 'Maybe');
  assert.equal(I18n.t('meteor_cloud_nogo'), 'No-go');
  assert.equal(I18n.t('meteor_moon_dark'), 'Dark skies');
  assert.equal(I18n.t('meteor_moon_some'), 'Some moonlight');
  assert.equal(I18n.t('meteor_moon_bright'), 'Bright Moon');

  const src = fs.readFileSync(new URL('../../main/resources/static/meteors.js', import.meta.url), 'utf8');
  for (const banned of ['Weather data', 'Peaks tonight', 'Dark skies', 'sunrise', 'sunset', 'real-time', 'Moonphase', 'getCurrentPosition', 'requestBrowser']) {
    assert.equal(src.includes(banned), false, banned);
  }
  assert.match(src, /\/api\/sky-events\?count=16/);
  assert.match(src, /api\.open-meteo\.com/);
});
