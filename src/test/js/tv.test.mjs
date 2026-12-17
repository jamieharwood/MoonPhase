import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const root = new URL('../../main/resources/static/', import.meta.url);
const compact = require('../../main/resources/static/compact-cards.js');
const Tv = require('../../main/resources/static/tv.js');

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

const tvSource = read('tv.js');
const tvHtml = read('tv.html');
const tvCss = read('tv.css');
const index = read('index.html');
const worker = read('service-worker.js');

test('ordinary visits do not turn TV mode on', () => {
  assert.equal(Tv.tvWanted({ search: '', userAgent: 'Mozilla/5.0', session: null }), false);
  assert.equal(Tv.tvWanted({ search: '?tv=10', userAgent: '', session: '' }), false);
  assert.equal(Tv.tvWanted({ search: '?tv=12&x=1', userAgent: 'Orbitly', session: '0' }), false);
  assert.equal(Tv.tvWanted({ search: '', userAgent: 'orbitlytv', session: null }), false);
});

test('?tv=1, an OrbitlyTV user agent, or the session flag turns TV mode on', () => {
  assert.equal(Tv.tvWanted({ search: '?tv=1', userAgent: '', session: null }), true);
  assert.equal(Tv.tvWanted({ search: '?lang=en&tv=1', userAgent: '', session: null }), true);
  assert.equal(Tv.tvWanted({ search: '?tv=1&from=wrapper', userAgent: '', session: null }), true);
  assert.equal(Tv.tvWanted({
    search: '',
    userAgent: 'Mozilla/5.0 (Linux; Android 11; AFTKRT) AppleWebKit/537.36 OrbitlyTV/1.0',
    session: null
  }), true);
  assert.equal(Tv.tvWanted({ search: '', userAgent: 'Mozilla/5.0', session: '1' }), true);
});

test('TV mode rotates the compact card order, all 17 cards', () => {
  const order = Tv.cardOrder();
  assert.equal(order.length, 17);
  assert.deepEqual(order, compact.ORDER.map((row) => row[1]));
  assert.deepEqual(Tv.upcoming(order.length, 0, 4), [1, 2, 3, 4]);
  assert.deepEqual(Tv.upcoming(order.length, 15, 4), [16, 0, 1, 2]);
});

test('a card rotates every 15 seconds and wraps', () => {
  let state = Tv.create(17, 0);
  assert.equal(Tv.apply(state, 'tick', 14999).index, 0);
  state = Tv.apply(state, 'tick', 15000);
  assert.equal(state.index, 1);
  assert.equal(state.rotateAt, 30000);
  state = Tv.create(17, 0);
  for (let i = 0; i < 16; i++) state = Tv.apply(state, 'tick', state.rotateAt);
  assert.equal(state.index, 16);
  state = Tv.apply(state, 'tick', state.rotateAt);
  assert.equal(state.index, 0);
});

test('left and right step cards and hold auto-rotation for 60 seconds', () => {
  let state = Tv.handle(Tv.create(17, 1000), 39, 1000);
  assert.equal(state.index, 1);
  assert.equal(state.holdUntil, 61000);
  assert.equal(Tv.apply(state, 'tick', 60999).index, 1);
  state = Tv.apply(state, 'tick', 61000);
  assert.equal(state.index, 2);

  state = Tv.handle(Tv.create(17, 0), 37, 0);
  assert.equal(state.index, 16);
  assert.equal(state.holdUntil, 60000);
});

test('play/pause and space pause and resume rotation', () => {
  let state = Tv.handle(Tv.create(5, 0), 179, 0);
  assert.equal(state.paused, true);
  state = Tv.apply(state, 'tick', 100000);
  assert.equal(state.index, 0);
  state = Tv.handle(state, 32, 5000);
  assert.equal(state.paused, false);
  assert.equal(state.holdUntil, 0);
  assert.equal(state.rotateAt, 20000);

  state = Tv.handle(Tv.create(5, 0), 37, 0);
  assert.equal(state.holdUntil, 60000);
  state = Tv.handle(state, 179, 1000);
  assert.equal(state.paused, false);
  assert.equal(state.holdUntil, 0);
  assert.equal(state.index, 4);
});

test('up and down move focus between the main card and the controls', () => {
  let state = Tv.create(4, 0);
  assert.equal(state.focus, 'stage');
  state = Tv.handle(state, 40, 0);
  assert.equal(state.focus, 'pause');
  state = Tv.handle(state, 40, 0);
  assert.equal(state.focus, 'pause');
  state = Tv.handle(state, 38, 0);
  assert.equal(state.focus, 'stage');
  state = Tv.handle(state, 38, 0);
  assert.equal(state.focus, 'stage');
});

test('enter toggles the detail view and rotation waits while it is open', () => {
  let state = Tv.handle(Tv.create(4, 0), 13, 0);
  assert.equal(state.detail, true);
  assert.equal(state.prompt, false);
  state = Tv.apply(state, 'tick', 999999);
  assert.equal(state.index, 0);
  state = Tv.handle(state, 39, 999999);
  assert.equal(state.index, 1);
  assert.equal(state.detail, true);
  state = Tv.handle(state, 13, 999999);
  assert.equal(state.detail, false);
  assert.ok(state.rotateAt >= 999999 + 15000);
});

test('back closes detail first, then asks before exit', () => {
  let state = Tv.handle(Tv.create(4, 0), 13, 0);
  state = Tv.handle(state, 4, 0);
  assert.equal(state.detail, false);
  assert.equal(state.prompt, false);

  state = Tv.handle(state, 4, 0);
  assert.equal(state.prompt, true);
  assert.equal(state.focus, 'stay');
  assert.equal(state.exit, false);

  state = Tv.handle(state, 27, 0);
  assert.equal(state.prompt, false);
  assert.equal(state.focus, 'stage');

  state = Tv.handle(state, 8, 0);
  assert.equal(state.prompt, true);
  state = Tv.handle(state, 13, 0);
  assert.equal(state.prompt, false);
  assert.equal(state.exit, false);
});

test('arrows move between Stay and Exit and do not change the card', () => {
  let state = Tv.handle(Tv.create(17, 0), 4, 0);
  state = Tv.handle(state, 39, 0);
  assert.equal(state.focus, 'leave');
  assert.equal(state.index, 0);
  state = Tv.handle(state, 37, 0);
  assert.equal(state.focus, 'stay');
  state = Tv.handle(state, 40, 0);
  assert.equal(state.focus, 'leave');
  state = Tv.handle(state, 38, 0);
  assert.equal(state.focus, 'stay');
  state = Tv.handle(state, 13, 0);
  assert.equal(state.exit, false);
  state = Tv.handle(Tv.handle(Tv.create(17, 0), 4, 0), 39, 0);
  state = Tv.handle(state, 13, 0);
  assert.equal(state.exit, true);
  assert.equal(state.prompt, true);
});

test('the Fire TV key codes map to those actions', () => {
  assert.equal(Tv.keyAction(37), 'left');
  assert.equal(Tv.keyAction(39), 'right');
  assert.equal(Tv.keyAction(38), 'up');
  assert.equal(Tv.keyAction(40), 'down');
  assert.equal(Tv.keyAction(13), 'enter');
  assert.equal(Tv.keyAction(23), 'enter');
  assert.equal(Tv.keyAction(4), 'back');
  assert.equal(Tv.keyAction(179), 'pause');
  assert.equal(Tv.keyAction(32), 'pause');
  assert.equal(Tv.keyAction({ keyCode: 39 }), 'right');
  assert.equal(Tv.keyAction({ key: 'Escape' }), 'back');
  assert.equal(Tv.keyAction({ key: 'Backspace' }), 'back');
  assert.equal(Tv.keyAction(0), '');
});

test('confirming exit calls the wrapper bridge and does nothing without it', () => {
  let calls = 0;
  assert.equal(Tv.confirmExit({ exit() { calls += 1; } }), true);
  assert.equal(calls, 1);
  assert.equal(Tv.confirmExit({}), false);
  assert.equal(Tv.confirmExit(null), false);
  assert.equal(Tv.confirmExit({ exit: true }), false);
  assert.match(tvSource, /keepAwake\s*=\s*true/);
  assert.doesNotMatch(tvSource, /OrbitlyTV\.exit\s*=/);
  assert.doesNotMatch(tvSource, /\.exit\s*=\s*function/);
});

test('a failed refresh waits on Retry-After, then backs off', () => {
  assert.equal(Tv.retryDelayMs(0, '2', 0), 2000);
  const later = Date.parse('2026-12-17T12:00:10Z');
  const now = Date.parse('2026-12-17T12:00:00Z');
  assert.equal(Tv.retryDelayMs(3, 'Wed, 17 Dec 2026 12:00:10 GMT', now), later - now);
  assert.equal(Tv.retryDelayMs(0, null, 0), 1000);
  assert.equal(Tv.retryDelayMs(3, '', 0), 8000);
  assert.equal(Tv.retryDelayMs(10, null, 0), 30000);
  assert.equal(Tv.retryDelayMs(0, '600', 0), 120000);

  assert.deepEqual(Tv.scheduleAfter({ ok: true }, 5000), { attempt: 0, delay: 60000 });
  assert.deepEqual(Tv.scheduleAfter({ ok: false, attempt: 0, retryAfter: '10' }, 5000), { attempt: 1, delay: 10000 });
  assert.deepEqual(Tv.scheduleAfter({ ok: false, attempt: 2, retryAfter: null }, 5000), { attempt: 3, delay: 4000 });
  assert.deepEqual(Tv.scheduleAfter({ ok: false, attempt: 0, retryAfter: '0' }, 5000), { attempt: 1, delay: 1000 });
});

test('TV mode fetches the bulk micro-card list and not one request per card', () => {
  const urls = tvSource.match(/['"]\/api\/[^'"]+['"]/g);
  assert.deepEqual(urls, ["'/api/micro-cards'"]);
  assert.doesNotMatch(tvSource, /setAttribute\(['"]live['"]/);
  assert.doesNotMatch(tvSource, /data-dashboard/);
});

test('the dashboard redirects into TV mode only after the session, query or wrapper check', () => {
  assert.match(index, /orbitly\.tv/);
  assert.match(index, /OrbitlyTV/);
  assert.match(index, /tv=1/);
  assert.match(index, /if\s*\(\s*!on\s*\)\s*return/);
  assert.match(index, /location\.replace\(['"]\/tv\.html['"]\)/);
  assert.doesNotMatch(index, /id=["']tv["']/);
  assert.doesNotMatch(index, /tv\.css/);
  assert.doesNotMatch(index, /tv\.js/);
});

test('TV mode stays out of the service worker precache', () => {
  assert.match(worker, /var CACHE = 'orbitly-v68';/);
  const list = worker.match(/var PRECACHE = \[([\s\S]*?)\];/);
  const cached = [...list[1].matchAll(/'([^']+)'/g)].map((match) => match[1]);
  assert.equal(cached.includes('/tv.html'), false);
  assert.equal(cached.includes('/tv.js'), false);
  assert.equal(cached.includes('/tv.css'), false);
  assert.doesNotMatch(tvHtml, /serviceWorker/);
  assert.match(tvCss, /padding:\s*5%/);
  assert.match(tvCss, /cursor:\s*none/);
});

test('new TV copy is translated and does not claim real-time or a local sunrise', () => {
  const keys = ['tv_almost', 'tv_exit_title', 'tv_exit_stay', 'tv_exit_leave', 'tv_pause', 'tv_resume', 'tv_upcoming', 'tv_stage'];
  const context = {
    console,
    navigator: { language: 'en', languages: ['en'] },
    localStorage: { getItem() { return 'en'; }, setItem() {} },
    document: { documentElement: { lang: 'en' }, querySelectorAll() { return []; } }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  const bundles = {};
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    context.localStorage = { getItem() { return lang; }, setItem() {} };
    context.navigator = { language: lang, languages: [lang] };
    vm.runInContext(read('i18n.js'), context);
    bundles[lang] = context.I18n;
  }
  assert.equal(bundles.en.t('tv_almost'), 'almost live');
  assert.equal(bundles.en.t('tv_exit_title'), 'Exit Orbitly?');
  assert.equal(bundles.de.t('tv_almost'), 'fast live');
  assert.equal(bundles.es.t('tv_almost'), 'casi en directo');
  assert.equal(bundles.fr.t('tv_almost'), 'presque en direct');
  assert.equal(bundles.pt.t('tv_almost'), 'quase ao vivo');
  for (const key of keys) {
    for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
      const value = bundles[lang].t(key);
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|live data|sunrise|sunset|moonphase/i.test(value), false, lang + ' ' + value);
    }
  }
  for (const file of [tvSource, tvHtml, tvCss]) {
    assert.equal(/real-?time|live data|sunrise|sunset/i.test(file), false);
    assert.match(file, /Orbitly/);
  }
});
