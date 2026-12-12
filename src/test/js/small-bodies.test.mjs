import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';

const root = new URL('../../main/resources/static/', import.meta.url);

function loadSmallBodies() {
  const context = {
    console,
    document: {
      readyState: 'loading',
      addEventListener() {},
      getElementById() { return null; }
    }
  };
  context.window = context;
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(fs.readFileSync(new URL('small-bodies.js', root), 'utf8'), context);
  return context.OrbitlySmallBodies;
}

const Bodies = loadSmallBodies();
const DEC_2026 = new Date(Date.UTC(2026, 11, 12, 15, 0, 0));

test('bright comets keep only future events and sort them by date', () => {
  const rows = Bodies.upcomingComets([
    { fullname: '107P/Wilson-Harrington', eventMag: 8.8, eventDate: '2022-08-24', currentMag: 8.8 },
    { fullname: '19P/Borrelly', eventMag: 9.7, eventDate: '2028-12-11', perihelionDate: '2028-12-11 17:30' },
    { fullname: '2P/Encke', eventMag: 3.0, eventDate: '2027-02-10', perihelionDate: '2027-02-10 05:27' },
    { fullname: '22P/Kopff', eventMag: 4.0, eventDate: '2028-06-26' },
    { fullname: 'passed', eventMag: 4.0, eventDate: '2026-12-11' },
    { fullname: 'undated', eventMag: 4.0 }
  ], DEC_2026);

  assert.equal(rows.map((row) => row.fullname).join('|'), '2P/Encke|22P/Kopff|19P/Borrelly');
});

test('a perihelion that has passed drops off without a new fetch', () => {
  const rows = Bodies.upcomingComets([
    { fullname: '2P/Encke', eventMag: 3.0, eventDate: '2027-02-10' },
    { fullname: '45P/Honda-Mrkos-Pajdusakova', eventMag: 10.0, eventDate: '2027-08-31' }
  ], new Date(Date.UTC(2027, 2, 1, 0, 30, 0)));

  assert.equal(rows.map((row) => row.fullname).join('|'), '45P/Honda-Mrkos-Pajdusakova');
});

test('a comet stays until its later peak after perihelion has passed', () => {
  const rows = Bodies.upcomingComets([
    {
      fullname: '22P/Kopff',
      eventMag: 4,
      eventDate: '2028-06-26',
      perihelionDate: '2028-06-26 21:55',
      peakMagDate: '2028-07-06'
    },
    { fullname: '19P/Borrelly', eventMag: 9.7, eventDate: '2028-12-11' }
  ], new Date(Date.UTC(2028, 5, 27)));

  assert.equal(rows.map((row) => row.fullname).join('|'), '22P/Kopff|19P/Borrelly');
});

test('the comet card uses the night-mode palette variables', () => {
  const css = fs.readFileSync(new URL('style.css', root), 'utf8');
  assert.match(css, /\.small-body-name \{[^}]*color:\s*var\(--text-primary\)/);
  assert.match(css, /\.small-body-when \{[^}]*color:\s*var\(--text-glow\)/);
  assert.match(css, /html\[data-night="on"\],\s*html\[data-night="on"\] body \{[^}]*--text-primary:\s*#d8d8d8;/);
  assert.match(css, /html\[data-night="on"\] \.night-filter-red \{[^}]*background:\s*#ff0000;/);
});
