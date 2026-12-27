'use strict';

/** The bid being prepared, for one turn. */
let preparedBid = null;

const nameOf = (id) => (state.players.find((player) => player.id === id) || { name: '…' }).name;

GAMES.PERUDO = () => {
  $('pd-info').textContent = T.perudoInfo(state.pot, state.totalDice);
  $('pd-opponents').replaceChildren(...opponents().map(perudoSeat));
  $('pd-bid').replaceChildren(...(state.bid
    ? [el('span', {}, `${state.bid.count} ×`), die(state.bid.face), el('span', { className: 'hint' }, T.bidBy(nameOf(state.bid.by)))]
    : []));
  $('pd-message').replaceChildren(...perudoMessages().map((line) => el('p', {}, line)));
  renderPerudoMe();
  renderPerudoControls();
};

function perudoMessages() {
  const { outcome } = state;
  if (state.phase === 'RESULT') {
    if (state.winner === state.you) return [T.youWinChips(state.pot - state.entry)];
    return state.winner ? [T.champion(nameOf(state.winner))] : [];
  }
  if (outcome) {
    return [
      T.claimed[outcome.claim](nameOf(outcome.caller)),
      T.actualDice(outcome.actual),
      T.diceChange(nameOf(outcome.player), outcome.change),
    ];
  }
  const lines = state.palifico ? [T.palifico] : [];
  if (state.actions) return [...lines, T.yourTurn];
  const actor = state.players.find((player) => player.id === state.actor);
  if (!actor) return lines;
  return [...lines, actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name)];
}

/** Highlights the dice that count for the bid once they are all shown. */
function perudoDice(player, className) {
  const counts = (face) => state.outcome && (face === state.bid.face || (face === 1 && !state.palifico));
  const faces = player.dice || Array(player.diceCount || 0).fill(0);
  return el('div', { className: 'dice' }, ...faces.map((face) => die(face, `${className}${counts(face) ? ' counted' : ''}`)));
}

function perudoSeat(player) {
  const classes = ['seat'];
  if (player.id === state.actor) classes.push('acting');
  if (player.id === state.winner) classes.push('winner');
  if (!player.diceCount) classes.push('out');
  return el('li', { className: classes.join(' ') },
    el('div', {}, el('div', { className: 'name' }, player.name), perudoDice(player, 'small')),
    el('div', { className: 'side state' }, !player.connected ? T.disconnected : state.phase === 'RESULT' ? T.number(player.stack) : ''));
}

function renderPerudoMe() {
  const player = me();
  $('pd-me').className = `me${state.actions ? ' acting' : ''}`;
  $('pd-me').replaceChildren(
    perudoDice(player, ''),
    el('div', { className: 'info' },
      el('div', {}, player.name),
      el('div', { className: 'stack-size' }, T.number(player.stack))));
}

function renderPerudoControls() {
  const box = $('pd-controls');
  if (state.actions) {
    box.replaceChildren(...bidControls(state.actions));
    return;
  }
  const player = me();
  const buttons = [];
  if (state.phase === 'RESULT') {
    if (state.canRebuy) buttons.push(rebuyButton());
    if (state.canContinue) {
      buttons.push(el('button', { className: 'primary', textContent: T.newGame, onclick: () => send('next') }));
    } else buttons.push(el('p', {}, T.waitingPlayers));
    if (state.isHost) buttons.unshift(hallButton());
  } else if (state.phase === 'REVEAL') {
    buttons.push(el('button', { className: 'primary', textContent: T.goOn, onclick: () => perudoAct({ type: 'CONTINUE' }) }));
  } else {
    const actor = state.players.find((p) => p.id === state.actor);
    if (state.isHost && actor && !actor.connected) buttons.push(skipButton(actor));
    else if (player.diceCount === null) {
      if (state.canRebuy) buttons.push(rebuyButton());
      else buttons.push(el('p', {}, T.nextRoundWait));
    } else if (!player.diceCount) buttons.push(el('p', {}, T.noDiceLeft));
  }
  box.replaceChildren(el('div', { className: 'buttons' }, ...buttons));
}

/** [minimums] holds the smallest number of dice for each face, or null where no bid is possible. */
function bidControls(minimums) {
  if (!preparedBid || preparedBid.turn !== state.turn) {
    const possible = FACES.filter((face) => minimums[face - 1]);
    const face = state.bid && possible.includes(state.bid.face) ? state.bid.face : possible[possible.length - 1];
    preparedBid = { turn: state.turn, face, count: face ? minimums[face - 1] : 0 };
  }
  const { face, count } = preparedBid;
  const prepare = (newFace, newCount) => {
    preparedBid = { turn: state.turn, face: newFace, count: Math.max(newCount, minimums[newFace - 1]) };
    renderPerudoControls();
  };
  const step = (label, change) => el('button', {
    textContent: label,
    disabled: count + change < minimums[face - 1] || count + change > state.totalDice,
    onclick: () => prepare(face, count + change),
  });
  const claim = (type) => state.bid && el('button', { textContent: T.claims[type], onclick: () => perudoAct({ type }) });
  const picker = face ? [
    el('div', { className: 'faces' }, ...FACES.map((value) => {
      const button = el('button', { disabled: !minimums[value - 1], onclick: () => prepare(value, 0) }, die(value));
      button.setAttribute('aria-pressed', value === face);
      return button;
    })),
    el('div', { className: 'counter' },
      step('−', -1), el('strong', {}, String(count)), step('+', 1),
      el('button', { className: 'primary', onclick: () => perudoAct({ type: 'BID', face, count }) },
        `${T.bid} ${count} × `, die(face, 'small'))),
  ] : [];
  return [...picker, el('div', { className: 'buttons' }, claim('LIAR'), claim('EXACT'))];
}

async function perudoAct(params) {
  const { turn } = state;
  for (const node of $('pd-controls').querySelectorAll('button')) node.disabled = true;
  await send('action', { ...params, turn });
  // The new state may have arrived before this answer did.
  if (state.game === 'PERUDO') renderPerudoControls();
}
