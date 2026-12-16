import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const root = new URL('../../main/resources/static/', import.meta.url);
const Compass = require('../../main/resources/static/meteor-showers.js');

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

function loadTides() {
  const context = { console };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(read('tides.js'), context);
  return context.OrbitlyTides;
}

function loadOrrery() {
  const context = {
    console, Math, Date, Number, Object, Array,
    document: {
      readyState: 'complete',
      getElementById() { return null; },
      addEventListener() {}
    }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(read('orrery-math.js'), context);
  vm.runInContext(read('orrery.js'), context);
  return context.orbitlyOrrery;
}

const Tides = loadTides();
const Orrery = loadOrrery();
const TonightSky = require('../../main/resources/static/tonight-sky.js');
const SkyDome = require('../../main/resources/static/sky-dome.js');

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

function assertGreyChannels(rgb, label) {
  assert.equal(rgb[0], rgb[1], label);
  assert.equal(rgb[1], rgb[2], label);
  assert.ok(rgb[0] >= 80 && rgb[0] <= 220, label + ' luminance ' + rgb[0]);
}

test('radiant sky keeps its day colours and switches to a dim grey night palette', () => {
  const day = Compass.skyPalette(false);
  assert.deepEqual(day.sky, ['#02030a', '#07101c', '#0b1424']);
  assert.equal(day.fieldStar, '#fff');
  assert.equal(day.meteor, 'rgba(255,255,255,0.92)');
  assert.equal(day.fireball, 'rgba(255, 244, 220, 0.98)');
  assert.equal(day.radiantCore, '#fff');
  assert.equal(day.label, '#f7f9fc');
  assert.equal(day.horizon, '#04060c');
  assert.equal(day.tickCenter, 'rgba(220, 236, 248, 0.7)');
  assert.equal(day.fireRadius, 16);
  assert.equal(day.starCap, 0);

  const night = Compass.skyPalette(true);
  walkStrings(night, 'sky', (color, path) => {
    if (path === 'sky.star') return;
    if (typeof color === 'string' && (color.startsWith('#') || color.startsWith('rgb'))) {
      assertNightSafe(color, path);
    }
  });
  assertNightSafe(night.star + '0.75)', 'sky.star');
  assert.ok(night.starCap > 0 && night.starCap < 1);
  assert.ok(night.fireRadius < day.fireRadius);
  assert.notEqual(night.label, night.horizon);
  assert.notEqual(night.tick, night.tickCenter);
  assert.equal(Compass.skyPalette(false).fieldStar, '#fff');
});

test('the orrery keeps planet colours by day and separates them by grey luminance at night', () => {
  assert.deepEqual(JSON.parse(JSON.stringify(Orrery.bodyLook('earth', false).rgb)), [58, 124, 198]);
  assert.deepEqual(JSON.parse(JSON.stringify(Orrery.trackColor('neptune', false))), [130, 168, 255]);
  assert.equal(Orrery.starInk('cool', false), '#c9dcff');
  assert.equal(Orrery.starInk('warm', false), '#ffe6c2');
  assert.equal(Orrery.starInk('white', false), '#ffffff');
  assert.equal(Orrery.sunPalette(false).disk[0], '#fffdf6');
  assert.equal(Orrery.sunPalette(false).reach, 7.2);
  assert.equal(Orrery.labelInk(false).name, '#fff');

  const ids = ['mercury', 'venus', 'earth', 'mars', 'jupiter', 'saturn', 'uranus', 'neptune', 'pluto'];
  const levels = new Set();
  ids.forEach((id) => {
    const look = Orrery.bodyLook(id, true);
    assertGreyChannels(look.rgb, id + ' body');
    assertGreyChannels(look.limb, id + ' limb');
    if (look.air) assertGreyChannels(look.air, id + ' air');
    assert.equal(look.r, Orrery.bodyLook(id, false).r);
    assert.equal(!!look.bands, !!Orrery.bodyLook(id, false).bands);
    assert.equal(!!look.ring, !!Orrery.bodyLook(id, false).ring);
    assertGreyChannels(Orrery.trackColor(id, true), id + ' track');
    levels.add(look.rgb[0]);
  });
  assert.ok(levels.size >= 6, 'planets need distinct night luminances');
  const plutoDay = Orrery.bodyLook('pluto', false);
  assert.ok(plutoDay.rgb[0] > plutoDay.rgb[1] && plutoDay.rgb[1] > plutoDay.rgb[2], 'icy beige');
  assert.ok(plutoDay.rgb[0] - plutoDay.rgb[2] < 70 && plutoDay.rgb[0] - plutoDay.rgb[2] > 20);
  assert.ok(plutoDay.limb[0] > plutoDay.rgb[0]);

  ['warm', 'cool', 'white'].forEach((tone) => assertNightSafe(Orrery.starInk(tone, true), tone));
  const sun = Orrery.sunPalette(true);
  assert.ok(sun.reach < Orrery.sunPalette(false).reach);
  walkStrings(sun, 'sun', (color, path) => {
    if (typeof color === 'string' && (color.startsWith('#') || color.startsWith('rgb'))) {
      assertNightSafe(color, path);
    }
  });
  walkStrings(Orrery.labelInk(true), 'label', (color, path) => assertNightSafe(color, path));
  assert.notEqual(Orrery.labelInk(true).name, Orrery.labelInk(true).sub);
  assert.deepEqual(JSON.parse(JSON.stringify(Orrery.bodyLook('earth', false).rgb)), [58, 124, 198]);
});

test('tides keep the blue Earth by day and a two-tone grey diagram at night', () => {
  const day = Tides.scenePalette(false);
  assert.equal(day.ocean0, '#2f7dff');
  assert.equal(day.ocean1, '#0c3f86');
  assert.equal(day.pin, '#fff6d8');
  assert.equal(day.pinCore, '#ffb703');
  assert.equal(day.moonDisc, '#141820');
  assert.equal(day.bulgeBlur, 18);

  const night = Tides.scenePalette(true);
  walkStrings(night, 'tides', (color, path) => {
    if (typeof color === 'string' && (color.startsWith('#') || color.startsWith('rgb'))) {
      assertNightSafe(color, path);
    }
  });
  assert.notEqual(night.lunar, night.solar);
  assert.notEqual(night.ocean0, night.ocean2);
  assert.ok(night.bulgeBlur < day.bulgeBlur);
  assert.equal(Tides.scenePalette(false).ocean0, '#2f7dff');
});

test('tonight and the sky dome keep their day colours and switch to grey at night', () => {
  assert.equal(TonightSky.palette(false).sky[0], '#07111f');
  assert.equal(TonightSky.palette(false).moon, '#f3e7b2');
  assert.equal(SkyDome.palette(false).iss, '#7fd0ff');
  assert.equal(SkyDome.palette(false).tiangong, '#ffc14d');
  assert.equal(SkyDome.palette(false).moon, '#f3e7b0');

  walkStrings(TonightSky.palette(true), 'tonight', (color, path) => {
    if (typeof color === 'string' && (color.startsWith('#') || color.startsWith('rgb'))) {
      assertNightSafe(color, path);
    }
  });
  walkStrings(SkyDome.palette(true), 'dome', (color, path) => {
    if (typeof color === 'string' && (color.startsWith('#') || color.startsWith('rgb'))) {
      assertNightSafe(color, path);
    }
  });
  const levels = new Set(['iss', 'tiangong', 'hubble', 'moon', 'planet', 'radiant'].map((id) => {
    const color = SkyDome.palette(true)[id];
    assertNightSafe(color, id);
    return color;
  }));
  assert.ok(levels.size >= 6, 'dome targets need distinct night greys');
  assert.equal(TonightSky.palette(false).sky[0], '#07111f');
  assert.equal(SkyDome.palette(false).iss, '#7fd0ff');
});

test('night mode is a live attribute change, and the new views listen for it', () => {
  const app = read('app.js');
  assert.match(app, /new CustomEvent\('orbitly:night'/);
  ['meteor-showers.js', 'orrery.js', 'tides.js', 'encounter.js', 'tonight-sky.js', 'sky-dome.js', 'near-earth.js', 'micro-card.js'].forEach((name) => {
    assert.match(read(name), /addEventListener\('orbitly:night'/);
  });
  const worker = read('service-worker.js');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.match(read('encounter.css'), /html\[data-night="on"\] \.encounter-progress-fill/);
  assert.match(worker, /\/tonight-sky\.js/);
  assert.match(worker, /\/sky-dome\.js/);
  assert.match(worker, /\/sky-views\.css/);
  assert.match(read('sky-views.css'), /html\[data-night="on"\] \.tonight-canvas/);
  assert.match(read('sky-views.css'), /html\[data-night="on"\] \.dome-progress-fill \{ background: #d8d8d8; \}/);
  assert.match(read('meteor-showers.css'), /html\[data-night="on"\] \.radiant-compass-needle[\s\S]*filter:\s*none/);
  assert.match(read('tour.css'), /html\[data-night="on"\] \.tour-progress-fill \{ background: #d8d8d8; \}/);
  assert.match(read('tides.css'), /html\[data-night="on"\] \{\s*--tide-solar: #8f8f8f;/);
  assert.match(read('orrery.css'), /html\[data-night="on"\] \.orrery-planet\.is-selected/);
});
