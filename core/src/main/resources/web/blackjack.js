'use strict';

let blackjackBet = 0;

GAMES.BLACKJACK = () => {
  $('bj-info').textContent = T.tableInfo(T.games.BLACKJACK, state.unit);
  $('bj-opponents').replaceChildren(...opponents().map(blackjackSeat));

  const cards = state.dealer.map(card);
  if (cards.length && !state.dealerRevealed) cards.push(el('span', { className: 'card back' }));
  $('bj-dealer').replaceChildren(...cards);
  $('bj-dealer-total').textContent = !cards.length ? T.dealer
    : state.dealerBlackjack ? `${T.dealer} : ${T.blackjack}` : `${T.dealer} : ${state.dealerTotal}`;

  $('bj-message').textContent = blackjackMessage();
  renderBlackjackMe();
  renderBlackjackControls();
};

function blackjackMessage() {
  if (state.phase === 'BETTING') return bettingMessage();
  if (state.phase === 'RESULT') return resultText(me());
  if (state.actions) return T.yourTurn;
  if (state.insuranceOffer) return T.insuranceQuestion;
  if (state.insuring.length) {
    return T.waitingForBets(state.players.filter((player) => state.insuring.includes(player.id)).map((player) => player.name));
  }
  const actor = state.players.find((player) => player.id === state.actor);
  if (!actor) return T.dealerPlays;
  return actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name);
}

function handTotal(hand) {
  if (hand.blackjack) return T.blackjack;
  if (hand.total > 21) return T.bust(hand.total);
  return hand.soft ? T.softTotal(hand.total) : String(hand.total);
}

const resultClass = (hand) => (['WIN', 'BLACKJACK'].includes(hand.result) ? 'gain' : hand.result && hand.result !== 'PUSH' ? 'loss' : '');

function blackjackSeat(player) {
  const classes = ['seat'];
  if (player.id === state.actor) classes.push('acting');
  if (player.net > 0) classes.push('winner');
  if (state.phase !== 'BETTING' && !player.hands.length) classes.push('out');
  const status = !player.connected ? T.disconnected
    : state.phase === 'BETTING' && player.decided && !player.wager ? T.passes : '';
  return el('li', { className: classes.join(' ') },
    el('div', {},
      el('div', { className: 'name' }, player.name),
      el('div', {}, T.number(player.stack), player.wager > 0 && el('span', { className: 'bet' }, ` ${T.placed(player.wager)}`)),
      insuranceNode(player),
      ...player.hands.map((hand) => el('div', { className: 'mini-hand' },
        ...hand.cards.map(miniCard),
        el('span', { className: resultClass(hand) }, ` ${handTotal(hand)}`)))),
    el('div', { className: 'side state' }, status));
}

/** What a player paid for an insurance, then what it won or lost. */
function insuranceNode(player) {
  if (!player.insurance) return null;
  const net = player.insuranceNet;
  return el('div', { className: net > 0 ? 'gain' : net < 0 ? 'loss' : 'bet' },
    `${T.insurance} ${net === null ? T.number(player.insurance) : T.gain(net)}`);
}

function miniCard(code) {
  const { rank, symbol, red, label } = cardFace(code);
  const node = el('span', { className: `mini${red ? ' red' : ''}` }, rank + symbol);
  node.setAttribute('aria-label', label);
  return node;
}

function renderBlackjackMe() {
  const player = me();
  $('bj-me').className = `me${state.actions ? ' acting' : ''}`;
  const several = player.hands.length > 1;
  $('bj-me').replaceChildren(
    el('div', { className: 'bj-hands' }, ...player.hands.map((hand, i) => {
      const current = several && state.actor === player.id && state.handIndex === i;
      return el('div', { className: `bj-hand${current ? ' current' : ''}` },
        several || hand.cards.length > 5
          ? el('div', { className: 'compact' }, ...hand.cards.map(miniCard))
          : el('div', { className: `cards${hand.cards.length > 2 ? ' tight' : ''}` }, ...hand.cards.map(card)),
        el('div', { className: resultClass(hand) },
          `${handTotal(hand)}`, several && el('span', { className: 'bet' }, ` · ${T.number(hand.bet)}`)));
    })),
    el('div', { className: 'info' },
      el('div', {}, player.name),
      el('div', { className: 'stack-size' }, T.number(player.stack)),
      player.wager > 0 && el('div', { className: 'bet' }, T.placed(player.wager)),
      insuranceNode(player)));
}

function renderBlackjackControls() {
  const box = $('bj-controls');
  const { actions } = state;
  if (state.phase === 'PLAYING') {
    if (actions) {
      const button = (type, className = '') => actions.includes(type) && el('button', {
        className, textContent: T.blackjackActions[type], onclick: () => blackjackAct(type),
      });
      box.replaceChildren(
        el('div', { className: 'buttons' },
          button('HIT', 'primary'), button('STAND', 'primary'), button('DOUBLE'), button('SPLIT')));
      return;
    }
    if (state.insuranceOffer) {
      box.replaceChildren(el('div', { className: 'buttons' },
        el('button', { textContent: T.noInsurance, onclick: () => blackjackAct('NO_INSURANCE') }),
        el('button', { textContent: `${T.insurance} ${T.number(state.insuranceOffer)}`, onclick: () => blackjackAct('INSURE') })));
      return;
    }
    if (state.insuring.length) {
      box.replaceChildren(el('div', { className: 'buttons' }, state.isHost && el('button', {
        textContent: T.goOnWithoutWaiting, onclick: () => send('host/skip', { turn: state.turn }),
      })));
      return;
    }
    const actor = state.players.find((player) => player.id === state.actor);
    box.replaceChildren(el('div', { className: 'buttons' },
      state.isHost && actor && !actor.connected && skipButton(actor),
      !me().hands.length && el('p', {}, T.nextRoundWait)));
    return;
  }
  const waiting = bettingWaitButtons();
  if (waiting) {
    box.replaceChildren(el('div', { className: 'buttons' }, ...waiting));
    return;
  }
  const { stack } = me();
  // The last bet is offered again.
  blackjackBet = Math.min(blackjackBet, stack);
  const change = (amount) => { blackjackBet = Math.min(amount, stack); renderBlackjackControls(); };
  box.replaceChildren(
    el('div', { className: 'chips' },
      ...chipValues().map((value) => chip(value, { disabled: value > stack - blackjackBet, onclick: () => change(blackjackBet + value) }))),
    el('div', { className: 'buttons' },
      blackjackBet
        ? el('button', { textContent: T.clear, onclick: () => change(0) })
        : el('button', { textContent: T.pass, onclick: () => placeBet({ choice: 'PASS' }) }),
      el('button', {
        className: 'primary',
        disabled: blackjackBet < state.unit,
        textContent: blackjackBet ? T.betAmount(blackjackBet) : T.bet,
        onclick: () => placeBet({ amount: blackjackBet }),
      })));
}

async function blackjackAct(type) {
  for (const node of $('bj-controls').querySelectorAll('button')) node.disabled = true;
  await send('action', { type, turn: state.turn });
  // The new state may have arrived before this answer did.
  if (state.game === 'BLACKJACK') renderBlackjackControls();
}
