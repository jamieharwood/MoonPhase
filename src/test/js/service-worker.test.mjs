import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';

// The offline copy has to match the page: everything index.html loads is
// precached, and everything precached exists. Change the cache name
// (service-worker.js) whenever a static file changes so browsers refetch it;
// the other tests only check that a name is there, not which one.

const root = new URL('../../main/resources/static/', import.meta.url);
const worker = fs.readFileSync(new URL('service-worker.js', root), 'utf8');
const html = fs.readFileSync(new URL('index.html', root), 'utf8');

function precache() {
  const list = worker.match(/var PRECACHE = \[([\s\S]*?)\];/);
  assert.ok(list, 'PRECACHE list');
  return [...list[1].matchAll(/'([^']+)'/g)].map((m) => m[1]);
}

/** Local files index.html loads: scripts, stylesheets, icons and the manifest. */
function pageAssets() {
  const found = new Set();
  for (const m of html.matchAll(/(?:src|href)="([^"#]+)"/g)) {
    const url = m[1];
    if (/^[a-z]+:|^\/\//i.test(url) || url.startsWith('mailto:')) continue;
    const path = '/' + url.split('?')[0].replace(/^\//, '');
    if (/\.(js|css|json|png|svg|ico)$/.test(path)) found.add(path);
  }
  return [...found].sort();
}

test('the cache has a versioned name', () => {
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
});

test('everything the page loads is precached', () => {
  const cached = new Set(precache());
  const assets = pageAssets();
  assert.ok(assets.length >= 30, 'found ' + assets.length + ' page assets');
  const missing = assets.filter((path) => !cached.has(path));
  assert.deepEqual(missing, [], 'add these to PRECACHE in service-worker.js');
});

test('every precached file exists, once', () => {
  const list = precache();
  assert.equal(new Set(list).size, list.length, 'duplicate PRECACHE entries');
  for (const path of list) {
    if (path === '/') continue;
    assert.ok(fs.existsSync(new URL(path.slice(1), root)), path + ' is precached but does not exist');
  }
});
