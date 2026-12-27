'use strict';

const WHEEL = [0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22,
  18, 29, 7, 28, 12, 35, 3, 26];
const RED = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36]);
const numberColor = (number) => (number === 0 ? 'green' : RED.has(number) ? 'red-spot' : 'black-spot');

let shownSpin = null;
let wheelTurns = 0;

/** Returns the wheel as markup. It is only built from the constants above, so that is safe. */
function wheelSvg() {
  const slice = 360 / WHEEL.length;
  const point = (radius, angle) => {
    const radians = ((angle - 90) * Math.PI) / 180;
    return `${(radius * Math.cos(radians)).toFixed(2)} ${(radius * Math.sin(radians)).toFixed(2)}`;
  };
  const colors = { green: '#1c8a4b', 'red-spot': '#c22f35', 'black-spot': '#1c2526' };
  return `<svg viewBox="-100 -100 200 200">${WHEEL.map((number, i) => {
    const from = (i - 0.5) * slice;
    return `<path d="M0 0L${point(98, from)}A98 98 0 0 1 ${point(98, from + slice)}Z" fill="${colors[numberColor(number)]}"
      stroke="#f3c969" stroke-width=".6"/><text transform="rotate(${i * slice}) translate(0 -84)">${number}</text>`;
  }).join('')}<circle r="58" fill="#0a2825" stroke="#f3c969"/></svg>`;
}

SPOT_GAMES.ROULETTE = {
  /** A phone-sized table with even-money bets, dozens, then the numbers. */
  board() {
    const cells = [];
    const add = (spot, column, row, height = 1, width = 1, className = '') => {
      const cell = spotCell(spot, className);
      cell.style.gridArea = `${row} / ${column} / span ${height} / span ${width}`;
      cells.push(cell);
    };
    add('n0', 3, 1, 1, 3, 'green');
    ['low', 'even', 'red', 'black', 'odd', 'high'].forEach((spot, i) =>
      add(spot, 1, 2 + i * 2, 2, 1, { red: 'red-spot', black: 'black-spot' }[spot] || ''));
    ['d1', 'd2', 'd3'].forEach((spot, i) => add(spot, 2, 2 + i * 4, 4));
    for (let number = 1; number <= 36; number++) {
      add(`n${number}`, 3 + ((number - 1) % 3), 2 + Math.floor((number - 1) / 3), 1, 1, numberColor(number));
    }
    ['c1', 'c2', 'c3'].forEach((spot, i) => add(spot, 3 + i, 14));
    return cells;
  },
  cell: (spot) => [T.spotLabel(spot)],
  draw() {
    shownSpin = null;
    return [el('div', { className: 'wheel-frame' },
      el('div', { id: 'rl-wheel', className: 'wheel', innerHTML: wheelSvg() }),
      el('span', { id: 'rl-number' }))];
  },
  /** The wheel turns so that the winning number stops under the marker at the top. */
  renderDraw() {
    const spinning = state.phase === 'PLAYING';
    if (shownSpin !== state.round) {
      shownSpin = state.round;
      const wheel = $('rl-wheel');
      // A new wheel has to be laid out before it can turn.
      wheel.getBoundingClientRect();
      wheelTurns += 5;
      wheel.style.transition = spinning ? '' : 'none';
      wheel.style.transform = `rotate(${wheelTurns * 360 - (WHEEL.indexOf(state.number) * 360) / WHEEL.length}deg)`;
    }
    $('rl-number').textContent = spinning ? '' : state.number;
    $('rl-number').className = `result-number ${spinning ? '' : numberColor(state.number)}`;
  },
  summary: () => T.rouletteResult(state.number, numberColor(state.number)),
  past: (number) => el('span', { className: `past ${numberColor(number)}` }, String(number)),
};
