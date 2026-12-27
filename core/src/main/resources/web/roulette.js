'use strict';

const WHEEL = [0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22,
  18, 29, 7, 28, 12, 35, 3, 26];
const RED = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36]);
const numberColor = (number) => (number === 0 ? 'green' : RED.has(number) ? 'red-spot' : 'black-spot');

let rouletteBets = new Map();
let lastRouletteBets = new Map();
let rouletteChip = null;
let shownSpin = null;
let wheelTurns = 0;

const placedTotal = () => [...rouletteBets.values()].reduce((sum, amount) => sum + amount, 0);

GAMES.ROULETTE = () => {
  $('rl-info').textContent = T.tableInfo('ROULETTE', state.unit);
  $('rl-history').replaceChildren(...state.history.map((number) =>
    el('span', { className: `past ${numberColor(number)}` }, String(number))));
  $('rl-players').replaceChildren(...state.players.map(roulettePlayer));
  const betting = state.phase === 'BETTING';
  $('roulette-screen').classList.toggle('placing', betting && !me().decided);
  $('rl-board').hidden = !betting;
  $('rl-spin').hidden = betting;
  if (!betting) renderWheel();
  renderRouletteBoard();
  renderRouletteControls();
};

function roulettePlayer(player) {
  const status = !player.connected ? T.disconnected
    : player.net !== null ? T.gain(player.net)
      : player.wager ? T.placed(player.wager)
        : player.decided && state.phase === 'BETTING' ? T.passes
          : state.waiting.includes(player.id) ? '…' : '';
  return el('li', { className: `tag${player.net > 0 ? ' winner' : ''}` },
    el('span', { className: 'name' }, displayName(player)),
    el('span', { className: player.net > 0 ? 'gain' : player.net < 0 ? 'loss' : 'bet' }, status));
}

// ---- Wheel ----

function buildWheel() {
  const slice = 360 / WHEEL.length;
  const point = (radius, angle) => {
    const radians = ((angle - 90) * Math.PI) / 180;
    return `${(radius * Math.cos(radians)).toFixed(2)} ${(radius * Math.sin(radians)).toFixed(2)}`;
  };
  const colors = { green: '#1c8a4b', 'red-spot': '#c22f35', 'black-spot': '#1c2526' };
  // Only built from the constants above, so writing it as markup is safe.
  $('rl-wheel').innerHTML = `<svg viewBox="-100 -100 200 200">${WHEEL.map((number, i) => {
    const from = (i - 0.5) * slice;
    return `<path d="M0 0L${point(98, from)}A98 98 0 0 1 ${point(98, from + slice)}Z" fill="${colors[numberColor(number)]}"
      stroke="#f3c969" stroke-width=".6"/><text transform="rotate(${i * slice}) translate(0 -84)">${number}</text>`;
  }).join('')}<circle r="58" fill="#0a2825" stroke="#f3c969"/></svg>`;
}

/** The wheel turns so that the winning number stops under the marker at the top. */
function renderWheel() {
  const spinning = state.phase === 'PLAYING';
  if (shownSpin !== state.spin) {
    shownSpin = state.spin;
    const wheel = $('rl-wheel');
    const angle = (WHEEL.indexOf(state.number) * 360) / WHEEL.length;
    wheelTurns += 5;
    wheel.style.transition = spinning ? '' : 'none';
    wheel.style.transform = `rotate(${wheelTurns * 360 - angle}deg)`;
  }
  $('rl-number').textContent = spinning ? '' : state.number;
  $('rl-number').className = `result-number ${spinning ? '' : numberColor(state.number)}`;
  $('rl-result').textContent = spinning ? T.noMoreBets : T.rouletteResult(state.number, numberColor(state.number));
  $('rl-net').textContent = spinning ? '' : resultText(me());
  $('rl-net').className = me().net > 0 ? 'gain' : me().net < 0 ? 'loss' : '';
  const bets = state.bets ? Object.entries(state.bets) : [];
  $('rl-my-bets').textContent = bets.length
    ? `${T.yourBets} ${bets.map(([spot, amount]) => `${T.spot(spot)} (${T.number(amount)})`).join(', ')}` : '';
}

// ---- Betting board ----

/** Built once: a phone-sized table with even-money bets, dozens, then the numbers. */
function buildBoard() {
  const cells = [];
  const add = (spot, column, row, height = 1, width = 1, className = '') => {
    const cell = el('button', { className: `spot ${className}`, onclick: () => betOn(spot) });
    cell.dataset.spot = spot;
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
  $('rl-board').replaceChildren(...cells);
}

const canEditBets = () => state.phase === 'BETTING' && !me().decided;

function renderRouletteBoard() {
  for (const cell of $('rl-board').children) {
    const { spot } = cell.dataset;
    const amount = rouletteBets.get(spot);
    cell.replaceChildren(T.spotLabel(spot), ...(amount ? [el('span', { className: 'placed' }, T.shortNumber(amount))] : []));
    cell.classList.toggle('has-bet', Boolean(amount));
    cell.setAttribute('aria-label', amount ? `${T.spot(spot)}, ${T.placed(amount)}` : T.spot(spot));
    cell.disabled = !canEditBets();
  }
}

function betOn(spot) {
  if (!canEditBets()) return;
  const left = me().stack - placedTotal();
  if (left < rouletteChip) {
    toast(T.errors.NOT_ENOUGH_CHIPS);
    return;
  }
  rouletteBets.set(spot, (rouletteBets.get(spot) || 0) + rouletteChip);
  renderRouletteBoard();
  renderRouletteControls();
}

function setRouletteBets(bets) {
  rouletteBets = new Map(bets);
  renderRouletteBoard();
  renderRouletteControls();
}

function renderRouletteControls() {
  const box = $('rl-controls');
  $('rl-message').textContent = bettingMessage();
  if (state.phase === 'RESULT') rouletteBets = new Map();
  if (state.phase === 'PLAYING') {
    box.replaceChildren();
    return;
  }
  const waiting = bettingWaitButtons();
  if (waiting) {
    box.replaceChildren(el('div', { className: 'buttons' }, ...waiting));
    return;
  }
  const total = placedTotal();
  const { stack } = me();
  if (!chipValues().includes(rouletteChip)) rouletteChip = state.unit;
  const lastTotal = [...lastRouletteBets.values()].reduce((sum, amount) => sum + amount, 0);
  const canRepeat = lastTotal > 0 && lastTotal <= stack;
  $('rl-message').textContent = T.chipsLeft(stack - total);
  box.replaceChildren(
    el('div', { className: 'chips' }, ...chipValues().map((value) => {
      const node = chip(value, { onclick: () => { rouletteChip = value; renderRouletteControls(); } });
      node.setAttribute('aria-pressed', value === rouletteChip);
      return node;
    })),
    el('div', { className: 'buttons' },
      total > 0 && el('button', { textContent: T.clear, onclick: () => setRouletteBets([]) }),
      !total && el('button', { textContent: T.pass, onclick: () => placeBet({ choice: 'PASS' }) }),
      !total && canRepeat && el('button', { textContent: T.repeatBets, onclick: () => setRouletteBets(lastRouletteBets) }),
      el('button', {
        className: 'primary',
        disabled: !total,
        textContent: total ? T.betAmount(total) : T.bet,
        onclick: async () => {
          const bets = new Map(rouletteBets);
          if (await placeBet({ bets: [...bets].map(([spot, amount]) => `${spot}:${amount}`).join(',') })) lastRouletteBets = bets;
        },
      })));
}

buildWheel();
buildBoard();
