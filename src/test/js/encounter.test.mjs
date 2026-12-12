import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'enc_at', 'enc_canvas', 'enc_earth', 'enc_hint', 'enc_index', 'enc_inside',
  'enc_miss', 'enc_moon', 'enc_next', 'enc_outside', 'enc_passage', 'enc_pause',
  'enc_play', 'enc_prev', 'enc_progress', 'enc_schematic', 'enc_size', 'enc_speed',
  'enc_when'
];

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

function load(names) {
  const context = { console, Math, Date, Number, Object, Array };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  names.forEach((name) => vm.runInContext(read(name), context));
  return context;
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

const math = load(['encounter-math.js']);
const both = load(['orrery-math.js', 'encounter-math.js']);
const E = math.OrbitlyEncounterMath;
const Orrery = both.OrbitlyOrreryMath;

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

test('reference rings keep the Moon and the miss distance readable', () => {
  const sub = E.referenceRings(0.3);
  assert.ok(sub.includes(1));
  assert.ok(sub.some((ring) => ring < 1));
  assert.equal(Math.max(...sub), 1);
  assert.ok(sub.every((ring, index) => index === 0 || ring > sub[index - 1]));

  const nearMoon = E.referenceRings(0.6);
  assert.ok(nearMoon.includes(0.5) && nearMoon.includes(1));
  assert.equal(Math.max(...nearMoon), 1);

  const mid = E.referenceRings(3);
  assert.ok(mid.includes(1) && mid.includes(5));
  assert.ok(!mid.includes(10));
  assert.ok(Math.max(...mid) >= 3);

  assert.deepEqual(JSON.parse(JSON.stringify(E.referenceRings(8))), [1, 5, 10]);

  const far = E.referenceRings(18);
  assert.ok(far.includes(1) && far.includes(10));
  assert.ok(far[far.length - 1] >= 18);
  assert.ok(far.length <= 4);

  assert.deepEqual(JSON.parse(JSON.stringify(E.referenceRings(1.4))), [1, 2]);
  assert.equal(E.sceneRadius(0.3), 1);
  assert.ok(E.sceneRadius(8) >= 10 && E.sceneRadius(8) < 12);
  assert.ok(E.sceneRadius(18) > 18);
  assert.ok(E.referenceRings(Number.NaN).includes(1));
});

test('the flyby passes Earth at the published miss distance in 3D', () => {
  for (const miss of [0.3, 1, 3, 8, 18]) {
    const samples = E.flybySamples(miss, 81);
    assert.equal(samples.length, 81);
    const closest = samples[40];
    const distance = Math.hypot(closest.x, closest.y, closest.z);
    assert.ok(Math.abs(distance - miss) < 1e-9, miss + ' closest ' + distance);
    assert.ok(Math.abs(closest.y) < 1e-9 && Math.abs(closest.z) < 1e-9);
    const end = samples[0];
    const endDist = Math.hypot(end.x, end.y, end.z);
    assert.ok(endDist > miss * 1.12, miss + ' leg ' + endDist);
    let min = Infinity;
    let maxZ = 0;
    samples.forEach((sample) => {
      min = Math.min(min, Math.hypot(sample.x, sample.y, sample.z));
      maxZ = Math.max(maxZ, Math.abs(sample.z));
    });
    assert.ok(Math.abs(min - miss) < 1e-6, 'minimum is the miss');
    assert.ok(maxZ > miss * 0.05, 'the path leaves the ecliptic');
    const travel = E.tangent(samples, 40);
    assert.ok(travel.y > 0.5, 'travel runs along +y at closest approach');
    const at = E.sampleAt(samples, 0.5);
    assert.ok(Math.abs(Math.hypot(at.x, at.y, at.z) - miss) < 1e-6);
    assert.ok(endDist <= E.sceneRadius(miss) + 1e-6);
  }
});

test('drag, zoom, and reset match the orrery camera', () => {
  const views = [
    [-0.62, 0.96, 48, 0],
    [-0.62, 0.96, -36, 20],
    [0.4, 0.2, 0, 48],
    [1.1, 1.05, 12, -60],
    [0.3, 0.05, 0, 400]
  ];
  for (const row of views) {
    assert.deepEqual(
      JSON.parse(JSON.stringify(E.applyPointerDrag(row[0], row[1], row[2], row[3]))),
      JSON.parse(JSON.stringify(Orrery.applyPointerDrag(row[0], row[1], row[2], row[3])))
    );
  }
  const point = E.project(0.4, 0.8, 0.2, -0.62, 0.96);
  const same = Orrery.project(0.4, 0.8, 0.2, -0.62, 0.96);
  assert.ok(Math.abs(point.x - same.x) < 1e-12);
  assert.ok(Math.abs(point.y - same.y) < 1e-12);
  assert.ok(Math.abs(point.depth - same.depth) < 1e-12);

  const before = E.project(1, 0, 0, -0.62, 0.96);
  const right = E.applyPointerDrag(-0.62, 0.96, 48, 0);
  const after = E.project(1, 0, 0, right.azimuth, right.tilt);
  assert.ok(right.azimuth > -0.62);
  assert.equal(right.tilt, 0.96);
  assert.ok(after.x > before.x);

  assert.ok(E.applyWheelZoom(1, 120) < 1);
  assert.ok(E.applyWheelZoom(1, -120) > 1);
  assert.equal(E.applyWheelZoom(1, 0), 1);
  assert.equal(E.applyWheelZoom(0.2, 8000), E.ZOOM_MIN);
  assert.equal(E.applyWheelZoom(3, -8000), E.ZOOM_MAX);
  assert.equal(E.applyPinchZoom(1, 2), 2);
  assert.equal(E.applyPinchZoom(1, 0.5), 0.5);
  assert.equal(E.applyPinchZoom(2, 10), E.ZOOM_MAX);
  assert.equal(E.applyPinchZoom(1, 0), 1);

  const home = E.resetView();
  assert.equal(home.azimuth, -0.62);
  assert.equal(home.tilt, 0.96);
  assert.equal(home.zoom, 1);
});

test('auto-cycle advances on a 7 second cadence and selection restarts it', () => {
  assert.equal(E.CYCLE_MS, 7000);
  const resting = { index: 0, count: 3, cycleElapsed: 0, paused: false, hidden: false };
  const early = E.tickCycle(resting, 6999);
  assert.equal(early.index, 0);
  assert.equal(early.advanced, false);
  assert.equal(early.cycleElapsed, 6999);

  const step = E.tickCycle(early, 1);
  assert.equal(step.index, 1);
  assert.equal(step.advanced, true);
  assert.equal(step.cycleElapsed, 0);

  const wrap = E.tickCycle({ index: 2, count: 3, cycleElapsed: 0, paused: false, hidden: false }, 7000);
  assert.equal(wrap.index, 0);

  const paused = E.tickCycle({ index: 1, count: 4, cycleElapsed: 100, paused: true, hidden: false }, 8000);
  assert.equal(paused.index, 1);
  assert.equal(paused.cycleElapsed, 100);
  assert.equal(paused.advanced, false);

  const hidden = E.tickCycle({ index: 1, count: 4, cycleElapsed: 100, paused: false, hidden: true }, 8000);
  assert.equal(hidden.index, 1);
  assert.equal(hidden.advanced, false);

  assert.equal(E.cycleIndex(0, 3, -1), 2);
  assert.equal(E.cycleIndex(2, 3, 1), 0);
  assert.equal(E.cycleProgress(3500, 7000), 0.5);
  assert.equal(E.cycleProgress(9000, 7000), 1);
  assert.equal(E.shouldAdvance(7000, 7000, false, false), true);
  assert.equal(E.shouldAdvance(7000, 7000, true, false), false);
  assert.equal(E.shouldAdvance(7000, 7000, false, true), false);

  const picked = E.selectItem({ paused: true, cycleElapsed: 5000 }, 2, 3);
  assert.equal(picked.index, 2);
  assert.equal(picked.cycleElapsed, 0);
  assert.equal(picked.paused, true);

  assert.equal(E.flybyPhase(0, 7000), 0);
  const mid = E.flybyPhase(3500, 7000);
  assert.ok(Math.abs(mid - 0.5) < 0.02);
  assert.ok(E.flybyPhase(1000, 7000) < E.flybyPhase(2000, 7000));
  assert.equal(E.fadeIn(0, 420), 0);
  assert.equal(E.fadeIn(420, 420), 1);
  assert.ok(E.fadeIn(210, 420) > 0.4 && E.fadeIn(210, 420) < 0.6);
});

test('miss distance is lunar kilometres and inside or outside the Moon', () => {
  assert.equal(E.LD_KM, 384400);
  assert.equal(E.lunarKm(1), 384400);
  assert.equal(E.lunarKm(0.5), 192200);
  assert.equal(E.lunarKm(Number.NaN), null);
  assert.equal(E.passage(0.3), 'inside');
  assert.equal(E.passage(1), 'at');
  assert.equal(E.passage(2.5), 'outside');
  assert.equal(E.passage('nope'), 'unknown');
});

test('night mode uses a grey encounter palette and day keeps a blue Earth', () => {
  const day = E.scenePalette(false);
  const dayEarth = parseColor(day.earthLit);
  assert.ok(dayEarth.b > dayEarth.r + 15 && dayEarth.b > 70);

  const night = E.scenePalette(true);
  walkStrings(night, 'encounter', (color, path) => {
    if (color.startsWith('#') || color.startsWith('rgb')) assertNightSafe(color, path);
  });
  assert.equal(E.scenePalette(false).earthLit, day.earthLit);
  assert.notEqual(night.earthLit, day.earthLit);
  assert.notEqual(night.label, night.sky);
});

test('the close-approach view is wired for drag, zoom, cycling, and night mode', () => {
  const js = read('encounter.js');
  const css = read('encounter.css');
  const html = read('index.html');
  const worker = read('service-worker.js');
  const bodies = read('small-bodies.js');

  assert.match(js, /applyPointerDrag\(drag\.az,\s*drag\.tilt,\s*dx,\s*dy\)/);
  assert.match(js, /addEventListener\(\s*'wheel',\s*\w+,\s*\{\s*passive:\s*false\s*\}\s*\)/);
  assert.match(js, /preventDefault\(\)/);
  assert.match(js, /addEventListener\('orbitly:night'/);
  assert.match(js, /requestAnimationFrame/);
  assert.match(js, /visibilitychange/);
  assert.match(js, /tickCycle/);
  assert.match(js, /selectItem/);
  assert.equal(/addEventListener\('touch/.test(js), false);
  assert.match(css, /touch-action:\s*none/);
  assert.match(css, /html\[data-night="on"\] \.encounter-progress-fill/);
  assert.match(html, /id="encounter-canvas"/);
  assert.match(html, /id="encounter-prev"/);
  assert.match(html, /id="encounter-next"/);
  assert.match(html, /id="encounter-play"/);
  assert.match(html, /encounter-math\.js\?v=/);
  assert.match(html, /encounter\.js\?v=/);
  assert.match(html, /encounter\.css\?v=/);
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  for (const asset of ['/encounter.js', '/encounter-math.js', '/encounter.css']) {
    assert.match(worker, new RegExp(asset.replace('/', '\\/')));
  }
  assert.match(bodies, /OrbitlyEncounter\.setApproaches/);
  assert.match(bodies, /small-body-select/);
  assert.match(bodies, /OrbitlyEncounter\.focus\(\s*index,\s*\{\s*pause:\s*true\s*\}\s*\)/);

  for (const file of ['encounter.js', 'encounter-math.js', 'encounter.css']) {
    const text = read(file);
    assert.equal(/moonphase/i.test(text), false, file);
    assert.equal(/real-time|realtime/i.test(text), false, file);
  }
});

test('encounter strings exist in every language without banned claims', () => {
  for (const lang of LANGS) {
    const I18n = loadI18n(lang);
    I18n.setLang(lang);
    for (const key of KEYS) {
      const value = I18n.t(key, 1, 2);
      assert.equal(value === key, false, lang + ' ' + key);
      assert.equal(/real-time|realtime|moonphase/i.test(value), false, value);
    }
    assert.match(I18n.t('enc_index', 1, 4), /1/);
    assert.match(I18n.t('enc_progress', 2, 5), /2/);
  }
});

function classTokens(el) {
  return String(el.className || '').split(/\s+/).filter(Boolean);
}

function bootEncounterPage() {
  const ids = new Map();
  const queue = [];
  let nextFrame = 1;
  let clock = 0;
  const listeners = {};

  function walk(node, visit) {
    const kids = node._children || [];
    for (const child of kids) {
      if (!child || child.nodeType === 3) continue;
      visit(child);
      walk(child, visit);
    }
  }

  function matches(el, sel) {
    if (sel.charAt(0) === '.') return classTokens(el).includes(sel.slice(1));
    if (sel.charAt(0) === '#') return el.id === sel.slice(1);
    return String(el.tagName || '').toLowerCase() === sel.toLowerCase();
  }

  function queryAll(root, selector) {
    let nodes = [root];
    for (const part of selector.trim().split(/\s+/)) {
      const next = [];
      for (const node of nodes) {
        walk(node, (el) => {
          if (matches(el, part)) next.push(el);
        });
      }
      nodes = next;
    }
    return nodes;
  }

  function createElement(tag) {
    const el = {
      nodeType: 1,
      tagName: String(tag).toUpperCase(),
      id: '',
      className: '',
      hidden: false,
      disabled: false,
      style: {},
      parentNode: null,
      clientWidth: 0,
      clientHeight: 0,
      width: 0,
      height: 0,
      _children: [],
      _attrs: {},
      _on: {},
      _text: ''
    };
    Object.defineProperty(el, 'childNodes', { get() { return el._children; } });
    Object.defineProperty(el, 'textContent', {
      get() {
        if (el._children.length) return el._children.map((child) => child.textContent || '').join('');
        return el._text || '';
      },
      set(value) {
        el._text = value == null ? '' : String(value);
        el._children = [];
      }
    });
    el.classList = {
      contains(name) { return classTokens(el).includes(name); },
      toggle(name, force) {
        const has = classTokens(el).includes(name);
        const on = force === undefined ? !has : !!force;
        const tokens = classTokens(el).filter((token) => token !== name);
        if (on) tokens.push(name);
        el.className = tokens.join(' ');
        return on;
      },
      add(name) { this.toggle(name, true); },
      remove(name) { this.toggle(name, false); }
    };
    el.setAttribute = (key, value) => {
      el._attrs[key] = String(value);
      if (key === 'id') {
        if (el.id && ids.get(el.id) === el) ids.delete(el.id);
        el.id = String(value);
        ids.set(el.id, el);
      }
    };
    el.getAttribute = (key) => (Object.prototype.hasOwnProperty.call(el._attrs, key) ? el._attrs[key] : null);
    el.removeAttribute = (key) => { delete el._attrs[key]; };
    el.addEventListener = (type, fn) => {
      (el._on[type] || (el._on[type] = [])).push(fn);
    };
    el.appendChild = (child) => {
      if (child && typeof child === 'object') child.parentNode = el;
      el._children.push(child);
      return child;
    };
    el.querySelector = (sel) => queryAll(el, sel)[0] || null;
    el.querySelectorAll = (sel) => queryAll(el, sel);
    el.getBoundingClientRect = () => ({
      x: 8, y: 8, top: 8, left: 8, bottom: 420, right: 360, width: 352, height: 412
    });
    el.click = () => {
      for (const fn of el._on.click || []) {
        fn({ type: 'click', currentTarget: el, target: el, preventDefault() {}, stopPropagation() {} });
      }
    };
    return el;
  }

  const document = {
    readyState: 'complete',
    hidden: false,
    _children: [],
    createElement,
    createTextNode(text) {
      return { nodeType: 3, textContent: text == null ? '' : String(text), parentNode: null };
    },
    getElementById(id) { return ids.get(id) || null; },
    addEventListener(type, fn) {
      (listeners[type] || (listeners[type] = [])).push(fn);
    },
    querySelectorAll(sel) { return queryAll(document, sel); }
  };
  const html = createElement('html');
  const body = createElement('body');
  html.appendChild(body);
  document._children = [html];
  document.documentElement = html;
  document.body = body;

  function mount(parent, tag, id) {
    const el = createElement(tag);
    if (id) el.setAttribute('id', id);
    parent.appendChild(el);
    return el;
  }

  const card = mount(body, 'section', 'card-asteroids');
  card.hidden = true;
  const encounter = mount(card, 'div', 'encounter');
  encounter.hidden = true;
  const stage = mount(encounter, 'div');
  stage.clientWidth = 0;
  stage.clientHeight = 0;
  mount(stage, 'canvas', 'encounter-canvas');
  mount(encounter, 'p', 'encounter-name');
  mount(encounter, 'dd', 'encounter-when');
  mount(encounter, 'dd', 'encounter-miss');
  mount(encounter, 'dd', 'encounter-speed');
  mount(encounter, 'dd', 'encounter-size');
  mount(encounter, 'dd', 'encounter-passage');
  mount(encounter, 'p', 'encounter-index');
  const controls = mount(encounter, 'div');
  mount(controls, 'button', 'encounter-prev');
  const play = mount(controls, 'button', 'encounter-play');
  play.textContent = 'Pause';
  play.setAttribute('aria-pressed', 'true');
  mount(controls, 'button', 'encounter-next');
  mount(encounter, 'span', 'encounter-progress-fill');
  mount(card, 'ul', 'asteroid-list');
  mount(card, 'p', 'asteroid-updated');

  const context = {
    console,
    Math,
    Date,
    Number,
    Object,
    Array,
    Map,
    Intl,
    isFinite,
    document,
    navigator: { language: 'en', languages: ['en'] },
    localStorage: { getItem() { return null; }, setItem() {} },
    innerWidth: 1280,
    innerHeight: 800,
    devicePixelRatio: 1,
    setInterval() { return 1; },
    clearInterval() {},
    requestAnimationFrame(fn) {
      const id = nextFrame++;
      queue.push({ id, fn });
      return id;
    },
    cancelAnimationFrame(id) {
      const at = queue.findIndex((job) => job.id === id);
      if (at >= 0) queue.splice(at, 1);
    },
    addEventListener() {},
    performance: { now() { return clock; } }
  };
  context.window = context;
  context.globalThis = context;
  context.OrbitlyFeeds = {
    poll(url, opts) {
      if (String(url).indexOf('asteroids') < 0) return;
      const base = Date.now();
      opts.onData({
        fetchedAt: base,
        data: {
          approaches: [
            { name: '2026 AA', time: new Date(base + 86400000).toISOString(), distanceLd: 3.2, speedKmS: 9.5, sizeMinKm: 0.03, sizeMaxKm: 0.08 },
            { name: '2026 BB', time: new Date(base + 2 * 86400000).toISOString(), distanceLd: 0.42, speedKmS: 14.2, sizeMinKm: 0.12, sizeMaxKm: 0.2 },
            { name: '2026 CC', time: new Date(base + 3 * 86400000).toISOString(), distanceLd: 8.1, speedKmS: 6.4, sizeMinKm: 0.01, sizeMaxKm: 0.04 }
          ]
        }
      });
    },
    updatedAgo() { return ''; }
  };
  vm.createContext(context);
  for (const file of ['i18n.js', 'encounter-math.js', 'encounter.js', 'small-bodies.js']) {
    vm.runInContext(read(file), context, { filename: file });
  }

  function runFrames(ms) {
    const start = clock;
    let guard = 0;
    while (queue.length && clock - start < ms && guard < 20000) {
      const job = queue.shift();
      job.fn(clock);
      clock += 20;
      guard++;
    }
  }

  return {
    document,
    view: context.OrbitlyEncounter,
    runFrames,
    name() { return document.getElementById('encounter-name').textContent; },
    play() { return document.getElementById('encounter-play'); },
    rows() { return document.querySelectorAll('#asteroid-list .small-body-select'); }
  };
}

test('clicking a close-approach row selects it and pauses cycling until play', () => {
  const page = bootEncounterPage();
  const view = page.view;
  const play = page.play();
  assert.equal(view.getState().count, 3);
  assert.equal(view.getState().index, 0);
  assert.equal(view.getState().paused, false);
  assert.equal(page.name(), '2026 AA');
  assert.equal(play.textContent, 'Pause');
  assert.equal(play.getAttribute('aria-pressed'), 'true');

  page.runFrames(8000);
  assert.equal(view.getState().index, 1, 'elapsed ' + view.getState().cycleElapsed);
  assert.equal(view.getState().paused, false);
  assert.equal(page.name(), '2026 BB');

  page.document.getElementById('encounter-next').click();
  assert.equal(view.getState().index, 2);
  assert.equal(view.getState().paused, false);
  assert.equal(page.name(), '2026 CC');
  assert.equal(play.textContent, 'Pause');
  assert.equal(play.getAttribute('aria-pressed'), 'true');

  const picks = page.rows();
  assert.equal(picks.length, 3);
  picks[0].click();

  function assertLocked(index, objectName) {
    const state = view.getState();
    assert.equal(state.index, index);
    assert.equal(state.paused, true);
    assert.equal(state.cycleElapsed, 0);
    assert.equal(page.name(), objectName);
    const rows = page.document.querySelectorAll('#asteroid-list .small-body-row');
    assert.equal(rows.length, 3);
    rows.forEach((row, i) => {
      assert.equal(row.classList.contains('is-active'), i === index);
      assert.equal(row.querySelector('.small-body-select').getAttribute('aria-current'), i === index ? 'true' : null);
    });
    assert.equal(play.textContent, 'Play');
    assert.equal(play.getAttribute('aria-pressed'), 'false');
  }

  assertLocked(0, '2026 AA');
  page.runFrames(8000);
  assertLocked(0, '2026 AA');

  page.document.getElementById('encounter-next').click();
  assertLocked(1, '2026 BB');
  page.runFrames(8000);
  assertLocked(1, '2026 BB');

  play.click();
  assert.equal(view.getState().paused, false);
  assert.equal(view.getState().index, 1);
  assert.equal(play.textContent, 'Pause');
  assert.equal(play.getAttribute('aria-pressed'), 'true');
  page.runFrames(8000);
  assert.equal(view.getState().index, 2);
  assert.equal(view.getState().paused, false);
  assert.equal(page.name(), '2026 CC');
  assert.equal(play.textContent, 'Pause');
  assert.equal(play.getAttribute('aria-pressed'), 'true');
});
