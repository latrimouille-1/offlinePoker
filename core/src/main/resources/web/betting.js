'use strict';

// What the games against the house have in common: chips, bets placed together, and results. Those where
// chips go on the spots of a board also share a whole screen.

/** Chips that may be added to a bet, from the smallest bet of the casino. */
const chipValues = () => [1, 2, 5, 10, 50].map((factor) => factor * state.unit);

function chip(value, props) {
  const node = el('button', { textContent: T.shortNumber(value), ...props });
  node.classList.add('chip', `chip-${chipValues().indexOf(value)}`);
  return node;
}

async function placeBet(params) {
  return send('bet', { ...params, turn: state.turn });
}

/** The buttons shown to someone who is not betting now, or null if this player has to bet. */
function bettingWaitButtons() {
  const player = me();
  const buttons = [];
  if (state.phase === 'BETTING') {
    if (state.canRebuy) return [rebuyButton()];
    if (player.stack + player.wager < state.unit) return [el('p', {}, T.busted)];
    if (!player.decided) return null;
    buttons.push(el('button', { textContent: T.changeBet, onclick: () => placeBet({ choice: 'CHANGE' }) }));
    if (state.isHost && state.canLaunch) {
      buttons.push(el('button', { className: 'primary', textContent: T.launch, onclick: () => send('host/launch') }));
    }
  } else if (state.phase === 'RESULT') {
    if (state.canRebuy) buttons.push(rebuyButton());
    buttons.push(el('button', { className: 'primary', textContent: T.nextRound, onclick: () => send('next') }));
  }
  return buttons;
}

function bettingMessage() {
  if (state.phase !== 'BETTING') return '';
  if (!me().decided && me().stack >= state.unit) return T.placeBets;
  const names = state.players.filter((player) => state.waiting.includes(player.id)).map((player) => player.name);
  return names.length ? T.waitingForBets(names) : T.nobodyBets;
}

function resultText(player) {
  if (player.net === null || player.net === undefined) return '';
  return player.net > 0 ? T.youWinChips(player.net) : player.net < 0 ? T.youLoseChips(-player.net) : T.youGetBack;
}

// ---- Games with a board ----
//
// Each one provides, in SPOT_GAMES:
//   board()        builds its board, out of spotCell()s
//   cell(spot)     what is written on a spot
//   draw()         builds what shows the draw
//   renderDraw()   updates it, during the round and at its end
//   summary()      describes the result
//   past(item)     shows a past result

/** Bets being prepared, by spot. */
let spotBets = new Map();
let spotBetsGame = null;
let spotChip = null;
let builtBoard = null;

/** The last bets placed in each game, to repeat them. */
const lastSpotBets = {};

const sumOf = (bets) => [...bets.values()].reduce((sum, amount) => sum + amount, 0);
const canEditBets = () => state.phase === 'BETTING' && !me().decided && !state.canRebuy;

function spotCell(spot, className = '') {
  const cell = el('button', { className: `spot ${className}`, onclick: () => betOn(spot) });
  cell.dataset.spot = spot;
  return cell;
}

function renderSpotGame() {
  const { game } = state;
  const rules = SPOT_GAMES[game];
  if (spotBetsGame !== game || state.phase === 'RESULT') spotBets = new Map();
  spotBetsGame = game;
  const wanted = `${game} ${document.documentElement.lang}`;
  if (builtBoard !== wanted) {
    builtBoard = wanted;
    $('spot-board').className = `spot-board ${game.toLowerCase()}`;
    $('spot-board').replaceChildren(...rules.board());
    $('spot-draw').replaceChildren(...rules.draw());
  }
  const betting = state.phase === 'BETTING';
  $('spot-info').textContent = T.tableInfo(T.games[game], state.unit);
  $('spot-history').replaceChildren(...state.history.map(rules.past));
  $('spot-players').replaceChildren(...state.players.map(spotPlayer));
  $('spot-screen').classList.toggle('placing', canEditBets());
  $('spot-board').hidden = !betting;
  $('spot-result').hidden = betting;
  if (!betting) {
    const done = state.phase === 'RESULT';
    const bets = Object.entries(state.bets || {});
    rules.renderDraw();
    $('spot-summary').textContent = done ? rules.summary() : T.noMoreBets;
    $('spot-net').textContent = done ? resultText(me()) : '';
    $('spot-net').className = me().net > 0 ? 'gain' : me().net < 0 ? 'loss' : '';
    $('spot-my-bets').textContent = bets.length
      ? `${T.yourBets} ${bets.map(([spot, amount]) => `${T.spot(spot)} (${T.number(amount)})`).join(', ')}` : '';
  }
  renderSpotBoard();
  renderSpotControls();
}

function spotPlayer(player) {
  const status = !player.connected ? T.disconnected
    : player.net !== null ? T.gain(player.net)
      : player.wager ? T.placed(player.wager)
        : player.decided && state.phase === 'BETTING' ? T.passes
          : state.waiting.includes(player.id) ? '…' : '';
  return el('li', { className: `tag${player.net > 0 ? ' winner' : ''}` },
    el('span', { className: 'name' }, displayName(player)),
    el('span', { className: player.net > 0 ? 'gain' : player.net < 0 ? 'loss' : 'bet' }, status));
}

function renderSpotBoard() {
  for (const cell of $('spot-board').querySelectorAll('.spot')) {
    const { spot } = cell.dataset;
    const amount = spotBets.get(spot);
    cell.replaceChildren(...SPOT_GAMES[state.game].cell(spot),
      ...(amount ? [el('span', { className: 'placed' }, T.shortNumber(amount))] : []));
    cell.classList.toggle('has-bet', Boolean(amount));
    cell.setAttribute('aria-label', amount ? `${T.spot(spot)}, ${T.placed(amount)}` : T.spot(spot));
    cell.disabled = !canEditBets();
  }
}

function betOn(spot) {
  if (!canEditBets()) return;
  if (me().stack - sumOf(spotBets) < spotChip) {
    toast(T.errors.NOT_ENOUGH_CHIPS);
    return;
  }
  spotBets.set(spot, (spotBets.get(spot) || 0) + spotChip);
  renderSpotBoard();
  renderSpotControls();
}

function setSpotBets(bets) {
  spotBets = new Map(bets);
  renderSpotBoard();
  renderSpotControls();
}

function renderSpotControls() {
  const box = $('spot-controls');
  $('spot-message').textContent = bettingMessage();
  if (state.phase === 'PLAYING') {
    box.replaceChildren();
    return;
  }
  const waiting = bettingWaitButtons();
  if (waiting) {
    box.replaceChildren(el('div', { className: 'buttons' }, ...waiting));
    return;
  }
  const { game } = state;
  const { stack } = me();
  const total = sumOf(spotBets);
  if (!chipValues().includes(spotChip)) spotChip = state.unit;
  const last = lastSpotBets[game] || new Map();
  const canRepeat = last.size > 0 && sumOf(last) <= stack;
  $('spot-message').textContent = T.chipsLeft(stack - total);
  box.replaceChildren(
    el('div', { className: 'chips' }, ...chipValues().map((value) => {
      const node = chip(value, { onclick: () => { spotChip = value; renderSpotControls(); } });
      node.setAttribute('aria-pressed', value === spotChip);
      return node;
    })),
    el('div', { className: 'buttons' },
      total > 0 && el('button', { textContent: T.clear, onclick: () => setSpotBets([]) }),
      !total && el('button', { textContent: T.pass, onclick: () => placeBet({ choice: 'PASS' }) }),
      !total && canRepeat && el('button', { textContent: T.repeatBets, onclick: () => setSpotBets(last) }),
      el('button', {
        className: 'primary',
        disabled: !total,
        textContent: total ? T.betAmount(total) : T.bet,
        onclick: async () => {
          const bets = new Map(spotBets);
          if (await placeBet({ bets: [...bets].map(([spot, amount]) => `${spot}:${amount}`).join(',') })) lastSpotBets[game] = bets;
        },
      })));
}
