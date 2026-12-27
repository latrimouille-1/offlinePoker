'use strict';

// Texas Hold'em.

let cardsHidden = false;
let raiseOpenForTurn = null;

GAMES.POKER = () => {
  $('hand-info').textContent = T.handInfo(state.handNumber, state.smallBlind, state.bigBlind);
  $('pot').textContent = T.pot(state.pot);
  $('board').replaceChildren(...[0, 1, 2, 3, 4].map((i) =>
    (state.board[i] ? card(state.board[i]) : el('span', { className: 'card empty' }))));

  $('opponents').replaceChildren(...opponents().map(opponentSeat));
  renderMessage();
  renderMe();
  renderControls();
};

const dealerButton = (player) => player.dealer && el('span', { className: 'dealer', textContent: 'D' });

function statusText(player) {
  if (!player.connected) return T.disconnected;
  if (state.phase !== 'PLAYING' && player.stack === 0) return T.outOfChips;
  if (!player.inHand) return '';
  if (player.allIn && state.phase === 'PLAYING') return T.lastAction.ALL_IN;
  return T.lastAction[player.lastAction] || '';
}

function opponentSeat(player) {
  const classes = ['seat'];
  if (player.id === state.actor) classes.push('acting');
  if (player.won) classes.push('winner');
  if (player.folded || !player.inHand) classes.push('out');
  const side = player.cards
    ? el('div', { className: 'side' }, ...player.cards.map(card))
    : el('div', { className: 'side' },
      el('div', { className: 'state' }, statusText(player)),
      player.bet > 0 && state.phase === 'PLAYING' && el('div', { className: 'bet' }, T.number(player.bet)));
  return el('li', { className: classes.join(' ') },
    el('div', {},
      el('div', { className: 'name' }, dealerButton(player), player.name),
      // The revealed cards take the place of the status, but not of this one.
      el('div', {}, player.cards && !player.connected ? T.disconnected : T.number(player.stack))),
    side);
}

function renderMessage() {
  const lines = [];
  const actor = state.players.find((player) => player.id === state.actor);
  if (state.phase === 'PLAYING') {
    if (state.actions) lines.push(T.yourTurn);
    else if (state.runout) lines.push(T.runout);
    else if (actor) lines.push(actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name));
  } else {
    for (const player of state.players.filter((p) => p.won)) {
      const hand = state.revealed && player.value ? T.hand(player.value) : null;
      lines.push(player.id === state.you ? T.youWin(player.won, hand) : T.wins(player.name, player.won, hand));
    }
    if (state.phase === 'GAME_OVER') {
      const survivors = state.players.filter((player) => player.stack > 0);
      if (survivors.length === 1) lines.push(T.champion(survivors[0].name));
      else if (survivors.length) lines.push(T.botsWin);
    }
  }
  $('message').replaceChildren(...lines.map((line) => el('p', {}, line)));
}

function renderMe() {
  const player = me();
  $('me').className = `me${state.actions ? ' acting' : ''}`;
  const cards = player.cards && el('button', {
    className: `cards${player.folded ? ' folded' : ''}`,
    onclick: () => { cardsHidden = !cardsHidden; renderMe(); },
  }, ...player.cards.map((code) => (cardsHidden ? el('span', { className: 'card back' }) : card(code))));
  if (cards) cards.setAttribute('aria-label', cardsHidden ? T.showCards : T.hideCards);
  const hint = player.cards ? (cardsHidden ? T.showCards : T.hideCards) : '';
  $('me').replaceChildren(...[
    cards,
    el('div', { className: 'info' },
      el('div', {}, dealerButton(player), player.name),
      el('div', {},
        el('span', { className: 'stack-size' }, T.number(player.stack)),
        player.bet > 0 && state.phase === 'PLAYING' && el('span', { className: 'bet' }, ` ${T.placed(player.bet)}`)),
      player.value && !cardsHidden && !player.folded && el('div', {}, T.hand(player.value)),
      el('div', { className: 'hint' }, hint)),
  ].filter(Boolean));
}

function renderControls() {
  const { actions } = state;
  const player = me();
  const raising = Boolean(actions && actions.canRaise && raiseOpenForTurn === state.turn);
  $('raise-panel').hidden = !raising;
  $('poker-screen').classList.toggle('raising', raising);
  $('action-buttons').hidden = raising;
  if (raising) return;

  const buttons = [];
  const button = (textContent, onclick, className = '') =>
    buttons.push(el('button', { textContent, onclick, className }));

  if (actions) {
    if (actions.canCheck) {
      button(T.check, () => act('CHECK'), 'primary');
    } else {
      button(T.fold, () => act('FOLD'));
      const allIn = actions.callAmount === player.stack;
      button((allIn ? T.callAllIn : T.call)(actions.callAmount), () => act('CALL'), 'primary');
    }
    if (actions.canRaise) button(state.currentBet ? T.raise : T.bet, openRaisePanel);
  } else if (state.phase === 'HAND_OVER') {
    if (isBroke(player)) buttons.push(rebuyButton());
    if (state.canContinue) {
      button(T.nextHand, () => send('next'), player.stack ? 'primary' : '');
    } else if (player.stack > 0) {
      buttons.push(el('p', {}, T.waitingPlayers));
    }
  } else if (state.phase === 'GAME_OVER') {
    if (state.isHost) buttons.push(hallButton());
  } else if (state.phase === 'PLAYING') {
    const actor = state.players.find((p) => p.id === state.actor);
    if (state.isHost && actor && !actor.connected) buttons.push(skipButton(actor));
    else if (!player.inHand) buttons.push(el('p', {}, player.stack ? T.nextHandWait : T.busted));
    else if (player.folded) buttons.push(el('p', {}, T.foldedWait));
  }
  $('action-buttons').replaceChildren(...buttons);
}

async function act(type, raiseTo = 0) {
  const { turn } = state;
  for (const node of $('controls').querySelectorAll('button')) node.disabled = true;
  const result = await send('action', { type, raiseTo, turn });
  for (const node of $('controls').querySelectorAll('button')) node.disabled = false;
  if (result) raiseOpenForTurn = null;
  // The new state may have arrived before this answer did.
  renderControls();
}

// ---- Raise panel ----

/** The slider moves in steps of one small blind, with the all-in as its last position. */
function raiseAmount() {
  const { minRaiseTo, maxRaiseTo } = state.actions;
  return Math.min(minRaiseTo + Number($('raise-slider').value) * state.smallBlind, maxRaiseTo);
}

function setRaise(position) {
  $('raise-slider').value = position;
  const amount = raiseAmount();
  $('raise-confirm').textContent = amount === state.actions.maxRaiseTo ? T.allInAmount(amount)
    : state.currentBet ? T.raiseTo(amount) : T.betAmount(amount);
}

function openRaisePanel() {
  const { minRaiseTo, maxRaiseTo, callAmount } = state.actions;
  const positionOf = (amount) => Math.ceil((amount - minRaiseTo) / state.smallBlind);
  const potRaise = (share) => state.currentBet + (state.pot + callAmount) * share;
  raiseOpenForTurn = state.turn;
  $('raise-slider').max = positionOf(maxRaiseTo);
  $('presets').replaceChildren(...[
    [T.presetMin, 0],
    [T.presetHalf, positionOf(potRaise(0.5))],
    [T.presetPot, positionOf(potRaise(1))],
    [T.presetAllIn, positionOf(maxRaiseTo)],
  ].map(([textContent, position]) => el('button', { textContent, onclick: () => setRaise(position) })));
  setRaise(0);
  renderControls();
}

$('raise-slider').oninput = () => setRaise($('raise-slider').value);
$('raise-less').onclick = () => setRaise(Number($('raise-slider').value) - 1);
$('raise-more').onclick = () => setRaise(Number($('raise-slider').value) + 1);
$('raise-cancel').onclick = () => { raiseOpenForTurn = null; renderControls(); };
$('raise-confirm').onclick = () => act('RAISE', raiseAmount());
