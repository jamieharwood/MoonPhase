import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import vm from 'node:vm';

const require = createRequire(import.meta.url);
const Alerts = require('../../main/resources/static/alerts.js');

const static_ = (file) => new URL('../../main/resources/static/' + file, import.meta.url);

function loadI18n() {
  const context = {
    console,
    navigator: { language: 'en', languages: ['en'] },
    localStorage: { getItem() { return 'en'; }, setItem() {} },
    document: { documentElement: { lang: 'en' }, querySelectorAll() { return []; } }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(static_('i18n.js'), 'utf8'), context);
  return context.I18n;
}

const PERSEIDS = { key: 'perseids', name: 'Perseids', date: '2026-08-12', daysFromToday: 0, zhr: 100, moonLitPercent: 3 };
const NOW = Date.parse('2026-08-12T20:00:00Z');
const minutes = (n) => new Date(NOW + n * 60000);

test('a shower is announced on its peak night only, once, and not when clouded out', () => {
  const alert = Alerts.meteorAlert({ shower: PERSEIDS, name: 'Perseiden', cloud: 'go' }, '');
  assert.deepEqual(alert, { id: 'perseids:2026-08-12', name: 'Perseiden', zhr: 100, moonLit: 3, cloud: 'go' });

  assert.equal(Alerts.meteorAlert({ shower: PERSEIDS, cloud: 'go' }, 'perseids:2026-08-12'), null, 'already announced');
  assert.equal(Alerts.meteorAlert({ shower: PERSEIDS, cloud: 'nogo' }, ''), null, 'clouded out');
  assert.equal(Alerts.meteorAlert({ shower: { ...PERSEIDS, daysFromToday: 1 }, cloud: null }, ''), null, 'tomorrow');
  assert.equal(Alerts.meteorAlert({ shower: null }, ''), null);
  assert.equal(Alerts.meteorAlert(null, ''), null);

  const noLocation = Alerts.meteorAlert({ shower: PERSEIDS, cloud: null }, '');
  assert.equal(noLocation.cloud, null, 'no saved location still announces, without a cloud line');
  assert.equal(noLocation.name, 'Perseids');
  const nextYear = Alerts.meteorAlert({ shower: { ...PERSEIDS, date: '2027-08-13' }, cloud: 'maybe' }, 'perseids:2026-08-12');
  assert.equal(nextYear.id, 'perseids:2027-08-13');
  assert.equal(nextYear.cloud, 'maybe');
});

test('only visible, high passes rising within the lead time are announced, once each', () => {
  const pass = (key, start, maxEl, visible = true) => ({
    key, start: minutes(start), end: minutes(start + 6), maxEl, visible, riseKey: 'passes_compass_sw', setKey: 'passes_compass_ne'
  });
  const passes = [
    pass('iss', 10, 68),                 // due
    pass('tiangong', 3, 45),             // due, sooner
    pass('hubble', 12, 22),              // too low
    pass('iss', 14, 80, false),          // not visible (daylight or in shadow)
    pass('iss', Alerts.PASS_LEAD_MIN + 5, 70), // too far ahead
    pass('tiangong', -2, 50)             // already up
  ];
  const due = Alerts.passAlerts(passes, NOW, []);
  assert.deepEqual(due.map((d) => d.pass.key), ['tiangong', 'iss']);
  assert.deepEqual(due.map((d) => d.minutes), [3, 10]);
  assert.equal(due[1].id, Alerts.passId(passes[0]));

  const again = Alerts.passAlerts(passes, NOW + 60000, due.map((d) => d.id));
  assert.deepEqual(again, [], 'each pass is announced once');

  assert.deepEqual(Alerts.passAlerts([pass('iss', 0.5, 40)], NOW, []).map((d) => d.minutes), [1]);
  assert.deepEqual(Alerts.passAlerts(null, NOW, null), []);
});

test('announced pass ids are kept for six hours, then forgotten', () => {
  const recent = 'iss:' + Math.round((NOW - 60 * 60000) / 60000);
  const old = 'iss:' + Math.round((NOW - 7 * 60 * 60000) / 60000);
  assert.deepEqual(Alerts.prunePassIds([recent, old, 'junk'], NOW), [recent]);
});

test('both kinds default on and a saved choice wins', () => {
  assert.deepEqual(Alerts.normalizePrefs(null), { meteors: true, passes: true });
  assert.deepEqual(Alerts.normalizePrefs({ passes: false }), { meteors: true, passes: false });
  assert.deepEqual(Alerts.normalizePrefs({ meteors: 'no', passes: 1 }), { meteors: true, passes: true });
});

test('every language has the alert strings, and alerts.js adds no English or network calls', () => {
  const I18n = loadI18n();
  const keys = ['menu_notify_meteors', 'menu_notify_meteors_hint', 'menu_notify_passes', 'menu_notify_passes_hint',
    'notif_meteor_body', 'notif_meteor_clear', 'notif_meteor_maybe', 'notif_meteor_moon', 'notif_meteor_title',
    'notif_pass_body', 'notif_pass_title'];
  for (const lang of ['en', 'de', 'es', 'fr', 'pt']) {
    I18n.setLang(lang);
    for (const key of keys) {
      const value = I18n.t(key, 'ISS', 5, 'SW', 'NE');
      assert.notEqual(value, key, lang + ' ' + key);
      assert.equal(/%\d\$|real-?time|\blive\b/i.test(value), false, lang + ' ' + key + ': ' + value);
    }
  }
  I18n.setLang('en');
  assert.equal(I18n.t('notif_meteor_title', 'Perseids'), '🌠 Perseids peak tonight');
  assert.equal(I18n.t('notif_meteor_moon', 3), 'Moon 3% lit');
  assert.equal(I18n.t('notif_pass_title', 'ISS', 10), '🛰️ ISS pass in 10 min');
  assert.equal(I18n.t('notif_pass_body', '21:42', 68, 'SW', 'NE'), 'Rises at 21:42 · up to 68° · SW to NE');

  const src = fs.readFileSync(static_('alerts.js'), 'utf8');
  assert.equal(/fetch\(|XMLHttpRequest|sendBeacon|getCurrentPosition/.test(src), false, 'no network or geolocation');
  assert.equal(/new root\.Notification\((['"])/.test(src), false, 'titles come from I18n');
});

test('the page loads alerts.js before the scripts that report to it, with the switches and precache', () => {
  const html = fs.readFileSync(static_('index.html'), 'utf8');
  const at = (name) => html.indexOf('src="' + name + '?v=');
  assert.ok(at('alerts.js') > 0);
  assert.ok(at('alerts.js') < at('meteors.js'));
  assert.ok(at('alerts.js') < at('passes.js'));
  assert.match(html, /id="notify-kinds" hidden/);
  assert.match(html, /data-notify="meteors"/);
  assert.match(html, /data-notify="passes"/);

  const worker = fs.readFileSync(static_('service-worker.js'), 'utf8');
  assert.match(worker, /var CACHE = 'orbitly-v\d+';/);
  assert.equal(worker.includes("'/alerts.js'"), true);

  assert.match(fs.readFileSync(static_('meteors.js'), 'utf8'), /orbitly:meteor-outlook/);
  assert.match(fs.readFileSync(static_('passes.js'), 'utf8'), /orbitly:passes/);
});
