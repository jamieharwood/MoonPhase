import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'card_tides', 'src_tides',
  'tides_align_intermediate', 'tides_align_quadrature', 'tides_align_syzygy',
  'tides_apogee', 'tides_bar', 'tides_canvas', 'tides_canvas_at', 'tides_canvas_idle', 'tides_chart',
  'tides_days', 'tides_disclaimer', 'tides_disclaimer_tip', 'tides_distance', 'tides_error',
  'tides_explain', 'tides_explain_more', 'tides_force',
  'tides_hem_e', 'tides_hem_n', 'tides_hem_s', 'tides_hem_w', 'tides_index',
  'tides_kicker', 'tides_km', 'tides_legend_neap', 'tides_legend_spring',
  'tides_local', 'tides_local_add', 'tides_local_falling', 'tides_local_high', 'tides_local_low',
  'tides_local_rising', 'tides_mean', 'tides_next_high', 'tides_next_low', 'tides_next_neap',
  'tides_next_spring', 'tides_now', 'tides_pause', 'tides_perigee', 'tides_phase',
  'tides_place_curve', 'tides_place_curve_idle', 'tides_place_for', 'tides_place_high',
  'tides_place_level', 'tides_place_low', 'tides_place_note', 'tides_place_note_tip',
  'tides_place_small', 'tides_place_times',
  'tides_play', 'tides_regime_moderate', 'tides_regime_neap', 'tides_regime_spring',
  'tides_retry', 'tides_scrub', 'tides_sidereal', 'tides_state_falling', 'tides_state_high',
  'tides_state_low', 'tides_state_rising', 'tides_synodic', 'tides_waiting'
];

function loadI18n(lang) {
  const context = {
    console,
    navigator: { language: lang, languages: [lang] },
    localStorage: { getItem() { return lang; }, setItem() {} },
    document: { documentElement: { lang: lang }, querySelectorAll() { return []; } }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('i18n.js', root), 'utf8'), context);
  return context.I18n;
}

function loadTides() {
  const context = { console };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('tides.js', root), 'utf8'), context);
  return context.OrbitlyTides;
}

const Tides = loadTides();

test('regime, phase and distance follow the same bounds as the ephemeris', () => {
  assert.equal(Tides.regimeOf(1), 'spring');
  assert.equal(Tides.regimeOf(0.5), 'moderate');
  assert.equal(Tides.regimeOf(0), 'moderate');
  assert.equal(Tides.regimeOf(-0.5), 'moderate');
  assert.equal(Tides.regimeOf(-1), 'neap');
  assert.equal(Tides.alignmentOf(0.8), 'syzygy');
  assert.equal(Tides.alignmentOf(-0.8), 'quadrature');
  assert.equal(Tides.alignmentOf(0), 'intermediate');
  assert.equal(Tides.phaseKey(0), 'phase_new_moon');
  assert.equal(Tides.phaseKey(22.5), 'phase_waxing_crescent');
  assert.equal(Tides.phaseKey(90), 'phase_first_quarter');
  assert.equal(Tides.phaseKey(180), 'phase_full_moon');
  assert.equal(Tides.phaseKey(270), 'phase_last_quarter');
  assert.equal(Tides.phaseKey(337.5), 'phase_new_moon');
  assert.equal(Tides.distanceClass(369999), 'perigee');
  assert.equal(Tides.distanceClass(384400), 'mean');
  assert.equal(Tides.distanceClass(400001), 'apogee');
  assert.equal(Tides.lerpAngle(350, 10, 0.5), 0);
  assert.equal(Number.isNaN(Tides.lerpAngle(undefined, 10, 0.5)), true);
});

test('the lit limb faces the sun marker at every phase', () => {
  // The diagram draws the sun to the right of the Earth, outside the orbit.
  // Canvas y grows downward. Last quarter puts the moon below the Earth;
  // the lit half must face that sun (up and to the right), not the left.
  const orbit = 100;
  const sunX = 148;
  const sunY = 0;
  const cases = [
    { elong: 0, x: 1, y: 0 },
    { elong: 45, x: 1, y: 1 },
    { elong: 90, x: 1, y: 1 },
    { elong: 135, x: 1, y: 1 },
    { elong: 180, x: 1, y: 0 },
    { elong: 225, x: 1, y: -1 },
    { elong: 270, x: 1, y: -1 },
    { elong: 315, x: 1, y: -1 },
    { elong: 360, x: 1, y: 0 }
  ];
  for (const item of cases) {
    const theta = item.elong * Math.PI / 180;
    const mx = orbit * Math.cos(theta);
    const my = -orbit * Math.sin(theta);
    const dx = sunX - mx;
    const dy = sunY - my;
    const len = Math.hypot(dx, dy);
    const limb = Tides.litLimbTowardSun(item.elong, orbit, sunX, sunY);
    const dot = limb.x * (dx / len) + limb.y * (dy / len);
    assert.ok(dot > 0.999, item.elong + ' faces away from the sun (' + dot + ')');
    assert.ok(limb.x > 0.2, item.elong + ' lights the side away from the sun (' + limb.x + ')');
    if (item.y > 0) assert.ok(limb.y > 0.2, item.elong + ' limb should tilt down toward the sun');
    if (item.y < 0) assert.ok(limb.y < -0.2, item.elong + ' limb should tilt up toward the sun');
    if (item.y === 0) assert.ok(Math.abs(limb.y) < 0.05, item.elong + ' limb should face the sun on the right');
  }

  const src = fs.readFileSync(new URL('tides.js', root), 'utf8');
  assert.match(src, /litLimbTowardSun\(sample\.elongationDeg, moonOrbit, sunX - cx, sunY - cy\)/);
  assert.match(src, /ctx\.rotate\(limbAngle\)/);
});

test('a saved longitude marks the Earth and names the local bulge', () => {
  const j2000 = Date.UTC(2000, 0, 1, 12, 0, 0);
  assert.ok(Math.abs(Tides.gmstDeg(j2000) - 280.46061837) < 1e-6);

  const moonLon = 120;
  const sunLon = 40;
  const elongation = (moonLon - sunLon + 360) % 360;
  const sublunar = Tides.sublunarLongitudeDeg(moonLon, j2000);
  assert.ok(Math.abs(Tides.lunarHourAngleDeg(sublunar, moonLon, j2000)) < 1e-6);
  assert.ok(Math.abs(Tides.lunarHourAngleDeg(sublunar + 90, moonLon, j2000) - 90) < 1e-6);
  assert.equal(Tides.markerAngleDeg(elongation, 0), elongation);
  assert.equal(Tides.markerAngleDeg(elongation, 90), (elongation + 90) % 360);

  const longitude = -0.12;
  const hour = Tides.lunarHourAngleDeg(longitude, moonLon, j2000);
  const fromMeridian = (Tides.greenwichAngleDeg(sunLon, j2000) + longitude + 360) % 360;
  assert.ok(Math.abs(Tides.markerAngleDeg(elongation, hour) - fromMeridian) < 1e-6);

  assert.equal(Tides.localTideState(0), 'high');
  assert.equal(Tides.localTideState(180), 'high');
  assert.equal(Tides.localTideState(22.5), 'high');
  assert.equal(Tides.localTideState(90), 'low');
  assert.equal(Tides.localTideState(270), 'low');
  assert.equal(Tides.localTideState(67.5), 'low');
  assert.equal(Tides.localTideState(45), 'falling');
  assert.equal(Tides.localTideState(135), 'rising');
  assert.equal(Tides.localTideState(-90), 'low');

  const atHigh = Tides.nextTideExtremum(0);
  assert.equal(atHigh.kind, 'low');
  assert.ok(atHigh.hours > 6 && atHigh.hours < 6.4, atHigh.hours);
  const rising = Tides.nextTideExtremum(135);
  assert.equal(rising.kind, 'high');
  assert.ok(rising.hours > 2 && rising.hours < 4, rising.hours);

  const letters = { n: 'N', s: 'S', e: 'E', w: 'W' };
  assert.equal(Tides.formatPlace(51.4769, 0, '', letters), '51.48°N, 0.00°');
  assert.equal(Tides.formatPlace(-33.8688, 151.2093, '  ', letters), '33.87°S, 151.21°E');
  assert.equal(Tides.formatPlace(48.86, 2.35, '  Paris  ', letters), 'Paris');
  assert.equal(Tides.formatPlace(51.5, -0.12, 'x'.repeat(90), letters).length, 80);
});

test('the card, sources and cache are wired', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  const src = fs.readFileSync(new URL('tides.js', root), 'utf8');
  assert.match(html, /id="card-tides"/);
  assert.match(html, /id="tides-play"/);
  assert.match(html, /id="tides-scrub"/);
  assert.match(html, /id="tides-now"/);
  assert.match(html, /id="tides-local"/);
  assert.match(html, /id="tides-location"/);
  assert.match(html, /id="tides-place"/);
  assert.match(html, /id="tides-place-curve"/);
  assert.match(html, /id="tides-place-times"/);
  assert.match(html, /id="tides-when"/);
  assert.match(html, /data-i18n="tides_explain"/);
  assert.match(html, /data-i18n="tides_explain_more"/);
  assert.match(html, /data-i18n="tides_legend_spring"/);
  assert.match(html, /data-i18n="tides_legend_neap"/);
  assert.match(html, /data-i18n="tides_disclaimer"/);
  assert.equal(html.includes('tides_note'), false);
  assert.match(html, /tides\.js\?v=6/);
  assert.match(html, /tides\.css\?v=6/);
  const css = fs.readFileSync(new URL('tides.css', root), 'utf8');
  assert.match(css, /grid-template-rows:\s*repeat\(5,/);
  assert.match(css, /#tides-distance[\s\S]*flex-direction:\s*column/);
  assert.match(src, /tides-distance-km/);
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  const location = fs.readFileSync(new URL('location.js', root), 'utf8');
  assert.match(location, /parsed\.name/);
  assert.equal(worker.includes("'/tides.js'"), true);
  assert.equal(worker.includes("'/tides.css'"), true);
  assert.equal(/real-?time|moonphase/i.test(src), false);
  assert.match(src, /\/api\/tides/);
});

test('the scrubber stays with the diagram and the stats stack below', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const card = html.slice(html.indexOf('id="card-tides"'), html.indexOf('id="card-tonight"'));
  const visor = card.indexOf('class="tides-visor"');
  const stage = card.indexOf('class="tides-stage"');
  const scrub = card.indexOf('id="tides-scrub"');
  const panel = card.indexOf('class="tides-panel"');
  const stats = card.indexOf('class="tides-stats"');
  const chart = card.indexOf('id="tides-chart"');
  assert.ok(visor !== -1 && stage > visor && scrub > stage && scrub < panel,
    'play, scrub and now sit under the diagram');
  assert.ok(panel < stats && stats < chart, 'stat tiles and the tide chart follow the visor');
  const css = fs.readFileSync(new URL('tides.css', root), 'utf8');
  assert.match(css, /\.tides-visor\s*\{[^}]*display:\s*flex/);
  assert.match(css, /\.tides-controls\s*\{[^}]*flex-wrap:\s*nowrap/);
  assert.match(css, /\.tides-stats\s*\{[^}]*display:\s*grid/);
  assert.match(css, /@container tides \(max-width: 519px\)[\s\S]*height:\s*min\(46dvh, 92cqw\)/);
  assert.match(css, /@container tides \(min-width: 520px\)[\s\S]*grid-template-columns:/);
});

test('tides copy is translated and does not claim a live feed', () => {
  const bundles = Object.fromEntries(LANGS.map((lang) => [lang, loadI18n(lang)]));
  for (const key of KEYS) {
    for (const lang of LANGS) {
      const value = bundles[lang].t(key, 'Spring', 'Syzygy', 'Full Moon', 384400);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|moonphase/i.test(value), false, lang + ' ' + key + ' ' + value);
    }
  }
  assert.equal(bundles.en.t('card_tides').includes('Earth'), true);
  assert.equal(bundles.en.t('tides_explain').includes('oceans'), true);
  assert.equal(bundles.en.t('tides_legend_spring'), 'Spring peak');
  assert.equal(bundles.en.t('tides_legend_neap'), 'Neap trough');
  assert.equal(bundles.en.t('tides_local_high'), 'Near high bulge');
  assert.match(bundles.en.t('tides_disclaimer'), /harbour/i);
  assert.equal(bundles.en.t('tides_local', 'Paris', 'Rising', 'high in about 2.4 h'),
    'At Paris: Rising · high in about 2.4 h');
  assert.equal(bundles.en.t('tides_place_for', 'Whitstable'), 'Tides for Whitstable');
  assert.equal(bundles.en.t('tides_state_high'), 'High tide');
  assert.equal(bundles.en.t('tides_state_rising'), 'Rising');
  assert.equal(bundles.en.t('tides_place_level', 62), '62% from low to high');
  assert.match(bundles.en.t('tides_place_note'), /harbour/i);
  assert.match(bundles.en.t('tides_place_note'), /quilibrium/);
  assert.equal(bundles.en.t('tides_play'), 'Play');
  assert.equal(bundles.en.t('tides_now'), 'Now');
  assert.equal(bundles.en.t('tides_days', 27.321661), '27.3 d');
  assert.equal(bundles.de.t('tides_regime_spring'), 'Springflut');
  assert.equal(bundles.fr.t('tides_regime_neap'), 'Morte-eau');
  assert.equal(bundles.de.t('tides_state_high'), 'Hochwasser');
  assert.equal(bundles.es.t('tides_state_low'), 'Bajamar');
  assert.equal(bundles.pt.t('tides_place_for', 'Whitstable'), 'Marés em Whitstable');
});

test('the slider date and a saved place follow the offset', () => {
  const london = 'Europe/London';
  const whitstable = { lat: 51.3607, lon: 1.0261 };
  const evening = Date.UTC(2026, 11, 14, 18, 30, 0);
  const later = Date.UTC(2026, 11, 16, 18, 30, 0);
  const sixHours = evening + 6 * 3600000;

  const atEvening = Tides.formatSliderWhen(evening, 'en-GB', london);
  const atLater = Tides.formatSliderWhen(later, 'en-GB', london);
  const atSix = Tides.formatSliderWhen(sixHours, 'en-GB', london);
  assert.match(atEvening.text, /14/);
  assert.match(atEvening.text, /Dec/);
  assert.match(atEvening.text, /2026/);
  assert.match(atEvening.text, /18:30/);
  assert.match(atEvening.text, / · /);
  assert.match(atLater.text, /16/);
  assert.match(atSix.time, /00:30/);
  assert.notEqual(atEvening.text, atLater.text);
  assert.notEqual(atEvening.text, atSix.text);

  const newYork = Tides.formatSliderWhen(Date.UTC(2026, 11, 14, 3, 0, 0), 'en-GB', 'America/New_York');
  assert.match(newYork.text, /13/);
  assert.match(newYork.time, /22:00/);
  assert.notEqual(newYork.time, Tides.formatSliderWhen(Date.UTC(2026, 11, 14, 3, 0, 0), 'en-GB', london).time);

  const gmst = Tides.gmstDeg(evening);
  const moonLon = (whitstable.lon + gmst + 360) % 360;
  const here = Tides.sliderReadout(evening, whitstable.lon, moonLon, 'en-GB', london);
  assert.equal(here.state, 'high');
  assert.ok(Math.abs(here.height - 1) < 1e-9, here.height);
  assert.ok(Math.abs(Tides.relativeHeight(90)) < 1e-9);
  assert.ok(Math.abs(Tides.relativeHeight(45) - 0.5) < 1e-9);
  assert.equal(Tides.localTideState(45), 'falling');
  assert.ok(Tides.semidiurnalFactor(whitstable.lat) > 0.3);
  assert.ok(Tides.semidiurnalFactor(whitstable.lat) < 0.5);
  assert.ok(Tides.semidiurnalFactor(80) < 0.12);

  const highs = here.events.filter((event) => event.kind === 'high');
  const lows = here.events.filter((event) => event.kind === 'low');
  assert.ok(highs.length >= 1 && highs.length <= 2, highs.length);
  assert.ok(lows.length >= 1 && lows.length <= 2, lows.length);
  assert.ok(here.events.some((event) => event.kind === 'high' && Math.abs(event.epochMillis - evening) < 60000));
  for (const event of here.events) {
    assert.ok(event.epochMillis >= Date.UTC(2026, 11, 14) && event.epochMillis < Date.UTC(2026, 11, 15));
    assert.match(Tides.formatSliderWhen(event.epochMillis, 'en-GB', london).date, /14/);
  }
  const upcomingLow = here.list.find((event) => event.upcoming && event.kind === 'low');
  assert.ok(upcomingLow, 'the next low falls after this civil day');
  assert.ok(upcomingLow.epochMillis >= Date.UTC(2026, 11, 15));

  const moved = Tides.sliderReadout(later, whitstable.lon, moonLon, 'en-GB', london);
  assert.notEqual(moved.when.text, here.when.text);
  assert.notEqual(moved.events[0].epochMillis, here.events[0].epochMillis);
  for (const event of moved.events) {
    assert.match(Tides.formatSliderWhen(event.epochMillis, 'en-GB', london).date, /16/);
  }
  const mid = Tides.sliderReadout(sixHours, whitstable.lon, moonLon, 'en-GB', london);
  assert.ok(Math.abs(mid.height - here.height) > 0.4, mid.height);
  assert.notEqual(mid.state, 'high');

  const nyGmst = Tides.gmstDeg(Date.UTC(2026, 11, 14, 3, 0, 0));
  const nyLon = -74.006;
  const nyMoon = (nyLon + nyGmst + 360) % 360;
  const nyTides = Tides.sliderReadout(Date.UTC(2026, 11, 14, 3, 0, 0), nyLon, nyMoon, 'en-GB', 'America/New_York');
  assert.equal(nyTides.state, 'high');
  for (const event of nyTides.events) {
    assert.match(Tides.formatSliderWhen(event.epochMillis, 'en-GB', 'America/New_York').date, /13/);
  }
});
