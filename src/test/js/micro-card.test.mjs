import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);
const source = fs.readFileSync(new URL('micro-card.js', root), 'utf8');
const devicesCss = fs.readFileSync(new URL('devices.css', root), 'utf8');
const dashboard = fs.readFileSync(new URL('index.html', root), 'utf8');
const app = fs.readFileSync(new URL('app.js', root), 'utf8');

function load() {
  const context = {
    console, Math, Date, Number, Object, Array, Intl, String, isFinite, requestAnimationFrame(fn) { fn(); },
    setInterval() { return 1; }, clearInterval() {}, setTimeout() { return 1; }, clearTimeout() {},
    fetch() { return Promise.resolve({ ok: false }); },
    Promise, setTimeout, clearTimeout, setInterval, clearInterval,
    document: {
      documentElement: { getAttribute() { return null; } },
      addEventListener() {}, removeEventListener() {},
      createElement() { return {}; }
    },
    customElements: { get() { return null; }, define() {} },
    HTMLElement: class {}
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(source, context);
  return context.OrbitlyMicroCard;
}

const Micro = load();

test('the day palette matches the mock-up colours', () => {
  const day = Micro.palette(false);
  assert.equal(day.bg, '#030a1a');
  assert.equal(day.accent, '#38d6ff');
  assert.equal(day.moon, '#f3e08a');
  assert.equal(day.amber, '#ffc857');
});

test('night mode drops the cyan and stays grey', () => {
  const night = Micro.palette(true);
  for (const [name, color] of Object.entries(night)) {
    assert.match(color, /^#[0-9a-f]{6}$/i, name);
    const r = parseInt(color.slice(1, 3), 16);
    const g = parseInt(color.slice(3, 5), 16);
    const b = parseInt(color.slice(5, 7), 16);
    assert.equal(r, g, name);
    assert.equal(g, b, name);
    assert.ok(r < 230, name);
  }
  assert.notEqual(night.bg, night.white);
});

test('the card face does not mention sunrise or sunset', () => {
  assert.doesNotMatch(source, /sunrise|sunset/i);
  assert.match(source, /addEventListener\('orbitly:night'/);
  assert.match(source, /customElements\.define\('orbitly-micro-card'/);
});

test('the compact strip stays off the dashboard until Compact is on', () => {
  // .compact-grid { display:grid } beats the user-agent [hidden] rule, so the
  // strip paints above the full cards while compactView() still has it hidden.
  assert.match(dashboard, /id="compact-grid" class="compact-grid" hidden/);
  assert.match(app, /grid\.hidden = false/);
  assert.match(app, /grid\.hidden = true/);
  assert.match(devicesCss, /\.compact-grid\s*\{[^}]*display:\s*grid/);
  assert.match(devicesCss, /\.compact-grid\[hidden\]\s*\{[^}]*display:\s*none/);
  assert.match(devicesCss, /html\[data-compact="on"\] main\.card-grid\s*\{[^}]*display:\s*none/);
});

test('one in-flight bulk load is shared, and Retry-After sets the wait', async () => {
  const slot = {};
  let calls = 0;
  const first = Micro.singleFlight(slot, () => {
    calls += 1;
    return Promise.resolve('ok');
  });
  const second = Micro.singleFlight(slot, () => {
    calls += 1;
    return Promise.resolve('again');
  });
  assert.equal(first, second);
  assert.equal(await first, 'ok');
  assert.equal(calls, 1);
  assert.equal(Micro.retryDelay({ headers: { get: () => '3' } }, 4), 3000);
  assert.equal(Micro.retryDelay(null, 0), 1000);
  assert.equal(Micro.retryDelay(null, 2), 4000);
  const face = fs.readFileSync(new URL('micro-card.js', root), 'utf8');
  assert.match(face, /fetchJson\('\/api\/micro-cards'\)/);
  assert.match(face, /this\._inflight\) return this\._inflight/);
  assert.match(face, /:host\(\[data-dashboard\]\) \.frame\{background:var\(--bg-card\)/);
  assert.match(face, /:host\(\[data-dashboard\]:hover\) \.frame\{background:var\(--bg-card-hover\)/);
  assert.doesNotMatch(face, /:host\(\[data-dashboard\]\).*display page/i);
});

test('a launch countdown uses hours and minutes', () => {
  const soon = new Date(Date.now() + 90 * 60000 + 30000).toISOString();
  assert.match(Micro.countdown(soon), /^\d+h \d{2}m$/);
  const past = new Date(Date.now() - 60000).toISOString();
  assert.equal(Micro.countdown(past), '0m');
});
