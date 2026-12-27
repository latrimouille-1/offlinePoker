'use strict';

// What blackjack and roulette have in common: chips, bets placed together, and results.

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
    if (isBroke(player)) return [rebuyButton()];
    if (player.stack + player.wager < state.unit) return [el('p', {}, T.busted)];
    if (!player.decided) return null;
    buttons.push(el('button', { textContent: T.changeBet, onclick: () => placeBet({ choice: 'CHANGE' }) }));
    if (state.isHost && state.canLaunch) {
      buttons.push(el('button', { className: 'primary', textContent: T.launch, onclick: () => send('host/launch') }));
    }
  } else if (state.phase === 'RESULT') {
    if (isBroke(player)) buttons.push(rebuyButton());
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
