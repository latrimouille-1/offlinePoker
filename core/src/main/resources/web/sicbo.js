'use strict';

const FACES = [1, 2, 3, 4, 5, 6];
const TOTAL_ODDS = { 4: 60, 5: 30, 6: 17, 7: 12, 8: 8, 9: 6, 10: 6, 11: 6, 12: 6, 13: 8, 14: 12, 15: 17, 16: 30, 17: 60 };

SPOT_GAMES.SIC_BO = {
  board() {
    const row = (caption, spots) => [
      caption && el('p', { className: 'hint' }, caption),
      el('div', { className: 'spot-row' }, ...spots.map((spot) => spotCell(spot))),
    ].filter(Boolean);
    const totals = Object.keys(TOTAL_ODDS).map((total) => `t${total}`);
    return [
      ...row('', ['small', 'odd', 'even', 'big']),
      ...row(T.sicBoTotals, totals.slice(0, 7)),
      ...row('', totals.slice(7)),
      ...row(T.sicBoSingles, FACES.map((face) => `s${face}`)),
      ...row(T.sicBoDoubles, FACES.map((face) => `w${face}`)),
      ...row(T.sicBoTriples, FACES.map((face) => `x${face}`)),
      ...row('', ['any']),
    ];
  },
  cell(spot) {
    const number = Number(spot.slice(1));
    const dice = { s: 1, w: 2, x: 3 }[spot[0]];
    if (number && dice) return Array.from({ length: dice }, () => die(number, 'tiny'));
    if (number) return [el('strong', {}, String(number)), el('span', { className: 'odds' }, `${TOTAL_ODDS[number]}:1`)];
    const range = { small: '4-10', big: '11-17' }[spot];
    return [T.spotLabel(spot), ...(range ? [el('span', { className: 'odds' }, range)] : [])];
  },
  draw: () => [el('div', { id: 'sb-dice', className: 'big-dice' })],
  renderDraw() {
    $('sb-dice').classList.toggle('shaking', !state.dice);
    $('sb-dice').replaceChildren(...(state.dice || [0, 0, 0]).map((face) => die(face)));
  },
  summary() {
    const total = state.dice.reduce((sum, face) => sum + face);
    return T.sicBoResult(total, new Set(state.dice).size === 1);
  },
  past: (total) => el('span', { className: 'past black-spot' }, String(total)),
};
