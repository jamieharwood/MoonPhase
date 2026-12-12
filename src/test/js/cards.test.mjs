import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);

function loadI18n(lang) {
  const context = {
    console,
    navigator: { language: lang, languages: [lang] },
    localStorage: {
      getItem() { return lang; },
      setItem() {}
    },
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

function loadCards() {
  const context = { console };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('cards.js', root), 'utf8'), context);
  return context.OrbitlyCards;
}

const Cards = loadCards();
const LANGS = ['en', 'de', 'es', 'fr', 'pt'];

test('escape closes attribution before restoring a maximized card', () => {
  assert.equal(Cards.escapeTarget({ attribution: true, card: true }), 'attribution');
  assert.equal(Cards.escapeTarget({ attribution: false, card: true }), 'card');
  assert.equal(Cards.escapeTarget({}), '');
  const src = fs.readFileSync(new URL('cards.js', root), 'utf8');
  assert.match(src, /escapeTarget\(\{ attribution: !!attributionCard, card: !!current \}\)/);
  assert.match(src, /addEventListener\('keydown', onKey, true\)/);
});

test('feed urls map onto the card that shows them', () => {
  assert.equal(Cards.feedCard('/api/space-weather'), 'swx');
  assert.equal(Cards.feedCard('/api/aurora/oval'), 'swx');
  assert.equal(Cards.feedCard('/api/solar-activity'), 'solar-activity');
  assert.equal(Cards.feedCard('/api/launches?limit=8'), 'card-launches');
  assert.equal(Cards.feedCard('/api/satellites/elements?ids=25544,48274,20580'), 'card-passes');
  assert.equal(Cards.feedCard('/api/asteroids?max=8'), 'card-asteroids');
  assert.equal(Cards.feedCard('/api/comets'), 'card-comets');
  assert.equal(Cards.feedCard('/api/tides'), 'card-tides');
  assert.equal(Cards.feedCard('/api/meteor-showers'), 'card-radiant');
});

test('every dashboard card has sources, https links, and translations', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const ids = [...html.matchAll(/<section[^>]*\bid="(card-[^"]+|solar-activity)"/g)].map((m) => m[1]);
  assert.ok(ids.includes('card-passes'));
  assert.ok(ids.includes('card-moon'));
  assert.ok(ids.includes('solar-activity'));
  assert.match(html, /class="card swx-card"/);
  assert.match(html, /class="passes-body"/);
  assert.match(html, /cards\.js\?v=/);
  for (const id of ids) assert.ok(Cards.cardIds().includes(id), id);
  assert.ok(Cards.cardIds().includes('swx'));

  const keys = new Set(Cards.chromeKeys());
  for (const id of Cards.cardIds()) {
    for (const live of [{}, { donki: true }, { donki: false }]) {
      const sources = Cards.sourcesFor(id, live);
      assert.ok(sources.length > 0, id);
      for (const source of sources) {
        assert.equal(typeof source.label, 'string');
        assert.equal(typeof source.text, 'string');
        keys.add(source.text);
        if (source.href) {
          assert.equal(source.href.startsWith('https://'), true, source.href);
        }
      }
    }
  }

  const passes = [...Cards.sourcesFor('card-passes')].map((s) => s.label);
  assert.deepEqual(passes, ['CelesTrak', 'satellite.js', 'astronomy-engine', 'Natural Earth']);
  assert.equal(Cards.sourcesFor('solar-activity', { donki: true }).some((s) => s.text === 'src_solar_donki_on'), true);
  assert.equal(Cards.sourcesFor('solar-activity', { donki: false }).some((s) => s.text === 'src_solar_donki_off'), true);
  assert.equal(Cards.sourcesFor('solar-activity', {}).some((s) => s.text === 'src_solar_donki_unknown'), true);

  const bundles = Object.fromEntries(LANGS.map((lang) => [lang, loadI18n(lang)]));
  for (const key of keys) {
    for (const lang of LANGS) {
      const value = bundles[lang].t(key, 'SAMPLE');
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/real-?time|moonphase/i.test(value), false, lang + ' ' + key + ' ' + value);
    }
  }
  assert.equal(bundles.en.t('card_maximize'), 'Maximize');
  assert.equal(bundles.en.t('card_restore'), 'Restore');
  assert.equal(bundles.en.t('src_button'), 'Data source');
  assert.equal(bundles.en.t('src_title'), 'Data sources');
  assert.equal(bundles.en.t('src_close'), 'Close');
  assert.equal(bundles.de.t('card_maximize'), 'Maximieren');
  assert.equal(bundles.fr.t('src_close'), 'Fermer');
});

test('service worker precaches the card controls', () => {
  const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.equal(worker.includes("'/cards.js'"), true);
  assert.equal(worker.includes("'/meteor-showers.js'"), true);
  assert.equal(worker.includes("'/meteor-showers.css'"), true);
});

test('every card has a link name, and a hash finds its card', () => {
  const ids = Cards.cardIds();
  const hashes = new Set();
  for (const id of ids) {
    const hash = Cards.hashForCard(id);
    assert.match(hash, /^#[a-z][a-z-]*$/, id);
    assert.equal(hashes.has(hash), false, 'link name used twice: ' + hash);
    hashes.add(hash);
    assert.equal(Cards.cardForHash(hash), id, hash);
    assert.equal(Cards.cardForHash('#' + id), id, 'the element id works too: ' + id);
  }
  assert.equal(Cards.hashForCard('card-tides'), '#tides');
  assert.equal(Cards.hashForCard('card-passes'), '#overhead');
  assert.equal(Cards.hashForCard('swx'), '#space-weather');
  assert.equal(Cards.hashForCard('solar-activity'), '#solar-activity');
  assert.equal(Cards.cardForHash('#Tides'), 'card-tides');
  assert.equal(Cards.cardForHash('#%20tides'), 'card-tides');
  assert.equal(Cards.cardForHash(''), '');
  assert.equal(Cards.cardForHash('#'), '');
  assert.equal(Cards.cardForHash('#nope'), '');
  assert.equal(Cards.hashForCard('card-nope'), '');
});

test('every card section on the page is linkable', () => {
  const html = fs.readFileSync(new URL('index.html', root), 'utf8');
  const main = html.slice(html.indexOf('<main'), html.indexOf('</main>'));
  const ids = [...main.matchAll(/<section class="card[^"]*" id="([^"]+)"/g)].map((m) => m[1]);
  assert.ok(ids.length >= 15, 'found ' + ids.length + ' cards');
  for (const id of ids) assert.notEqual(Cards.hashForCard(id), '', id + ' has no link');
  const src = fs.readFileSync(new URL('cards.js', root), 'utf8');
  assert.match(src, /history\.replaceState/, 'links replace the history entry instead of adding one');
  assert.match(src, /tour-active/, 'tour steps do not write links');
});
