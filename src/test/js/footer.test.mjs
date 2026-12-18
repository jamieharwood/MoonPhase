import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';

const root = new URL('../../main/resources/static/', import.meta.url);

function read(name) {
  return fs.readFileSync(new URL(name, root), 'utf8');
}

const html = read('index.html');
const css = read('style.css');

test('the Home Assistant badge sits with the Snap badge and links to the integration', () => {
  const footer = html.slice(html.indexOf('<footer>'), html.indexOf('</footer>'));
  const stores = footer.slice(footer.indexOf('footer-stores'), footer.indexOf('</footer>'));
  assert.match(stores, /class="footer-snap"/);
  assert.match(stores, /href="https:\/\/github\.com\/jamieharwood\/orbitly-ha-integration"/); // pragma: allowlist secret
  assert.match(stores, /class="footer-hacs"/);
  assert.match(stores, /class="hacs-kicker">Home Assistant</);
  assert.match(stores, /class="hacs-name">HACS</);
  assert.ok(stores.indexOf('footer-snap') < stores.indexOf('footer-hacs'), 'HACS badge follows the Snap badge');
  assert.doesNotMatch(stores, /moonphase/i);
  assert.doesNotMatch(stores, /real-time|realtime/i);
  assert.doesNotMatch(stores, /\blive\b/i);
  assert.doesNotMatch(stores, /sunrise|sunset/i);
});

test('the Home Assistant badge follows the Snap badge across themes and night mode', () => {
  assert.match(css, /\.footer-hacs \{[\s\S]*height:\s*44px/);
  assert.match(css, /html\[data-theme="light"\] \.footer-hacs/);
  assert.match(css, /html\[data-theme="mission"\] \.footer-hacs/);
  assert.match(css, /html\[data-theme="daylight"\] \.footer-hacs/);
  assert.match(css, /html\[data-theme="monochrome"\] \.footer-hacs/);
  assert.match(css, /html\[data-theme="monochrome"\] \.hacs-mark/);
  assert.match(css, /html\[data-theme="neon"\] \.footer-hacs/);
  assert.match(css, /html\[data-night="on"\] \.footer-hacs \{[\s\S]*background:\s*#161616/);
  assert.match(css, /html\[data-night="on"\] \.hacs-mark \{[\s\S]*background:\s*#d8d8d8/);
  assert.match(css, /\.footer-stores \{[\s\S]*display:\s*flex;/);
  assert.doesNotMatch(css, /\.footer-stores \{[^}]*flex-direction:\s*column/);
});
