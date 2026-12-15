import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);

function loadI18n(lang) {
  const context = {
    console,
    navigator: { language: lang, languages: [lang] },
    localStorage: { getItem() { return lang; }, setItem() {} },
    document: {
      documentElement: { lang: lang },
      querySelectorAll() { return [] }
    }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('i18n.js', root), 'utf8'), context);
  return context.I18n;
}

function loadTour() {
  const context = { console };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('tour.js', root), 'utf8'), context);
  return context.OrbitlyTour;
}

const Tour = loadTour();
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'tour_asteroid_wait',
  'tour_aurora_kp',
  'tour_aurora_wait',
  'tour_button',
  'tour_button_aria',
  'tour_button_title',
  'tour_comet_wait',
  'tour_dwell',
  'tour_dwell_seconds',
  'tour_empty',
  'tour_event_wait',
  'tour_exit',
  'tour_launch_wait',
  'tour_loop',
  'tour_moon_illum',
  'tour_moon_wait',
  'tour_near_iss',
  'tour_near_wait',
  'tour_next',
  'tour_passes_next',
  'tour_passes_wait',
  'tour_pause',
  'tour_play',
  'tour_prev',
  'tour_progress',
  'tour_sky_wait',
  'tour_sky_zhr',
  'tour_solar_earth',
  'tour_solar_wait',
  'tour_stop_asteroids',
  'tour_stop_aurora',
  'tour_stop_comets',
  'tour_stop_events',
  'tour_stop_launches',
  'tour_stop_moon',
  'tour_stop_near',
  'tour_stop_passes',
  'tour_stop_radiant',
  'tour_stop_sky',
  'tour_stop_solar',
  'tour_stop_tides',
  'tour_tide_mid',
  'tour_tide_neap',
  'tour_tide_spring',
  'tour_tides_wait',
  'tour_title'
];

function plain(value) {
  return JSON.parse(JSON.stringify(value));
}

function card(id, opts) {
  opts = opts || {};
  return {
    id: id,
    hidden: !!opts.hidden,
    classList: {
      contains(name) { return !!opts.layoutHidden && name === 'is-layout-hidden'; }
    }
  };
}

function clock(start) {
  let time = start || 0;
  return {
    now() { return time; },
    advance(ms) { time += ms; }
  };
}

test('tour order skips cards hidden in the layout or with nothing to show', () => {
  assert.deepEqual(plain(Tour.order()), [
    'card-moon',
    'card-radiant',
    'card-tides',
    'card-solar',
    'swx',
    'card-passes',
    'card-near',
    'card-asteroids',
    'card-comets',
    'card-launches',
    'card-events'
  ]);

  const nodes = [
    card('card-moon'),
    card('card-tides', { layoutHidden: true }),
    card('card-tonight'),
    card('card-radiant'),
    card('card-solar'),
    card('card-earth'),
    card('swx', { hidden: true }),
    card('card-passes', { hidden: true }),
    card('card-near'),
    card('card-history'),
    card('card-asteroids', { layoutHidden: true }),
    card('card-comets'),
    card('card-launches'),
    card('card-events')
  ];
  assert.deepEqual(plain(Tour.stopsFromCards(nodes)), [
    'card-moon',
    'card-radiant',
    'card-solar',
    'card-near',
    'card-comets',
    'card-launches',
    'card-events'
  ]);
  assert.deepEqual(plain(Tour.stopsFromCards([card('card-radiant', { hidden: true })])), []);
  assert.deepEqual(plain(Tour.visibleStops(null, ['card-moon', 'missing'])), plain(Tour.order()).slice(1));
});

test('highlight text uses the card reading and falls back when it is missing', () => {
  const en = loadI18n('en');
  function tr(key) { return en.t.apply(en, arguments); }

  const moon = Tour.highlight('card-moon', {
    moonIllumination: '87%',
    phaseName: 'Waxing Gibbous',
    phaseKey: 'waxing gibbous'
  }, tr);
  assert.equal(moon.title, 'Moon & tides');
  assert.equal(moon.subtitle, '87% illuminated · Waxing Gibbous · Between spring and neap');

  assert.equal(Tour.tideFromPhase('New Moon'), 'spring');
  assert.equal(Tour.tideFromPhase('full moon'), 'spring');
  assert.equal(Tour.tideFromPhase('First Quarter'), 'neap');
  assert.equal(Tour.tideFromPhase('Last Quarter'), 'neap');
  assert.equal(Tour.tideFromPhase('Waning Crescent'), 'mid');
  assert.equal(Tour.tideFromPhase('—'), '');

  const spring = Tour.highlight('card-moon', {
    moonIllumination: '99%',
    phaseName: 'Vollmond',
    phaseKey: 'full moon'
  }, tr);
  assert.equal(spring.subtitle, '99% illuminated · Vollmond · Spring tide');
  assert.equal(Tour.highlight('card-moon', { moonIllumination: '—', phaseName: '' }, tr).subtitle,
    'Moon phase is still being calculated');

  const shower = Tour.highlight('card-sky', {
    meteorName: 'Geminids',
    meteorZhr: '150',
    meteorRadiant: 'Radiant in Gemini',
    meteorWhen: 'Peaks tonight'
  }, tr);
  assert.equal(shower.title, 'Meteor showers');
  assert.equal(shower.subtitle, 'Geminids · ZHR 150 · Radiant in Gemini');
  assert.equal(Tour.highlight('card-sky', {}, tr).subtitle, 'No shower to show yet');

  const tides = Tour.highlight('card-tides', {
    tideRegime: 'Spring · Syzygy',
    tideIndex: '1.4×'
  }, tr);
  assert.equal(tides.title, 'Earth–Moon tides');
  assert.equal(tides.subtitle, 'Spring · Syzygy · 1.4×');
  assert.equal(Tour.highlight('card-tides', { tideRegime: '—' }, tr).subtitle, 'Tides are still being calculated');

  const radiant = Tour.highlight('card-radiant', {
    radiantName: 'Geminids',
    radiantFacts: 'ZHR 150 · 35 km/s',
    radiantConstellation: 'Radiant in Gemini'
  }, tr);
  assert.equal(radiant.title, 'Radiant sky');
  assert.equal(radiant.subtitle, 'Geminids · ZHR 150 · 35 km/s · Radiant in Gemini');
  assert.equal(Tour.highlight('card-radiant', {}, tr).subtitle, 'No shower to show yet');

  assert.equal(
    Tour.highlight('card-solar', { solarEarth: '1.016 AU', solarLight: '8m 28s' }, tr).subtitle,
    'Earth 1.016 AU from the Sun · 8m 28s'
  );
  assert.equal(
    Tour.highlight('card-solar', { orreryDate: '12 Dec 2026', solarEarth: '1.016 AU' }, tr).subtitle,
    '12 Dec 2026 · Earth 1.016 AU from the Sun'
  );
  assert.equal(Tour.highlight('card-solar', {}, tr).title, 'Solar system in motion');
  assert.equal(Tour.highlight('card-solar', { solarEarth: '—' }, tr).subtitle,
    'Distances are still being calculated');

  assert.equal(
    Tour.highlight('swx', { auroraKp: '5.0 (Storm ⚡)', auroraScale: 'G1' }, tr).subtitle,
    'Kp 5.0 (Storm ⚡) · G1'
  );
  assert.equal(Tour.highlight('swx', {}, tr).subtitle, 'Space weather is unavailable');

  assert.equal(
    Tour.highlight('card-passes', { passesName: 'ISS', passesWhen: '22:14' }, tr).subtitle,
    'Next pass · ISS · 22:14'
  );
  assert.equal(Tour.highlight('card-passes', {}, tr).subtitle,
    'Tracks are calculated from the latest elements');

  assert.equal(Tour.highlight('card-near', { issAltitude: '420 km' }, tr).subtitle, 'ISS 420 km');
  assert.equal(Tour.highlight('card-near', { issAltitude: '—' }, tr).subtitle,
    'Altitudes are still being calculated');

  assert.equal(
    Tour.highlight('card-asteroids', { asteroidName: '2024 AA', asteroidWhen: '14 Dec', asteroidMeta: '0.4 LD' }, tr).subtitle,
    '2024 AA · 14 Dec · 0.4 LD'
  );
  assert.equal(Tour.highlight('card-asteroids', {}, tr).subtitle, 'No close approach to show');
  assert.equal(
    Tour.highlight('card-comets', { cometName: 'C/2023 A3', cometMag: 'estimated brightness 4.2' }, tr).subtitle,
    'C/2023 A3 · estimated brightness 4.2'
  );
  assert.equal(Tour.highlight('card-comets', {}, tr).subtitle, 'No bright comet to show');
  assert.equal(
    Tour.highlight('card-launches', { launchName: 'Starlink', launchWhen: 'in 2 days' }, tr).subtitle,
    'Starlink · in 2 days'
  );
  assert.equal(Tour.highlight('card-launches', {}, tr).subtitle, 'No launch to show');
  assert.equal(
    Tour.highlight('card-events', { eventName: 'Summer solstice', eventWhen: 'in 12 days' }, tr).subtitle,
    'Summer solstice · in 12 days'
  );
  assert.equal(Tour.highlight('card-events', {}, tr).subtitle, 'The next event is still being calculated');

  assert.equal(Tour.wantsMotion('card-moon'), true);
  assert.equal(Tour.wantsMotion('card-tides'), true);
  assert.equal(Tour.wantsMotion('card-radiant'), true);
  assert.equal(Tour.wantsMotion('card-solar'), true);
  assert.equal(Tour.wantsMotion('swx'), false);

  const reading = Tour.collectReading({
    getElementById(id) {
      const nodes = {
        'moon-illumination': { textContent: '62%' },
        'moon-phase-name': {
          textContent: 'Full Moon',
          getAttribute(name) { return name === 'data-phase' ? 'full moon' : ''; }
        },
        'meteor-panel': {
          hidden: true,
          textContent: '',
          getAttribute() { return '150'; }
        },
        'meteor-name': { textContent: 'Perseids' }
      };
      return nodes[id] || null;
    },
    querySelector() { return null; }
  });
  assert.equal(reading.phaseKey, 'full moon');
  assert.equal(reading.meteorName, '');
  assert.equal(reading.meteorZhr, '');
  assert.equal(Tour.highlight('card-moon', reading, tr).subtitle, '62% illuminated · Full Moon · Spring tide');
});

test('play, pause, next, previous and exit move the tour state', () => {
  const time = clock(1000);
  const tour = Tour.create({ now: time.now, dwell: 12000, loop: true });
  assert.equal(tour.start([], { id: 'card-earth', scrollY: 80 }).active, false);

  const started = tour.start(['card-moon', 'card-sky', 'card-solar'], { id: 'card-earth', scrollY: 240 });
  assert.equal(started.active, true);
  assert.equal(started.playing, true);
  assert.equal(started.loop, true);
  assert.equal(started.stopId, 'card-moon');
  assert.equal(started.index, 0);
  assert.equal(started.priorId, 'card-earth');
  assert.equal(started.priorScroll, 240);
  assert.equal(started.progress, 0);

  time.advance(11999);
  assert.equal(tour.tick().changed, false);
  time.advance(1);
  const step = tour.tick();
  assert.equal(step.changed, true);
  assert.equal(step.reason, 'advance');
  assert.equal(step.state.stopId, 'card-sky');
  assert.equal(step.state.progress, 0);

  time.advance(4000);
  const paused = tour.pause();
  assert.equal(paused.playing, false);
  const frozen = paused.progress;
  assert.ok(frozen > 0.3 && frozen < 0.36);
  time.advance(60000);
  assert.equal(tour.tick().changed, false);
  assert.equal(tour.snapshot().progress, frozen);

  tour.play();
  time.advance(8000);
  const resumed = tour.tick();
  assert.equal(resumed.changed, true);
  assert.equal(resumed.state.stopId, 'card-solar');

  assert.equal(tour.next().stopId, 'card-moon');
  assert.equal(tour.prev().stopId, 'card-solar');
  tour.setLoop(false);
  assert.equal(tour.next().stopId, 'card-solar');
  assert.equal(tour.snapshot().progress, 0);
  tour.prev();
  tour.prev();
  assert.equal(tour.snapshot().stopId, 'card-moon');
  const held = tour.prev();
  assert.equal(held.stopId, 'card-moon');
  assert.equal(held.playing, true);
  assert.equal(tour.next().stopId, 'card-sky');
  assert.equal(tour.next().stopId, 'card-solar');

  time.advance(12000);
  const ended = tour.tick();
  assert.equal(ended.reason, 'end');
  assert.equal(ended.state.playing, false);
  assert.equal(ended.state.stopId, 'card-solar');
  assert.equal(ended.state.progress, 1);
  time.advance(50000);
  assert.equal(tour.tick().changed, false);
  const again = tour.play();
  assert.equal(again.playing, true);
  assert.equal(again.progress, 0);

  const reconciled = tour.reconcile(['card-moon', 'card-sky']);
  assert.equal(reconciled.stopId, 'card-sky');
  assert.equal(tour.reconcile([]).active, false);

  const restart = tour.start(['card-near'], { id: '', scrollY: 12 });
  assert.equal(restart.active, true);
  const left = tour.exit();
  assert.equal(left.active, false);
  assert.equal(left.playing, false);
  assert.equal(left.priorId, '');
  assert.equal(left.priorScroll, 12);
  assert.equal(left.progress, 0);

  const cycled = Tour.create({ now: time.now });
  assert.equal(cycled.snapshot().dwell, 12000);
  assert.equal(cycled.cycleDwell().dwell, 15000);
  assert.equal(cycled.cycleDwell().dwell, 20000);
  assert.equal(cycled.cycleDwell().dwell, 10000);
  assert.equal(cycled.cycleDwell().dwell, 12000);
  assert.equal(cycled.setDwell(999).dwell, 12000);
  assert.equal(cycled.setDwell(20000).dwell, 20000);
  assert.equal(Tour.normalizeDwell(15000), 15000);
  assert.equal(Tour.normalizeDwell('nope'), 12000);
});

test('keyboard shortcuts start, step and leave the tour unless typing', () => {
  const typing = { tagName: 'INPUT' };
  const button = { tagName: 'BUTTON' };
  const page = { tagName: 'BODY' };

  assert.equal(Tour.keyAction({ key: 't', target: page }, false), 'toggle');
  assert.equal(Tour.keyAction({ key: 'T', target: page }, false), 'toggle');
  assert.equal(Tour.keyAction({ key: 't', target: typing }, false), '');
  assert.equal(Tour.keyAction({ key: 't', target: { tagName: 'TEXTAREA' } }, false), '');
  assert.equal(Tour.keyAction({ key: 't', target: { isContentEditable: true, tagName: 'DIV' } }, false), '');
  assert.equal(Tour.keyAction({ key: 't', target: page, ctrlKey: true }, false), '');
  assert.equal(Tour.keyAction({ key: 't', target: page, metaKey: true }, false), '');
  assert.equal(Tour.keyAction({ key: 't', target: page, repeat: true }, false), '');
  assert.equal(Tour.keyAction({ key: 'ArrowRight', target: page }, false), '');
  assert.equal(Tour.keyAction({ key: 'Escape', target: page }, false), '');

  assert.equal(Tour.keyAction({ key: 'ArrowRight', target: page }, true), 'next');
  assert.equal(Tour.keyAction({ key: 'ArrowLeft', target: page }, true), 'prev');
  assert.equal(Tour.keyAction({ key: 'ArrowRight', target: typing }, true), '');
  assert.equal(Tour.keyAction({ key: 'ArrowLeft', target: { tagName: 'SELECT' } }, true), '');
  assert.equal(Tour.keyAction({ key: ' ', target: page }, true), 'togglePlay');
  assert.equal(Tour.keyAction({ key: ' ', target: button }, true), '');
  assert.equal(Tour.keyAction({ key: 't', target: page }, true), 'toggle');
  assert.equal(Tour.keyAction({ key: 't', target: typing }, true), '');
  assert.equal(Tour.keyAction({ key: 'Escape', target: page }, true), 'exit');
  assert.equal(Tour.keyAction({ key: 'Escape', target: typing }, true), 'exit');
  assert.equal(Tour.keyAction({ key: 'Escape', target: page, altKey: true }, true), '');
});

test('page wires the tour control, translations and precache', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  const src = fs.readFileSync(new URL('tour.js', root), 'utf8');
  const css = fs.readFileSync(new URL('tour.css', root), 'utf8');
  const cards = fs.readFileSync(new URL('cards.js', root), 'utf8');
  assert.match(html, /id="tour-btn"/);
  assert.match(html, /tour\.js\?v=/);
  assert.match(html, /tour\.css\?v=/);
  assert.match(html, /data-i18n="tour_button"/);
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.equal(worker.includes("'/tour.js'"), true);
  assert.equal(worker.includes("'/tour.css'"), true);
  assert.match(cards, /tour-active/);
  assert.match(src, /addEventListener\('keydown'/);
  assert.match(css, /prefers-reduced-motion/);
  assert.equal(/real-?time|moonphase/i.test(src + css), false);

  const bundles = Object.fromEntries(LANGS.map((lang) => [lang, loadI18n(lang)]));
  for (const key of KEYS) {
    for (const lang of LANGS) {
      const value = bundles[lang].t(key, '9', '8');
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|moonphase/i.test(value), false, lang + ' ' + key + ' ' + value);
    }
  }
  assert.equal(bundles.en.t('tour_button'), 'Tour');
  assert.equal(bundles.en.t('tour_exit'), 'Exit');
  assert.equal(bundles.en.t('tour_dwell_seconds', 12), '12 s');
  assert.equal(bundles.de.t('tour_stop_moon'), 'Mond und Gezeiten');
  assert.equal(bundles.de.t('tour_tide_spring'), 'Springflut');
  assert.equal(bundles.es.t('tour_button'), 'Recorrido');
  assert.equal(bundles.fr.t('tour_exit'), 'Quitter');
  assert.equal(bundles.pt.t('tour_next'), 'Seguinte');
  assert.equal(bundles.fr.t('tour_title'), 'Visite guidée');
});
