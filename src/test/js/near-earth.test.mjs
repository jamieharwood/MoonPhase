import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const satellite = require('../../main/resources/static/vendor/satellite.min.js');
const M = require('../../main/resources/static/near-earth-math.js');

const root = new URL('../../main/resources/static/', import.meta.url);
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'neo_alt', 'neo_alt_range', 'neo_altitude', 'neo_canvas', 'neo_elements', 'neo_fallback',
  'neo_hint', 'neo_inc', 'neo_inclination', 'neo_kms', 'neo_overview', 'neo_pause', 'neo_play',
  'neo_reset', 'neo_shell', 'neo_shells', 'neo_speed', 'neo_starlink', 'src_near_orbits'
];

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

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
  vm.runInContext(read('i18n.js'), context);
  return context.I18n;
}

function parseColor(color) {
  let match = String(color).match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
  if (match) {
    let hex = match[1];
    if (hex.length === 3) hex = hex[0] + hex[0] + hex[1] + hex[1] + hex[2] + hex[2];
    return {
      r: parseInt(hex.slice(0, 2), 16),
      g: parseInt(hex.slice(2, 4), 16),
      b: parseInt(hex.slice(4, 6), 16),
      a: 1
    };
  }
  match = String(color).match(/^rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([0-9.]+)\s*)?\)$/);
  if (!match) return null;
  return {
    r: Number(match[1]),
    g: Number(match[2]),
    b: Number(match[3]),
    a: match[4] == null ? 1 : Number(match[4])
  };
}

function assertNightSafe(color, label) {
  const ink = parseColor(color);
  assert.ok(ink, label + ' is not a colour: ' + color);
  if (ink.a === 0) return;
  assert.ok(!(ink.b > ink.r + 15 && ink.b > 70), label + ' is blue: ' + color);
  assert.ok(!(ink.g > ink.r + 15 && ink.b > ink.r + 15 && ink.g > 70), label + ' is cyan: ' + color);
  const max = Math.max(ink.r, ink.g, ink.b);
  const min = Math.min(ink.r, ink.g, ink.b);
  assert.ok(max - min <= 8, label + ' is tinted: ' + color);
  if (ink.a > 0.25) {
    assert.ok(!(max >= 242 && min >= 230), label + ' is near-white: ' + color);
  }
}

function walkStrings(value, path, visit) {
  if (typeof value === 'string') visit(value, path);
  else if (Array.isArray(value)) value.forEach((item, index) => walkStrings(item, path + '[' + index + ']', visit));
  else if (value && typeof value === 'object') {
    Object.keys(value).forEach((key) => walkStrings(value[key], path + '.' + key, visit));
  }
}

function planeInclination(altKm, incDeg, raanDeg) {
  const a = M.orbitPoint(altKm, incDeg, raanDeg, 0.4);
  const b = M.orbitPoint(altKm, incDeg, raanDeg, 1.7);
  const cross = {
    x: a.y * b.z - a.z * b.y,
    y: a.z * b.x - a.x * b.z,
    z: a.x * b.y - a.y * b.x
  };
  return Math.acos(Math.abs(cross.z) / Math.hypot(cross.x, cross.y, cross.z)) * 180 / Math.PI;
}

test('visual radius follows true altitude and stays clear of the globe', () => {
  const order = ['tiangong', 'iss', 'hubble', 'starlink', 'kuiper'];
  const radii = order.map((id) => M.visualRadius(M.CATALOG[id].altKm));
  for (let i = 1; i < radii.length; i++) {
    assert.ok(radii[i] > radii[i - 1] + 0.12, order[i] + ' ' + radii[i] + ' vs ' + radii[i - 1]);
  }
  let previous = 0;
  for (let alt = 200; alt <= 900; alt += 5) {
    const radius = M.visualRadius(alt);
    assert.ok(radius >= previous, alt + ' ' + radius);
    assert.ok(radius >= 1.18, alt + ' clips ' + radius);
    previous = radius;
  }
  const iss = M.orbitPoint(420, 51.6, 28, 0.8);
  const placed = M.place(iss.x, iss.y, iss.z, 420);
  const drawn = Math.hypot(placed.x, placed.y, placed.z);
  assert.ok(Math.abs(drawn - M.visualRadius(420)) < 1e-9);
  assert.ok(drawn > (M.EARTH_RADIUS_KM + 420) / M.EARTH_RADIUS_KM + 0.3);
  assert.ok(Math.abs(Math.hypot(iss.x, iss.y, iss.z) - (6371 + 420)) < 1e-6);
});

test('fallback orbits keep inclination, period and a closed exaggerated track', () => {
  assert.ok(Math.abs(planeInclination(420, 51.6, 28) - 51.6) < 0.05);
  assert.ok(Math.abs(planeInclination(390, 41.5, 128) - 41.5) < 0.05);
  assert.ok(Math.abs(planeInclination(535, 28.5, 214) - 28.5) < 0.05);
  const period = M.periodSeconds(420);
  assert.ok(period > 5400 && period < 5750, period);
  const speed = M.circularSpeed(420);
  assert.ok(speed > 7.55 && speed < 7.75, speed);

  const track = M.fallbackTrack('iss', 420, 96);
  assert.equal(track.length, 96);
  const radius = M.visualRadius(420);
  let maxZ = 0;
  for (const point of track) {
    const drawn = Math.hypot(point.x, point.y, point.z);
    assert.ok(Math.abs(drawn - radius) < 1e-9);
    maxZ = Math.max(maxZ, Math.abs(point.z));
  }
  assert.ok(Math.abs(maxZ / radius - Math.sin(51.6 * Math.PI / 180)) < 0.02);

  for (const ring of M.shellRings('starlink')) {
    assert.equal(ring.altKm, 550);
    assert.ok(M.visualRadius(ring.altKm) > M.visualRadius(535));
  }
  const kuiper = M.shellRings('kuiper').map((ring) => ring.altKm);
  assert.deepEqual(kuiper, [610, 620, 630]);
  assert.ok(M.visualRadius(610) > M.visualRadius(550));
  const samples = M.ringSamples(550, 53, 12, 12);
  assert.equal(samples.length, 12);
  assert.ok(Math.abs(Math.hypot(samples[0].x, samples[0].y, samples[0].z) - M.visualRadius(550)) < 1e-9);
});

test('depth splits the near side from the far side and hides the far arc behind the disk', () => {
  const px = 40;
  function screen(x, y, z) {
    const p = M.project(x, y, z, 0, 0.9);
    return { sx: p.x * px, sy: p.y * px, depth: p.depth };
  }
  const near = screen(0, -1.5, 0);
  const farInside = screen(0, 0.35, 0);
  const farOutside = screen(0, 1.8, 0);
  assert.ok(near.depth < 0);
  assert.ok(farInside.depth > 0 && farOutside.depth > farInside.depth);
  assert.equal(M.occluded(near.depth, near.sx, near.sy, 0, 0, px), false);
  assert.equal(M.occluded(farInside.depth, farInside.sx, farInside.sy, 0, 0, px), true);
  assert.equal(M.occluded(farOutside.depth, farOutside.sx, farOutside.sy, 0, 0, px), false);
  assert.equal(M.occluded(0, 0, 0, 0, 0, px), false);
});

test('selection, hit testing and the camera stay inside their limits', () => {
  assert.equal(M.toggleSelection(null, 'iss'), 'iss');
  assert.equal(M.toggleSelection('iss', 'iss'), null);
  assert.equal(M.toggleSelection('iss', 'hubble'), 'hubble');
  assert.equal(M.toggleSelection('iss', 'nope'), 'iss');
  assert.equal(M.toggleSelection(null, ''), null);

  const hit = M.hitMarker([
    { id: 'iss', x: 10, y: 10, r: 3 },
    { id: 'hubble', x: 40, y: 12, r: 3 }
  ], 12, 11);
  assert.equal(hit, 'iss');
  assert.equal(M.hitMarker([{ id: 'iss', x: 0, y: 0, r: 3 }], 40, 40), null);
  const top = M.hitMarker([
    { id: 'iss', x: 0, y: 0, r: 4 },
    { id: 'tiangong', x: 2, y: 0, r: 4 }
  ], 1, 0);
  assert.equal(top, 'tiangong');

  const dragged = M.applyPointerDrag(0.2, 0.5, 40, -30);
  assert.ok(dragged.azimuth > 0.2);
  assert.ok(dragged.tilt > 0.5 && dragged.tilt <= 1.2);
  assert.equal(M.applyPointerDrag(0, 0.1, 0, 400).tilt, 0);
  assert.equal(M.applyWheelZoom(1, 0), 1);
  assert.equal(M.applyWheelZoom(1, -5000), M.ZOOM_MAX);
  assert.equal(M.applyWheelZoom(1, 5000), M.ZOOM_MIN);
  assert.ok(M.applyPinchZoom(1, 1.2) > 1);
  assert.equal(M.applyPinchZoom(1, 0), 1);
  const home = M.resetView();
  assert.equal(home.azimuth, M.HOME.azimuth);
  assert.equal(home.tilt, M.HOME.tilt);
  assert.equal(home.zoom, 1);

  assert.equal(M.stepTime(1000, 20, false, false), 1000);
  assert.equal(M.stepTime(1000, 20, true, true), 1000);
  assert.equal(M.stepTime(1000, 20, true, false), 1000 + 20 * M.MOTION_SCALE);
  assert.equal(M.stepTime(1000, 500, true, false), 1000 + 48 * M.MOTION_SCALE);
});

test('day and night lighting and the night palette stay neutral', () => {
  const june = M.sunVector(Date.parse('2026-06-21T12:00:00Z'));
  const december = M.sunVector(Date.parse('2026-12-21T12:00:00Z'));
  assert.ok(Math.abs(Math.hypot(june.x, june.y, june.z) - 1) < 1e-9);
  assert.ok(june.z > 0.25, june.z);
  assert.ok(december.z < -0.25, december.z);
  const start = M.gmstRad(Date.parse('2026-06-21T00:00:00Z'));
  const later = M.gmstRad(Date.parse('2026-06-21T06:00:00Z'));
  let turn = later - start;
  if (turn < 0) turn += Math.PI * 2;
  assert.ok(turn > 1.45 && turn < 1.7, turn);
  const pole = M.surfacePoint(90, 10, 1.2);
  assert.ok(Math.abs(pole.z - 1) < 1e-9);
  assert.ok(Math.hypot(pole.x, pole.y) < 1e-9);
  const equator = M.surfacePoint(0, 0, 0);
  assert.ok(Math.abs(equator.z) < 1e-9);
  assert.ok(Math.abs(Math.hypot(equator.x, equator.y) - 1) < 1e-9);

  walkStrings(M.palette(true), 'night', (color, path) => {
    if (color.startsWith('#') || color.startsWith('rgb')) assertNightSafe(color, path);
  });
  const night = M.palette(true);
  const day = M.palette(false);
  const inks = ['iss', 'tiangong', 'hubble', 'starlink', 'kuiper'];
  assert.equal(new Set(inks.map((id) => night[id])).size, inks.length);
  assert.notEqual(day.iss, night.iss);
  assert.equal(day.iss, M.trackColor('iss', false));
  assert.equal(night.tiangong, M.trackColor('tiangong', true));
});

test('elements propagate a real ISS state and exaggerate it onto the globe', () => {
  const omm = JSON.parse(fs.readFileSync(new URL('../resources/feeds/omm-iss.json', import.meta.url), 'utf8'))[0];
  const when = Date.parse(omm.EPOCH.endsWith('Z') ? omm.EPOCH : omm.EPOCH + 'Z');
  const body = { data: { satellites: [{ craft: 'iss', source: 'celestrak', omm: omm }] } };
  const satrecs = M.parseElements(body, satellite);
  assert.ok(satrecs.iss);
  assert.equal(M.parseElements({ data: { satellites: [] } }, satellite).iss, undefined);
  assert.deepEqual(M.parseElements(body, null), {});

  const state = M.craftState('iss', when, { satrecs: satrecs, satellite: satellite });
  assert.equal(state.source, 'elements');
  assert.equal(state.kind, 'station');
  assert.equal(state.nameKey, 'sat_iss');
  assert.ok(state.altKm > 400 && state.altKm < 450, state.altKm);
  assert.ok(Math.abs(state.incDeg - 51.63) < 0.05, state.incDeg);
  assert.ok(state.speedKmS > 7.4 && state.speedKmS < 7.9, state.speedKmS);
  const drawn = Math.hypot(state.scene.x, state.scene.y, state.scene.z);
  assert.ok(Math.abs(drawn - state.visual) < 1e-9);
  assert.ok(state.visual > M.visualRadius(390));
  assert.ok(state.visual < M.visualRadius(535));

  const fallback = M.craftState('iss', when, { altitudes: { iss: 431 } });
  assert.equal(fallback.source, 'fallback');
  assert.equal(fallback.altKm, 431);
  assert.equal(M.craftState('hubble', when, {}).altKm, 535);
  const shell = M.craftState('kuiper', when, { counts: { kuiper: 12 } });
  assert.equal(shell.kind, 'shell');
  assert.equal(shell.count, 12);
  assert.equal(shell.altLo, 610);
  assert.equal(shell.altHi, 630);
  assert.equal(shell.source, 'fallback');

  const track = M.orbitTrack(satrecs.iss, when, satellite, 48);
  assert.ok(track.length >= 40, track.length);
  let maxZ = 0;
  let radius = 0;
  for (const point of track) {
    const span = Math.hypot(point.x, point.y, point.z);
    radius = Math.max(radius, span);
    maxZ = Math.max(maxZ, Math.abs(point.z));
    assert.ok(point.altKm > 390 && point.altKm < 460);
  }
  assert.ok(maxZ / radius > 0.7, maxZ / radius);
});

test('the Near Earth card keeps its tables and wires the earth view', () => {
  const html = read('index.html');
  assert.match(html, /id="neo-canvas"/);
  assert.match(html, /id="neo-reset"/);
  assert.match(html, /id="neo-play"/);
  assert.match(html, /id="neo-shells"/);
  assert.match(html, /data-neo="iss"/);
  assert.match(html, /data-neo="tiangong"/);
  assert.match(html, /data-neo="hubble"/);
  assert.match(html, /data-neo="starlink"/);
  assert.match(html, /data-neo="kuiper"/);
  assert.match(html, /id="leo-iss"/);
  assert.match(html, /id="leo-tiangong"/);
  assert.match(html, /id="leo-hubble"/);
  assert.match(html, /id="leo-starlink"/);
  assert.match(html, /id="leo-kuiper"/);
  assert.match(html, /id="craft-tbody"/);
  assert.match(html, /id="iss-crew-note"/);
  assert.match(html, /id="next-crew"/);
  assert.match(html, /near-earth-math\.js\?v=/);
  assert.match(html, /near-earth\.js\?v=/);
  assert.match(html, /near-earth\.css\?v=/);

  const view = read('near-earth.js');
  for (const needle of [
    'tr[data-neo]', 'pointerdown', 'pointermove', 'wheel', 'neo-reset', 'neo-play', 'neo-shells',
    'IntersectionObserver', 'prefers-reduced-motion', 'orbitly:night', 'orbitly:snapshot',
    'orbitly:feed', 'orbitly:card-layout', 'orbitly:translated'
  ]) {
    assert.equal(view.includes(needle), true, needle);
  }
  const css = read('near-earth.css');
  assert.match(css, /#card-near\.is-maximized \.neo-stage/);
  assert.match(css, /html\[data-night="on"\] \.neo-swatch\[data-neo-swatch="iss"\]/);
  assert.match(css, /@media \(prefers-reduced-motion: reduce\)/);

  const worker = read('service-worker.js');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  for (const asset of ['/near-earth-math.js', '/near-earth.js', '/near-earth.css']) {
    assert.equal(worker.includes("'" + asset + "'"), true, asset);
  }

  const i18n = read('i18n.js');
  for (const key of KEYS) assert.equal(i18n.split('"' + key + '"').length - 1, 5, key);
  for (const lang of LANGS) {
    const bundle = loadI18n(lang);
    for (const key of KEYS) {
      const value = bundle.t(key, 420, 630);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|moonphase/i.test(value), false, value);
      assert.equal(/\blive\b/i.test(value), false, value);
    }
  }
  const en = loadI18n('en');
  assert.equal(en.t('neo_alt', 420.4), '420 km');
  assert.equal(en.t('neo_alt_range', 610, 630), '610–630 km');
  assert.equal(en.t('neo_kms', 7.66), '7.66 km/s');
  assert.equal(en.t('neo_overview').includes('real ones'), true);

  for (const file of ['near-earth.js', 'near-earth-math.js', 'near-earth.css']) {
    const src = read(file);
    assert.equal(/real-?time|moonphase/i.test(src), false, file);
    assert.equal(/\blive\b/i.test(src), false, file);
  }
});
