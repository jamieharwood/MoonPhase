import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const root = new URL('../../main/resources/static/', import.meta.url);

function loadMath() {
  const context = { console, Math, Date, Number, Object, Array };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('orrery-math.js', root), 'utf8'), context);
  return context.OrbitlyOrreryMath;
}

const M = loadMath();

const HORIZONS = [
  ['mercury', '2000-01-01T12:00:00Z', 0.466468841931, 1.41546946904999],
  ['mercury', '2026-11-27T23:28:00Z', 0.378519674543, 1.16083625301682],
  ['mercury', '2075-03-15T00:00:00Z', 0.419357052028, 1.34002851911789],
  ['venus', '2000-01-01T12:00:00Z', 0.720212286809, 1.13757924245212],
  ['venus', '2075-03-15T00:00:00Z', 0.72679128062, 1.27090944065987],
  ['earth', '2000-01-01T12:00:00Z', 0.98332762652701, 0],
  ['earth', '2026-11-27T23:28:00Z', 0.98668159281108, 0],
  ['earth', '2075-03-15T00:00:00Z', 0.99416461269571, 0],
  ['mars', '2026-11-27T23:28:00Z', 1.621036289394, 1.20386500513761],
  ['jupiter', '2000-01-01T12:00:00Z', 4.965377642079, 4.62117524331177],
  ['jupiter', '2075-03-15T00:00:00Z', 5.407321443042, 4.44813980830185],
  ['saturn', '2026-11-27T23:28:00Z', 9.417060471932, 8.85272387588537],
  ['uranus', '2000-01-01T12:00:00Z', 19.9240150244, 20.727171130885],
  ['neptune', '2000-01-01T12:00:00Z', 30.12058818217, 31.024498221734],
  ['neptune', '2075-03-15T00:00:00Z', 29.96440392234, 29.5329657015062],
  ['pluto', '2000-01-01T12:00:00Z', 30.22318615617, 31.0643527312227],
  ['pluto', '2015-07-14T12:00:00Z', 32.90832829897, 31.9012331276215],
  ['pluto', '2026-11-27T23:28:00Z', 35.65038403251, 36.1654464971515],
  ['pluto', '2040-06-01T00:00:00Z', 39.10115251431, 38.8470547272902],
  ['pluto', '2075-03-15T00:00:00Z', 46.34361095354, 47.2697102650016]
];

test('heliocentric positions match JPL Horizons within the Kepler tolerance', () => {
  for (const row of HORIZONS) {
    const ms = Date.parse(row[1]);
    const p = M.heliocentric(row[0], ms);
    const sun = Math.hypot(p.x, p.y, p.z);
    const sunTol = row[2] * 0.002;
    assert.ok(Math.abs(sun - row[2]) <= sunTol, row[0] + ' ' + row[1] + ' sun ' + sun + ' vs ' + row[2]);
    if (row[0] !== 'earth') {
      const earth = M.heliocentric('earth', ms);
      const geo = M.separation(p, earth);
      const geoTol = row[3] * 0.004;
      assert.ok(Math.abs(geo - row[3]) <= geoTol, row[0] + ' ' + row[1] + ' earth ' + geo + ' vs ' + row[3]);
    }
  }
});

test('radial scale keeps inner and outer planets apart', () => {
  const mercury = M.compressRadius(0.39, 'full');
  const earth = M.compressRadius(1, 'full');
  const mars = M.compressRadius(1.52, 'full');
  const neptune = M.compressRadius(30, 'full');
  assert.ok(mercury < earth && earth < mars && mars < neptune);
  assert.ok(mercury > 0.15 && neptune <= 1);
  const innerGap = M.compressRadius(1.52, 'inner') - M.compressRadius(0.39, 'inner');
  const fullGap = M.compressRadius(1.52, 'full') - M.compressRadius(0.39, 'full');
  assert.ok(innerGap > fullGap * 2);
  assert.ok(M.compressRadius(1.52, 'inner') > 0.9);
  const scaled = M.scalePoint(3, 4, 0.5, 'full');
  assert.ok(Math.abs(Math.hypot(scaled.x, scaled.y) - M.compressRadius(5, 'full')) < 1e-9);
});

test('projection is top-down at tilt 0 and edge-on at a right angle', () => {
  const flat = M.project(0, 1, 0, 0, 0);
  assert.ok(Math.abs(flat.x) < 1e-9);
  assert.ok(flat.y < -0.99);
  const up = M.project(0, 0, 1, 0, 0);
  assert.ok(Math.abs(up.x) < 1e-9 && Math.abs(up.y) < 1e-9);
  assert.ok(up.depth > 0.99);
  const edge = M.project(0, 1, 0, 0, Math.PI / 2);
  assert.ok(Math.abs(edge.y) < 1e-9);
  assert.ok(edge.depth > 0.99);
  const lifted = M.project(0, 0, 1, 0, Math.PI / 2);
  assert.ok(Math.abs(lifted.y) > 0.99);
});

/** Ecliptic unit point nearest the camera. Negative depth is the front; canvas y grows downward. */
function nearestEcliptic(azimuth, tilt) {
  let best = null;
  for (let i = 0; i < 720; i++) {
    const angle = (i / 720) * Math.PI * 2;
    const point = { x: Math.cos(angle), y: Math.sin(angle), z: 0 };
    const projected = M.project(point.x, point.y, point.z, azimuth, tilt);
    if (!best || projected.depth < best.projected.depth) best = { point, projected, angle };
  }
  return best;
}

test('dragging the near side moves it with the pointer', () => {
  const views = [
    { azimuth: -0.62, tilt: 0.96 },
    { azimuth: 0, tilt: 0.7 },
    { azimuth: 1.2, tilt: 0.45 },
    { azimuth: 2.5, tilt: 1.05 }
  ];
  for (const view of views) {
    const front = nearestEcliptic(view.azimuth, view.tilt);
    assert.ok(front.projected.depth < -0.3, 'front depth ' + front.projected.depth);
    const grabbed = [
      front.point,
      {
        x: Math.cos(front.angle + 0.4),
        y: Math.sin(front.angle + 0.4),
        z: 0
      }
    ];
    for (const point of grabbed) {
      const before = M.project(point.x, point.y, point.z, view.azimuth, view.tilt);
      assert.ok(before.depth < 0, 'near half');
      const right = M.applyPointerDrag(view.azimuth, view.tilt, 48, 0);
      const rightP = M.project(point.x, point.y, point.z, right.azimuth, right.tilt);
      assert.ok(right.azimuth > view.azimuth, 'drag right increases azimuth');
      assert.equal(right.tilt, view.tilt);
      assert.ok(rightP.x > before.x + 0.04, 'drag right ' + rightP.x + ' vs ' + before.x);
      const left = M.applyPointerDrag(view.azimuth, view.tilt, -48, 0);
      const leftP = M.project(point.x, point.y, point.z, left.azimuth, left.tilt);
      assert.ok(leftP.x < before.x - 0.04, 'drag left');
      const down = M.applyPointerDrag(view.azimuth, view.tilt, 0, 48);
      const downP = M.project(point.x, point.y, point.z, down.azimuth, down.tilt);
      assert.ok(down.tilt < view.tilt, 'drag down decreases tilt');
      assert.equal(down.azimuth, view.azimuth);
      assert.ok(downP.y > before.y + 0.02, 'drag down ' + downP.y + ' vs ' + before.y);
      const up = M.applyPointerDrag(view.azimuth, view.tilt, 0, -48);
      const upP = M.project(point.x, point.y, point.z, up.azimuth, up.tilt);
      assert.ok(upP.y < before.y - 0.02, 'drag up');
    }
  }

  assert.equal(M.applyPointerDrag(0.3, 0.05, 0, 400).tilt, 0);
  assert.equal(M.applyPointerDrag(0.3, 0.05, 0, 400).azimuth, 0.3);
  assert.equal(M.applyPointerDrag(0.3, 1.15, 0, -400).tilt, 1.2);
  assert.equal(M.applyPointerDrag(-0.2, 0.5, 0, 0).azimuth, -0.2);
  assert.equal(M.applyPointerDrag(-0.2, 0.5, 0, 0).tilt, 0.5);

  const src = fs.readFileSync(new URL('orrery.js', root), 'utf8');
  assert.match(src, /M\.applyPointerDrag\(drag\.az,\s*drag\.tilt,\s*dx,\s*dy\)/);
  assert.equal(/addEventListener\('touch/.test(src), false);
});

test('sunlight, speed, period, and playback stepping', () => {
  const light = M.sunward(3, 0, 0);
  assert.ok(light.x < -0.99 && Math.abs(light.y) < 1e-9);
  const v = M.orbitalSpeed(1, 1);
  assert.ok(Math.abs(v - 29.785) < 0.02, v);
  const year = M.periodDays(1);
  assert.ok(Math.abs(year - 365.256) < 0.01);
  const step = M.stepTime(Date.UTC(2026, 11, 12), 1, 1);
  assert.equal(step.ms - Date.UTC(2026, 11, 12), 86400000);
  assert.equal(step.clamped, false);
  const end = M.stepTime(M.RANGE_END - 1000, 30, 10);
  assert.equal(end.ms, M.RANGE_END);
  assert.equal(end.clamped, true);
  assert.equal(M.speedById('month').daysPerSecond > 30, true);
  assert.equal(M.ORDER.length, 9);
  assert.equal(M.ORDER[M.ORDER.length - 1], 'pluto');
  assert.equal(M.INNER.join(','), 'mercury,venus,earth,mars');
  assert.equal(M.INNER.includes('pluto'), false);
});

test('elongation, visibility, and equatorial conversion', () => {
  const earth = { x: 1, y: 0, z: 0 };
  const opposition = M.elongationOf({ x: 2, y: 0, z: 0 }, earth);
  assert.ok(Math.abs(opposition.degrees - 180) < 0.01);
  const quadrature = M.elongationOf({ x: 1, y: 1, z: 0 }, earth);
  assert.ok(Math.abs(quadrature.degrees - 90) < 0.01);
  assert.equal(M.visibilityKind({ body: 'earth' }), 'home');
  assert.equal(M.visibilityKind({ body: 'mercury', elongationDeg: 4, limb: 'evening' }), 'glare');
  assert.equal(M.visibilityKind({ body: 'mars', elongationDeg: 40, altitude: 20, sunAltitude: -10 }), 'night');
  assert.equal(M.visibilityKind({ body: 'mars', elongationDeg: 40, altitude: -2, sunAltitude: -10 }), 'down');
  assert.equal(M.visibilityKind({ body: 'venus', elongationDeg: 40, limb: 'morning' }), 'morning');
  const equinox = M.eclipticToRaDec(1, 0, 0);
  assert.ok(Math.abs(equinox.raHours) < 1e-6);
  assert.ok(Math.abs(equinox.decDeg) < 1e-6);
  const solstice = M.eclipticToRaDec(0, 1, 0);
  assert.ok(Math.abs(solstice.raHours - 6) < 1e-6);
  assert.ok(Math.abs(solstice.decDeg - 23.4392911) < 1e-6);
});

test('constellation names, Saturn pole, and non-overlapping callouts', () => {
  assert.equal(M.constellationName('Leo', 'de'), 'Löwe');
  assert.equal(M.constellationName('Leo', 'fr'), 'Lion');
  assert.equal(M.constellationName('Ori', 'es'), 'Orión');
  assert.equal(M.constellationName('UMa', 'pt'), 'Ursa Maior');
  assert.equal(M.constellationName('Nope', 'en'), 'Nope');
  const pole = M.SATURN_POLE;
  const len = Math.hypot(pole.x, pole.y, pole.z);
  assert.ok(Math.abs(len - 1) < 1e-9);
  assert.ok(pole.z > 0.85 && pole.z < 0.95, pole.z);
  const basis = M.ringBasis(pole);
  const dot = basis.u.x * basis.v.x + basis.u.y * basis.v.y + basis.u.z * basis.v.z;
  assert.ok(Math.abs(dot) < 1e-9);

  const anchors = [];
  for (let i = 0; i < 8; i++) {
    const a = (i / 8) * Math.PI * 2;
    anchors.push({ id: 'p' + i, x: 200 + Math.cos(a) * 120, y: 200 + Math.sin(a) * 120 });
  }
  const placed = M.placeLabels(anchors, { x: 8, y: 8, w: 384, h: 384 }, () => ({ w: 72, h: 36 }));
  const pile = [0, 1, 2, 3].map((i) => ({ id: 'c' + i, x: 200, y: 200 }));
  const separated = M.placeLabels(pile, { x: 8, y: 8, w: 384, h: 384 }, () => ({ w: 70, h: 36 }));
  for (let i = 0; i < separated.length; i++) {
    for (let j = i + 1; j < separated.length; j++) {
      const a = separated[i], b = separated[j];
      const overlap = !(a.x + a.w + 5 <= b.x || b.x + b.w + 5 <= a.x || a.y + a.h + 5 <= b.y || b.y + b.h + 5 <= a.y);
      assert.equal(overlap, false, 'cluster ' + a.id + ' ' + b.id);
    }
  }

  assert.equal(placed.length, 8);
  for (let i = 0; i < placed.length; i++) {
    const a = placed[i];
    assert.ok(a.x >= 8 && a.y >= 8);
    assert.ok(a.x + a.w <= 392 && a.y + a.h <= 392);
    for (let j = i + 1; j < placed.length; j++) {
      const b = placed[j];
      const overlap = !(a.x + a.w + 5 <= b.x || b.x + b.w + 5 <= a.x || a.y + a.h + 5 <= b.y || b.y + b.h + 5 <= a.y);
      assert.equal(overlap, false, a.id + ' overlaps ' + b.id);
    }
  }
});

test('morning and evening match astronomy-engine for a known date', () => {
  const Astronomy = require('../../main/resources/static/vendor/astronomy.browser.min.js');
  const ms = Date.parse('2026-12-12T00:00:00Z');
  const earth = M.heliocentric('earth', ms);
  for (const id of ['mercury', 'venus', 'mars', 'jupiter']) {
    const ours = M.elongationOf(M.heliocentric(id, ms), earth);
    const name = id.charAt(0).toUpperCase() + id.slice(1);
    const ref = Astronomy.Elongation(name, new Date(ms));
    assert.equal(ours.limb, ref.visibility, id + ' ' + ours.limb + ' vs ' + ref.visibility);
    assert.ok(Math.abs(ours.degrees - ref.elongation) < 2, id + ' ' + ours.degrees + ' vs ' + ref.elongation);
  }
});

test('zoom clamps, wheel deltas, pinch scale, and reset', () => {
  assert.equal(M.ZOOM_DEFAULT, 1);
  assert.ok(M.ZOOM_MIN < 0.7 && M.ZOOM_MIN > 0.3);
  assert.ok(M.ZOOM_MAX >= 4 && M.ZOOM_MAX <= 5);
  assert.equal(M.clampZoom(1), 1);
  assert.equal(M.clampZoom(0), M.ZOOM_MIN);
  assert.equal(M.clampZoom(99), M.ZOOM_MAX);
  assert.equal(M.resetZoom(), M.ZOOM_DEFAULT);

  assert.equal(M.normalizeWheelDelta(40, 0), 40);
  assert.equal(M.normalizeWheelDelta(-10, 0), -10);
  const line = M.normalizeWheelDelta(1, 1);
  const three = M.normalizeWheelDelta(3, 1);
  assert.equal(three, line * 3);
  assert.ok(three > 90 && three < 110, 'three lines ≈ one mouse notch, got ' + three);
  assert.equal(M.wheelZoom(1, 3, 1), M.wheelZoom(1, three, 0));
  const page = M.normalizeWheelDelta(1, 2);
  assert.ok(page >= 800);
  assert.equal(M.wheelZoom(1, 1, 2), M.wheelZoom(1, page, 0));
  assert.equal(M.wheelZoom(1, page, 0), M.wheelZoom(1, page * 5, 0));

  const inn = M.wheelZoom(1, -100, 0);
  const out = M.wheelZoom(1, 100, 0);
  assert.ok(inn > 1.08 && inn < 1.2, inn);
  assert.ok(out < 0.92 && out > 0.8, out);
  assert.ok(Math.abs(inn * out - 1) < 1e-9);
  assert.equal(M.wheelZoom(1.25, 0, 0), 1.25);
  assert.equal(M.wheelZoom(4, 0, 1), 4);
  let z = 1;
  for (let i = 0; i < 80; i++) z = M.wheelZoom(z, -100, 0);
  assert.equal(z, M.ZOOM_MAX);
  z = 1;
  for (let i = 0; i < 80; i++) z = M.wheelZoom(z, 100, 0);
  assert.equal(z, M.ZOOM_MIN);

  assert.equal(M.pointerSpan({ x: 0, y: 0 }, { x: 3, y: 4 }), 5);
  assert.equal(M.pinchZoom(1, 120, 240), 2);
  assert.equal(M.pinchZoom(2, 80, 40), 1);
  assert.equal(M.pinchZoom(1, 100, 1), M.ZOOM_MIN);
  assert.equal(M.pinchZoom(4, 10, 1000), M.ZOOM_MAX);
  assert.equal(M.pinchZoom(1.7, 0, 50), 1.7);
  assert.equal(M.pinchZoom(1.7, 50, 0), 1.7);
  assert.equal(M.pinchZoom(1.7, 50, 50), 1.7);

  const hand = M.handoffDrag({ x: 10, y: 20 }, -0.62, 0.96);
  assert.equal(hand.moved, true);
  assert.equal(hand.x, 10);
  assert.equal(hand.y, 20);
  const held = M.applyPointerDrag(hand.az, hand.tilt, 0, 0);
  assert.equal(held.azimuth, -0.62);
  assert.equal(held.tilt, 0.96);
  const nudged = M.applyPointerDrag(hand.az, hand.tilt, 48, 0);
  assert.ok(nudged.azimuth > hand.az);

  const stage = 252;
  assert.equal(M.viewUnit(stage, 'full', 1, false), stage * 0.4);
  assert.equal(M.viewUnit(stage, 'inner', 1, true), stage * 0.44);
  assert.equal(M.viewUnit(stage, 'full', 1, true), stage * 0.33);
  const maxUnit = M.viewUnit(stage, 'full', M.ZOOM_MAX, false);
  const minUnit = M.viewUnit(stage, 'full', M.ZOOM_MIN, false);
  const mercury = M.compressRadius(0.387, 'full') * maxUnit;
  const earth = M.compressRadius(1, 'full') * maxUnit;
  const neptune = M.compressRadius(30, 'full') * minUnit;
  assert.ok(mercury > 70, 'mercury ' + mercury);
  assert.ok(earth > stage * 0.6, 'earth ' + earth);
  assert.ok(neptune < stage * 0.35 && neptune > 28, 'neptune ' + neptune);

  assert.equal(M.markerZoomScale(1), 1);
  const hi = M.markerZoomScale(M.ZOOM_MAX);
  const lo = M.markerZoomScale(M.ZOOM_MIN);
  assert.ok(hi > 1 && hi <= 1.32, hi);
  assert.ok(lo < 1 && lo >= 0.88, lo);
  function legacySun(unit) {
    return Math.max(5, Math.min(14, unit * 0.055));
  }
  for (const unit of [20, 80, 100, 250, 400]) {
    assert.equal(M.sunCoreRadius(unit, 1), legacySun(unit));
  }
  assert.ok(M.sunCoreRadius(900, M.ZOOM_MAX) > 14);
  assert.ok(M.sunCoreRadius(900, M.ZOOM_MAX) <= 22);
  assert.equal(M.sunCoreRadius(20, M.ZOOM_MIN), 5);

  const src = fs.readFileSync(new URL('orrery.js', root), 'utf8');
  const css = fs.readFileSync(new URL('orrery.css', root), 'utf8');
  assert.match(src, /addEventListener\('wheel', onWheel, \{ passive: false \}\)/);
  assert.match(src, /function onWheel\(event\) \{\n {4}event\.preventDefault\(\);/);
  assert.match(src, /M\.wheelZoom\(zoom, event\.deltaY, event\.deltaMode\)/);
  assert.match(src, /M\.pinchZoom\(pinch\.zoom, pinch\.dist, dist\)/);
  assert.match(src, /M\.handoffDrag\(list\[0\], azimuth, tilt\)/);
  assert.match(src, /M\.applyPointerDrag\(drag\.az,\s*drag\.tilt,\s*dx,\s*dy\)/);
  assert.equal(/addEventListener\('touch/.test(src), false);
  assert.match(css, /\.orrery-canvas \{[^}]*touch-action:\s*none/s);
  assert.match(css, /overscroll-behavior:\s*none/);
});

test('Pluto is a dwarf on the J2000 elements, with a tilted ellipse that fits when zoomed out', () => {
  assert.equal(M.ORDER.includes('pluto'), true);
  assert.equal(M.INNER.includes('pluto'), false);
  const j2000 = Date.parse('2000-01-01T12:00:00Z');
  const el = M.elements('pluto', j2000);
  assert.ok(Math.abs(el.a - 39.48211675) < 1e-6, el.a);
  assert.ok(Math.abs(el.e - 0.24882730) < 1e-8, el.e);
  assert.ok(Math.abs(el.inc - 17.14001206) < 1e-6, el.inc);
  const node = ((el.node % 360) + 360) % 360;
  const varpi = ((el.varpi % 360) + 360) % 360;
  assert.ok(Math.abs(node - 110.30393684) < 1e-6, node);
  assert.ok(Math.abs(varpi - 224.06891629) < 1e-6, varpi);
  let arg = varpi - node;
  if (arg < 0) arg += 360;
  assert.ok(Math.abs(arg - 113.76497945) < 1e-4, arg);
  const meanLong = ((el.meanAnomaly + el.varpi) % 360 + 360) % 360;
  assert.ok(Math.abs(meanLong - 238.92903833) < 1e-4, meanLong);

  const years = M.periodDays(el.a) / 365.256363;
  assert.ok(years > 247.5 && years < 248.6, years);

  const samples = M.orbitSamples('pluto', j2000, 360);
  const a = samples[0];
  const b = samples[90];
  const cross = {
    x: a.y * b.z - a.z * b.y,
    y: a.z * b.x - a.x * b.z,
    z: a.x * b.y - a.y * b.x
  };
  const pole = Math.hypot(cross.x, cross.y, cross.z);
  const inc = Math.acos(Math.abs(cross.z) / pole) * 180 / Math.PI;
  assert.ok(Math.abs(inc - 17.14) < 0.05, inc);

  let maxCyl = 0;
  let minCyl = Infinity;
  let maxZ = 0;
  for (const p of samples) {
    const s = M.scalePoint(p.x, p.y, p.z, 'full');
    const cyl = Math.hypot(s.x, s.y);
    maxCyl = Math.max(maxCyl, cyl);
    minCyl = Math.min(minCyl, cyl);
    maxZ = Math.max(maxZ, Math.abs(s.z));
  }
  assert.ok(maxCyl > minCyl * 1.25, 'ellipse ' + maxCyl + ' / ' + minCyl);
  assert.ok(maxZ > 0.25, 'lift ' + maxZ);
  assert.ok(maxCyl > 1, 'aphelion sits outside the 32 AU rim');
  assert.ok(M.compressRadius(30, 'full') <= 1);

  const stage = 252;
  const minUnit = M.viewUnit(stage, 'full', M.ZOOM_MIN, false);
  const reach = maxCyl * minUnit;
  assert.ok(reach < stage * 0.42, 'zoomed out ' + reach);
  assert.ok(reach > stage * 0.22, 'still readable ' + reach);
  const tilted = maxCyl * Math.abs(Math.cos(1.2)) + maxZ * Math.abs(Math.sin(1.2));
  assert.ok(tilted * minUnit < stage * 0.46, 'tilted reach ' + tilted * minUnit);

  const today = M.heliocentric('pluto', Date.parse('2026-12-12T00:00:00Z'));
  const placed = M.scalePoint(today.x, today.y, today.z, 'full');
  const open = M.viewUnit(stage, 'full', M.ZOOM_DEFAULT, false);
  assert.ok(Math.hypot(placed.x, placed.y) * open < stage * 0.46);

  const system = M.systemAt(j2000);
  const pluto = system.find((body) => body.id === 'pluto');
  const earth = system.find((body) => body.id === 'earth');
  assert.equal(pluto.dwarf, true);
  assert.equal(earth.dwarf, false);
  assert.ok(Math.abs(pluto.inc - 17.14) < 0.02);
  assert.ok(pluto.sunAu > 29 && pluto.sunAu < 32, pluto.sunAu);
  assert.ok(pluto.earthAu > 29, pluto.earthAu);

  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  assert.match(html, /id="orrery-hud-note"/);
  const view = fs.readFileSync(new URL('orrery.js', root), 'utf8');
  assert.match(view, /pluto: \{ rgb: \[196, 176, 154\]/);
  assert.match(view, /tr\('orrery_dwarf'\)/);
  const i18n = fs.readFileSync(new URL('i18n.js', root), 'utf8');
  assert.equal(i18n.split('"orrery_dwarf"').length - 1, 5);
  assert.equal(i18n.split('"orrery_inclination"').length - 1, 5);
});

test('orrery scripts stay free of banned claims and are precached', () => {
  for (const file of ['orrery.js', 'orrery-math.js', 'orrery.css']) {
    const src = fs.readFileSync(new URL(file, root), 'utf8');
    assert.equal(/real-?time|moonphase/i.test(src), false, file);
    assert.equal(/\blive\b/i.test(src), false, file);
  }
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  assert.match(html, /orrery-math\.js\?v=/);
  assert.match(html, /orrery\.js\?v=/);
  assert.match(html, /id="orrery-canvas"/);
  assert.match(html, /id="card-solar"/);
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  for (const asset of ['/orrery.js', '/orrery-math.js', '/orrery.css']) {
    assert.equal(worker.includes("'" + asset + "'"), true, asset);
  }
});
