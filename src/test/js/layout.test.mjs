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
      querySelectorAll() { return []; }
    }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('i18n.js', root), 'utf8'), context);
  return context.I18n;
}

function loadLayout() {
  const context = { console };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('layout.js', root), 'utf8'), context);
  return context.OrbitlyLayout;
}

const Layout = loadLayout();

function plain(value) {
  return JSON.parse(JSON.stringify(value));
}
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];
const KEYS = [
  'layout_drag',
  'layout_empty',
  'layout_empty_hint',
  'layout_hide_card',
  'layout_hint',
  'layout_move_down_card',
  'layout_move_up_card',
  'layout_open_settings',
  'layout_reset',
  'layout_show_card',
  'layout_title'
];

function dashboardCardIds(html) {
  const main = html.slice(html.indexOf('<main'), html.indexOf('</main>'));
  return [...main.matchAll(/<section class="card[^"]*" id="([^"]+)"/g)].map((m) => m[1]);
}

test('radiant sky is the second card by default, and a saved order is kept', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const ids = dashboardCardIds(html);
  assert.equal(ids[0], 'card-moon');
  assert.equal(ids[1], 'card-radiant');

  const fresh = plain(Layout.normalize(null, ids));
  assert.deepEqual(fresh.order.slice(0, 2), ['card-moon', 'card-radiant']);
  assert.deepEqual(fresh.hidden, []);

  const saved = {
    v: 1,
    order: ['card-moon', 'card-tides', 'card-tonight', 'card-radiant'],
    hidden: ['card-tonight']
  };
  const kept = plain(Layout.normalize(saved, ids));
  assert.deepEqual(kept.order.slice(0, 4), saved.order);
  assert.deepEqual(kept.hidden, ['card-tonight']);
  assert.equal(kept.order.includes('card-radiant'), true);
  assert.ok(kept.order.indexOf('card-radiant') > 1);

  const src = fs.readFileSync(new URL('layout.js', root), 'utf8');
  assert.match(src, /defaults = cardElements\(\)\.map\(function \(card\) \{ return card\.id; \}\)/);
  assert.match(src, /state = normalize\(null, defaults\.slice\(\)\)/);
  assert.match(src, /state = normalize\(readStorage\(storage\(\)\), defaults\)/);
});

test('new cards are appended and shown when missing from a saved order', () => {
  const saved = { v: 1, order: ['card-moon', 'card-earth'], hidden: ['card-earth', 'card-passes'] };
  const next = plain(Layout.normalize(saved, ['card-moon', 'card-tonight', 'card-earth', 'card-passes']));
  assert.deepEqual(next.order, ['card-moon', 'card-earth', 'card-tonight', 'card-passes']);
  assert.deepEqual(next.hidden, ['card-earth']);
});

test('unknown, duplicate and corrupt records fall back cleanly', () => {
  assert.equal(Layout.parseStored(''), null);
  assert.equal(Layout.parseStored('{'), null);
  assert.equal(Layout.parseStored('[]'), null);
  assert.equal(Layout.parseStored(JSON.stringify({ v: 2, order: [], hidden: [] })), null);
  assert.equal(Layout.parseStored(JSON.stringify({ v: 1, order: 'moon', hidden: [] })), null);
  assert.deepEqual(
    plain(Layout.normalize({ v: 1, order: ['card-moon', 'gone', 'card-moon', 'card-earth'], hidden: ['gone'] }, ['card-earth', 'card-moon'])),
    { v: 1, order: ['card-moon', 'card-earth'], hidden: [] }
  );
  assert.deepEqual(
    plain(Layout.normalize(null, ['card-moon', 'swx'])),
    { v: 1, order: ['card-moon', 'swx'], hidden: [] }
  );

  const throwing = {
    getItem() { throw new Error('blocked'); },
    setItem() { throw new Error('blocked'); },
    removeItem() { throw new Error('blocked'); }
  };
  assert.equal(Layout.readStorage(throwing), null);
  assert.equal(Layout.readStorage(null), null);
  assert.equal(Layout.writeStorage(throwing, { order: ['a'], hidden: [] }), false);
  assert.equal(Layout.removeStorage(throwing), false);

  const mem = {
    value: null,
    getItem() { return this.value; },
    setItem(key, value) { this.value = value; this.key = key; },
    removeItem() { this.value = null; }
  };
  assert.equal(Layout.writeStorage(mem, { order: ['card-moon'], hidden: ['card-earth'] }), true);
  assert.equal(mem.key, 'orbitly.card-layout');
  assert.deepEqual(plain(Layout.readStorage(mem)), { v: 1, order: ['card-moon'], hidden: ['card-earth'] });
  assert.equal(Layout.removeStorage(mem), true);
  assert.equal(Layout.readStorage(mem), null);
});

test('move and drop keep every other card and do not mutate the source', () => {
  const order = ['card-moon', 'card-tonight', 'card-earth'];
  assert.deepEqual(Layout.move(order, 'card-tonight', -1), ['card-tonight', 'card-moon', 'card-earth']);
  assert.deepEqual(Layout.move(order, 'card-moon', -1), order);
  assert.deepEqual(Layout.move(order, 'card-earth', 1), order);
  assert.deepEqual(order, ['card-moon', 'card-tonight', 'card-earth']);
  assert.deepEqual(
    Layout.dropBefore(order, 'card-earth', 'card-moon'),
    ['card-earth', 'card-moon', 'card-tonight']
  );
  assert.deepEqual(Layout.dropBefore(order, 'card-moon', null), ['card-tonight', 'card-earth', 'card-moon']);
  assert.deepEqual(Layout.withHidden(['card-earth'], 'card-moon', true), ['card-earth', 'card-moon']);
  assert.deepEqual(Layout.withHidden(['card-moon', 'card-earth'], 'card-moon', false), ['card-earth']);
  assert.deepEqual(order, ['card-moon', 'card-tonight', 'card-earth']);
});

test('the hole stays put over the placeholder and only moves after a rested entry', () => {
  const hole = { left: 0, top: 0, right: 220, bottom: 140 };
  const card = { id: 'card-earth', left: 240, top: 0, right: 460, bottom: 160 };
  assert.equal(Layout.dragTarget(40, 40, hole, [card]), null);
  assert.equal(Layout.dragTarget(250, 80, hole, [card]), null);
  assert.equal(Layout.dragTarget(320, 80, hole, [card]), 'card-earth');

  const base = {
    now: 1000,
    settleUntil: 0,
    moved: true,
    x: 320,
    y: 80,
    placeholder: hole,
    cards: [card],
    hoverId: null,
    hoverSince: 0,
    lastTargetId: null,
    away: true
  };
  const waiting = Layout.dragIntent(base);
  assert.equal(waiting.action, 'wait');
  assert.equal(waiting.hoverId, 'card-earth');

  const resting = Layout.dragIntent(Object.assign({}, base, {
    now: base.now + Layout.DRAG_DWELL_MS,
    hoverId: 'card-earth',
    hoverSince: base.now
  }));
  assert.equal(resting.action, 'move');
  assert.equal(resting.id, 'card-earth');

  const settled = Layout.dragIntent(Object.assign({}, base, {
    now: 100,
    settleUntil: 100 + Layout.DRAG_SETTLE_MS,
    hoverId: 'card-earth',
    hoverSince: 0
  }));
  assert.equal(settled.action, 'stay');

  const still = Layout.dragIntent(Object.assign({}, base, { moved: false }));
  assert.equal(still.action, 'stay');

  const heldStill = Layout.dragIntent(Object.assign({}, base, {
    now: base.now + Layout.DRAG_DWELL_MS,
    hoverId: 'card-earth',
    hoverSince: base.now,
    moved: false
  }));
  assert.equal(heldStill.action, 'stay');

  const left = Layout.dragIntent(Object.assign({}, base, { x: 40, y: 40, away: false }));
  assert.equal(left.away, true);
  const again = Layout.dragIntent(Object.assign({}, base, {
    now: base.now + Layout.DRAG_DWELL_MS,
    hoverId: 'card-earth',
    hoverSince: base.now,
    lastTargetId: 'card-earth',
    away: true
  }));
  assert.equal(again.action, 'move');
});

test('a drop replaces the hole instead of choosing another slot', () => {
  const src = fs.readFileSync(new URL('layout.js', root), 'utf8');
  assert.equal(src.includes('placeholder.replaceWith(card)'), true);
  assert.equal(src.includes('beforeIdFromPlaceholder'), false);
  assert.equal(src.includes('flattenBand();'), true);
});

test('layout copy is translated and the page wires the controls', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  const src = fs.readFileSync(new URL('layout.js', root), 'utf8');
  assert.match(html, /id="layout-setting"/);
  assert.match(html, /id="layout-list"/);
  assert.match(html, /id="layout-reset"/);
  assert.match(html, /layout\.js\?v=/);
  assert.match(html, /id="swx"/);
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.equal(worker.includes("'/layout.js'"), true);
  assert.equal(/real-?time|moonphase/i.test(src), false);

  const bundles = Object.fromEntries(LANGS.map((lang) => [lang, loadI18n(lang)]));
  for (const key of KEYS) {
    for (const lang of LANGS) {
      const value = bundles[lang].t(key, 'Moon');
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|moonphase/i.test(value), false, lang + ' ' + key + ' ' + value);
      if (key.endsWith('_card')) assert.equal(value.includes('Moon'), true, lang + ' ' + value);
    }
  }
  assert.equal(bundles.en.t('layout_title'), 'Dashboard layout');
  assert.equal(bundles.en.t('layout_reset'), 'Reset layout');
  assert.equal(bundles.en.t('layout_show_card', 'Moon'), 'Show Moon');
  assert.equal(bundles.de.t('layout_drag'), 'Ziehen zum Sortieren');
  assert.equal(bundles.fr.t('layout_open_settings'), 'Ouvrir les réglages');
  assert.equal(bundles.es.t('layout_empty'), 'Todas las tarjetas están ocultas.');
  assert.equal(bundles.pt.t('layout_move_down_card', 'Lua'), 'Mover Lua para baixo');
});
