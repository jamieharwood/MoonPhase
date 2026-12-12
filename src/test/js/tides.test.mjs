import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'card_tides', 'src_tides',
  'tides_align_intermediate', 'tides_align_quadrature', 'tides_align_syzygy',
  'tides_apogee', 'tides_bar', 'tides_canvas', 'tides_canvas_idle', 'tides_chart',
  'tides_days', 'tides_distance', 'tides_error', 'tides_force', 'tides_index',
  'tides_kicker', 'tides_km', 'tides_mean', 'tides_next_neap', 'tides_next_spring',
  'tides_note', 'tides_now', 'tides_pause', 'tides_perigee', 'tides_phase',
  'tides_play', 'tides_regime_moderate', 'tides_regime_neap', 'tides_regime_spring',
  'tides_retry', 'tides_scrub', 'tides_sidereal', 'tides_synodic', 'tides_waiting'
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
});

test('the card, sources and cache are wired', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  const src = fs.readFileSync(new URL('tides.js', root), 'utf8');
  assert.match(html, /id="card-tides"/);
  assert.match(html, /id="tides-play"/);
  assert.match(html, /id="tides-scrub"/);
  assert.match(html, /id="tides-now"/);
  assert.match(html, /tides\.js\?v=/);
  assert.match(html, /tides\.css\?v=/);
  assert.match(worker, /orbitly-v43/);
  assert.equal(worker.includes("'/tides.js'"), true);
  assert.equal(worker.includes("'/tides.css'"), true);
  assert.equal(/real-?time|moonphase/i.test(src), false);
  assert.match(src, /\/api\/tides/);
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
  assert.equal(bundles.en.t('tides_play'), 'Play');
  assert.equal(bundles.en.t('tides_now'), 'Now');
  assert.equal(bundles.en.t('tides_days', 27.321661), '27.3 d');
  assert.equal(bundles.de.t('tides_regime_spring'), 'Springflut');
  assert.equal(bundles.fr.t('tides_regime_neap'), 'Morte-eau');
});
