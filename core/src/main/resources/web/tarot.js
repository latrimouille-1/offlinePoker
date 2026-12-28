'use strict';

// French tarot. Cards are written "s14" (king of spades), "t21" (highest trump) or "x" (the Excuse).

/** Cards touched but not played or discarded yet, for one turn. */
let chosenCards = { turn: null, cards: [] };

const BOUTS = ['t1', 't21', 'x'];
const tarotName = (code) => T.tarotCard(code[0], Number(code.slice(1)));

function tarotCard(code, tag = 'span', props = {}) {
  const [suit, rank] = [code[0], Number(code.slice(1))];
  const symbol = { s: '♠', h: '♥', c: '♣', d: '♦' }[suit];
  const node = el(tag, props,
    el('span', {}, suit === 'x' ? '★' : T.tarotRank[symbol && rank] || String(rank)),
    symbol && el('span', {}, `${symbol}\uFE0E`));
  node.classList.add('tarot-card');
  if ('hd'.includes(suit)) node.classList.add('red');
  if (!symbol) node.classList.add(BOUTS.includes(code) ? 'bout' : 'trump');
  if (tag === 'span') node.setAttribute('role', 'img');
  node.setAttribute('aria-label', tarotName(code));
  return node;
}

const tarotRow = (title, codes) => [
  el('p', { className: 'hint' }, title),
  el('div', { className: 'tr-row' }, ...codes.map((code) => tarotCard(code))),
];

/** Trumps shown by a player, on as little space as possible. */
const trumpLine = (title, codes) => el('p', { className: 'trump-line' }, T.titled(title),
  el('strong', {}, codes.map((code) => (code === 'x' ? '★' : code.slice(1))).join(' ')));

/** Points on the score sheet, with a proper minus sign. */
const signed = (points) => (points < 0 ? `−${T.number(-points)}` : T.number(points));

GAMES.TAROT = () => {
  if (chosenCards.turn !== state.turn) {
    const cards = state.actions && state.actions.cards;
    // When only one card is possible, it is chosen already.
    chosenCards = { turn: state.turn, cards: cards && cards.length === 1 ? [...cards] : [] };
  }
  $('tr-info').textContent = T.tarotInfo(state.round);
  $('tr-opponents').replaceChildren(...opponents().filter((player) => player.seated).map(tarotSeat));
  $('tr-middle').replaceChildren(...tarotMiddle());
  renderTarotHand();
  renderTarotControls();
};

function tarotStatus(player) {
  if (!player.connected) return T.disconnected;
  if (['BIDDING', 'CANCELLED'].includes(state.phase)) return player.bid ? T.tarotBids[player.bid] : '';
  return player.tricks ? T.tricks(player.tricks) : '';
}

function campTag(player) {
  if (['BIDDING', 'CANCELLED'].includes(state.phase)) return null;
  const text = player.id === state.taker ? T.takerTag : player.id === state.partner ? T.partnerTag : null;
  return text && el('span', { className: 'tag-taker' }, text);
}

function tarotSeat(player) {
  const classes = ['seat'];
  if (player.id === state.actor) classes.push('acting');
  if (player.net > 0 || player.id === state.trickWinner) classes.push('winner');
  return el('li', { className: classes.join(' ') },
    el('div', {},
      el('div', { className: 'name' }, dealerButton(player), player.name),
      el('div', {}, signed(player.points), player.net !== null && el('span', {}, ' ', gainNode(player.net)))),
    el('div', { className: 'side' }, el('div', { className: 'state' }, tarotStatus(player)), campTag(player)));
}

function contractLine() {
  const parts = [T.tarotContract(T.tarotBids[state.bid], nameOf(state.taker))];
  if (state.calledCard) {
    if (state.partner) parts.push(T.tarotWith(nameOf(state.partner)));
    else if (state.partnerKnown) parts.push(T.tarotAlone);
    else parts.push(T.tarotCalls(`${T.tarotRank[state.calledCard.slice(1)]} ${{ s: '♠', h: '♥', c: '♣', d: '♦' }[state.calledCard[0]]}\uFE0E`));
  }
  return el('p', { className: 'tr-contract' }, parts.join(' · '));
}

function tarotMiddle() {
  const line = (text, className = '') => el('p', { className }, text);
  const { phase, actions, result } = state;
  const actor = state.players.find((player) => player.id === state.actor);
  const waiting = actor && (actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name));
  if (phase === 'CANCELLED') return [line(state.lonePetit ? T.lonePetit : T.everyonePasses, 'message')];
  if (phase === 'BIDDING') return [line(actions ? T.chooseBid : waiting, 'message')];
  if (phase === 'CALLING') return [contractLine(), line(actions ? T.chooseCall : waiting, 'message')];
  if (phase === 'DISCARDING') {
    return [contractLine(), ...tarotRow(T.dog, state.dog),
      line(actions ? T.chooseDiscards(actions.discards) : actor.connected ? T.takerDiscards(actor.name) : waiting, 'message')];
  }
  if (phase === 'RESULT') {
    const mine = me().net;
    const others = state.otherPoints.map(({ name, bot, points }) => `${bot === null ? name : T.botNames[bot]} ${signed(points)}`);
    return [
      contractLine(),
      line(T.tarotResult(result.made), 'pot'),
      line(T.tarotPoints(result.halfPoints / 2, result.target, result.oudlers)),
      result.petit !== 0 && line(T.petitAtTheEnd(result.petit > 0)),
      result.handfuls > 0 && line(T.handfulBonus(result.handfuls)),
      result.slam !== 0 && line(T.slam(result.slam > 0)),
      line(T.tarotScore(result.score)),
      mine !== null && line(T.tarotMine(mine), mine > 0 ? 'gain' : mine < 0 ? 'loss' : ''),
      others.length > 0 && line(`${T.otherPoints} ${others.join(' · ')}`, 'hint'),
      ...tarotRow(T.dog, state.dog),
    ].filter(Boolean);
  }
  const first = state.players.every((player) => !player.tricks);
  const handfuls = first ? state.players.filter((player) => player.handful) : [];
  const message = state.trickWinner ? (state.trickWinner === state.you ? T.trickTo(displayName(me())) : T.trickTo(nameOf(state.trickWinner)))
    : actions ? T.chooseCard : waiting;
  return [
    contractLine(),
    state.secretPartner && line(T.secretPartner, 'gain'),
    first && state.asideTrumps.length > 0 && trumpLine(T.asideTrumps, state.asideTrumps),
    ...handfuls.map((player) => trumpLine(T.handfulOf(player.name), player.handful)),
    el('div', { className: 'tr-trick' }, ...state.trick.map(({ player, card: code }) =>
      el('div', { className: player === state.trickWinner ? 'winning' : '' },
        tarotCard(code), el('div', { className: 'who' }, player === state.you ? T.you : nameOf(player))))),
    line(message, 'message'),
  ].filter(Boolean);
}

function renderTarotHand() {
  const player = me();
  const { actions } = state;
  const selectable = (actions && (actions.cards || actions.discardable)) || null;
  $('tr-me').className = `tr-me${actions ? ' acting' : ''}`;
  $('tr-me').replaceChildren(
    el('div', { className: 'tr-name' },
      el('span', {}, player.seated && dealerButton(player), player.name, ' ', player.seated && campTag(player)),
      el('span', {}, player.seated ? tarotStatus(player) : ''),
      el('strong', {}, signed(player.points))),
    el('div', { className: 'tr-hand' }, ...state.hand.map((code) => {
      const node = tarotCard(code, 'button', { onclick: () => chooseTarotCard(code) });
      // Outside one's turn, all cards stay readable.
      node.disabled = Boolean(selectable) && !selectable.includes(code);
      node.classList.toggle('chosen', chosenCards.cards.includes(code));
      return node;
    })));
}

function chooseTarotCard(code) {
  const { actions } = state;
  if (!actions || !(actions.cards || actions.discardable)) return;
  const { cards } = chosenCards;
  if (actions.cards) {
    // A second tap on the same card plays it.
    if (cards[0] === code) {
      tarotAct({ type: 'PLAY', card: code });
      return;
    }
    chosenCards.cards = [code];
  } else if (cards.includes(code)) chosenCards.cards = cards.filter((other) => other !== code);
  else if (cards.length < actions.discards) cards.push(code);
  renderTarotHand();
  renderTarotControls();
}

function renderTarotControls() {
  const box = $('tr-controls');
  const { actions, phase } = state;
  const { cards } = chosenCards;
  const button = (textContent, onclick, className = '', disabled = false) => el('button', { textContent, onclick, className, disabled });
  const row = (...buttons) => el('div', { className: 'buttons' }, ...buttons);
  if (actions && actions.bids) {
    box.replaceChildren(el('div', { className: 'tr-bids' }, ...Object.keys(T.tarotBids).map((bid) =>
      button(T.tarotBids[bid], () => tarotAct({ type: 'BID', bid }), '', !actions.bids.includes(bid)))));
  } else if (actions && actions.callable) {
    box.replaceChildren(row(...actions.callable.map((code) => {
      const node = button('', () => tarotAct({ type: 'CALL', card: code }));
      node.replaceChildren(tarotCard(code));
      return node;
    })));
  } else if (actions && actions.discardable) {
    box.replaceChildren(row(button(T.discardButton(cards.length, actions.discards),
      () => tarotAct({ type: 'DISCARD', cards: cards.join(',') }), 'primary', cards.length !== actions.discards)));
  } else if (actions) {
    box.replaceChildren(row(
      actions.handful > 0 && button(T.showHandful(actions.handful), () => tarotAct({ type: 'HANDFUL' })),
      button(cards.length ? T.playCard(tarotName(cards[0])) : T.play,
        () => tarotAct({ type: 'PLAY', card: cards[0] }), 'primary', !cards.length)));
  } else if (phase === 'RESULT') {
    box.replaceChildren(row(button(T.nextDeal, () => send('next'), 'primary')));
  } else {
    const actor = state.players.find((player) => player.id === state.actor);
    box.replaceChildren(row(
      state.isHost && actor && !actor.connected && skipButton(actor),
      !me().seated && el('p', {}, T.nextDealWait)));
  }
}

async function tarotAct(params) {
  const { turn } = state;
  for (const node of $('tr-controls').querySelectorAll('button')) node.disabled = true;
  await send('action', { ...params, turn });
  // The new state may have arrived before this answer did.
  if (state.game === 'TAROT') renderTarotControls();
}
