/* Compact view: one micro-card for every dashboard card, in dashboard order.
   Hidden cards (the reader's layout, or a feed with nothing to show) are left out.
   The device rotation keeps its own shorter pool; this list is only the dashboard. */
(function (root) {
  'use strict';

  /** [dashboard element id, micro-card id], in the default page order. */
  var ORDER = [
    ['card-moon', 'moon'],
    ['card-radiant', 'radiant'],
    ['card-tides', 'tides'],
    ['card-tonight', 'tonight'],
    ['card-solar', 'system'],
    ['card-earth', 'earth'],
    ['swx', 'aurora'],
    ['solar-activity', 'solar'],
    ['card-near', 'near'],
    ['card-passes', 'passes'],
    ['card-deep', 'deep'],
    ['card-events', 'seasons'],
    ['card-sky', 'sky'],
    ['card-launches', 'launches'],
    ['card-asteroids', 'asteroids'],
    ['card-comets', 'comets'],
    ['card-history', 'history']
  ];

  function dashboardIds() {
    return ORDER.map(function (row) { return row[0]; });
  }

  function microId(dashboardId) {
    for (var i = 0; i < ORDER.length; i++) {
      if (ORDER[i][0] === dashboardId) return ORDER[i][1];
    }
    return '';
  }

  /**
   * Cards to draw. `cards` is the dashboard order, each `{ id, hidden, layoutHidden }`.
   * `hidden` is a feed with nothing to show. `layoutHidden` is the reader's own choice.
   */
  function sequence(cards) {
    var out = [];
    (cards || []).forEach(function (card) {
      if (!card || card.hidden || card.layoutHidden) return;
      var micro = microId(card.id);
      if (!micro) return;
      out.push({ id: card.id, card: micro });
    });
    return out;
  }

  var api = { ORDER: ORDER, dashboardIds: dashboardIds, microId: microId, sequence: sequence };
  root.OrbitlyCompact = api;
  if (typeof module === 'object' && module.exports) module.exports = api;
})(typeof globalThis !== 'undefined' ? globalThis : this);
