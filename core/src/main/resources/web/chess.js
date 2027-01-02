'use strict';

/** The pieces, drawn in a square of 45 units, for 1 (pawn) to 6 (king). */
const CHESS_SHAPES = [
  '',
  '<circle cx="22.5" cy="14" r="6"/><path d="M17 20h11l-2 3c0 6 3 9 6 12H13c3-3 6-6 6-12z"/>',
  '<path d="M14 35c0-8 8-10 8-16-3 2-5 5-9 4l-2-4c2-5 5-8 8-10l1-5 4 4c8 1 12 9 11 27z"/><circle class="eye" cx="19.5" cy="14" r="1.4"/>',
  '<circle cx="22.5" cy="7" r="2.6"/><path d="M22.5 10c6 5 9 9 9 14 0 4-2 6-4 8l3 3h-16l3-3c-2-2-4-4-4-8 0-5 3-9 9-14z"/><path class="line" d="M25.5 16l-5 7"/>',
  '<path d="M11 8h5v4h4V8h5v4h4V8h5v9l-4 3v12l3 3H12l3-3V20l-4-3z"/>',
  '<path d="M8 14l6 9 2-13 6.5 12 6.5-12 2 13 6-9-5 18 1 3H12l1-3z"/><circle cx="8" cy="12" r="2.4"/><circle cx="16" cy="8" r="2.4"/><circle cx="29" cy="8" r="2.4"/><circle cx="37" cy="12" r="2.4"/>',
  '<path class="line" d="M22.5 3v10M18.5 7h8"/><path d="M22.5 12c4 0 5 4 3 8 5-5 13-3 11 4-1 4-4 6-5 8l1 3H12.5l1-3c-1-2-4-4-5-8-2-7 6-9 11-4-2-4-1-8 3-8z"/>',
];
const CHESS_LETTERS = { 2: 'n', 3: 'b', 4: 'r', 5: 'q' };
const CHESS_START = [0, 8, 2, 2, 2, 1, 1];
const CHESS_VALUES = [0, 1, 3, 3, 5, 9, 0];

/** The square tapped first, and the move waiting for the choice of a promotion, for one turn. */
let chessChoice = { turn: null, from: null, promotion: null };

function chessPiece(piece) {
  const node = el('span', { className: `piece ${piece > 0 ? 'white' : 'black'}` });
  // Only built from the constants above, so writing it as markup is safe.
  node.innerHTML = `<svg viewBox="0 0 45 45">${CHESS_SHAPES[Math.abs(piece)]}<path d="M10 39.5h25v-4.5H10z"/></svg>`;
  return node;
}

const squareName = (square) => 'abcdefgh'[square % 8] + (Math.floor(square / 8) + 1);

GAMES.CHESS = () => {
  if (chessChoice.turn !== state.turn) chessChoice = { turn: state.turn, from: null, promotion: null };
  // White is at the bottom, except for the one who plays Black.
  const flipped = state.you === state.black;
  const [top, bottom] = flipped ? [state.white, state.black] : [state.black, state.white];
  $('ch-info').textContent = T.chessInfo(Math.floor(state.moveCount / 2) + 1);
  $('ch-top').replaceChildren(chessPlayer(top));
  $('ch-bottom').replaceChildren(chessPlayer(bottom));
  renderChessBoard(flipped);
  renderChessControls();
};

/** A player, with the pieces they have taken and how far ahead they are. */
function chessPlayer(id) {
  const side = id === state.white ? 1 : -1;
  const count = (piece) => state.board.filter((other) => other === piece).length;
  const taken = [1, 2, 3, 4, 5].flatMap((kind) => Array(Math.max(0, CHESS_START[kind] - count(-side * kind))).fill(-side * kind));
  const lead = state.board.reduce((sum, piece) => sum + Math.sign(piece) * side * CHESS_VALUES[Math.abs(piece)], 0);
  const player = state.players.find((other) => other.id === id);
  const classes = ['seat'];
  if (id === state.actor) classes.push('acting');
  if (id === state.winner) classes.push('winner');
  return el('div', { className: classes.join(' ') },
    el('div', { className: 'name' }, chessPiece(side * 6), ` ${player ? displayName(player) : '…'}`,
      player && !player.connected && el('span', { className: 'hint' }, ` · ${T.disconnected}`)),
    el('div', { className: 'taken' }, ...taken.map(chessPiece), lead > 0 && el('span', { className: 'hint' }, ` +${lead}`)));
}

function renderChessBoard(flipped) {
  const { from } = chessChoice;
  const moves = state.actions || [];
  const targets = new Set(moves.filter((move) => move.startsWith(from)).map((move) => move.slice(2, 4)));
  const last = state.lastMove ? [state.lastMove.slice(0, 2), state.lastMove.slice(2, 4)] : [];
  const nodes = [];
  for (let i = 0; i < 64; i++) {
    const square = flipped ? Math.floor(i / 8) * 8 + 7 - (i % 8) : (7 - Math.floor(i / 8)) * 8 + (i % 8);
    const name = squareName(square);
    const piece = state.board[square];
    const classes = ['square', (Math.floor(square / 8) + square) % 2 ? 'light' : 'dark'];
    if (last.includes(name)) classes.push('last');
    if (name === from) classes.push('from');
    if (targets.has(name)) classes.push(piece ? 'target-piece' : 'target');
    if (state.check && piece === (state.whiteToMove ? 6 : -6)) classes.push('check');
    const node = el('button', { className: classes.join(' '), onclick: () => tapSquare(name) },
      i % 8 === 0 && el('span', { className: 'coordinate rank' }, name[1]),
      i > 55 && el('span', { className: 'coordinate' }, name[0]),
      piece !== 0 && chessPiece(piece));
    node.setAttribute('aria-label', piece ? `${name}, ${T.chessPieces[Math.abs(piece)]} ${piece > 0 ? T.white : T.black}` : name);
    nodes.push(node);
  }
  $('ch-board').replaceChildren(...nodes);
}

function tapSquare(name) {
  const moves = state.actions;
  if (!moves) return;
  const { from } = chessChoice;
  const found = from ? moves.filter((move) => move.startsWith(from + name)) : [];
  if (found.length === 1) {
    chessAct({ type: 'MOVE', move: found[0] });
    return;
  }
  chessChoice.promotion = found.length > 1 ? from + name : null;
  if (!chessChoice.promotion) chessChoice.from = name !== from && moves.some((move) => move.startsWith(name)) ? name : null;
  GAMES.CHESS();
}

function chessMessage() {
  const actor = state.players.find((player) => player.id === state.actor);
  if (state.phase === 'RESULT') return `${state.winner ? T.champion(nameOf(state.winner)) : T.draw} ${T.chessEnds[state.end]}`;
  if (chessChoice.promotion) return T.promoteTo;
  const check = state.check ? `${T.check} ` : '';
  if (state.actions) return check + T.yourTurn;
  if (!actor) return '';
  return check + (actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name));
}

function renderChessControls() {
  const plays = state.you === state.white || state.you === state.black;
  const nodes = [el('p', { className: 'message' }, chessMessage())];
  const button = (textContent, params, className = '') => el('button', { textContent, className, onclick: () => chessAct(params) });
  if (state.phase === 'RESULT') {
    nodes.push(el('div', { className: 'buttons' },
      state.isHost && hallButton(),
      state.canContinue && el('button', { className: 'primary', textContent: T.rematch, onclick: () => send('next') })));
  } else if (chessChoice.promotion) {
    nodes.push(el('div', { className: 'buttons promotion' }, ...[5, 4, 3, 2].map((kind) => {
      const node = el('button', {
        onclick: () => chessAct({ type: 'MOVE', move: chessChoice.promotion + CHESS_LETTERS[kind] }),
      }, chessPiece(state.whiteToMove ? kind : -kind));
      node.setAttribute('aria-label', T.chessPieces[kind]);
      return node;
    })));
  } else if (plays && state.drawOfferedBy && state.drawOfferedBy !== state.you) {
    nodes.push(el('p', {}, T.drawOffered(nameOf(state.drawOfferedBy))), el('div', { className: 'buttons' },
      button(T.refuse, { type: 'REFUSE_DRAW' }), button(T.accept, { type: 'ACCEPT_DRAW' }, 'primary')));
  } else if (plays) {
    nodes.push(el('div', { className: 'buttons' },
      el('button', { textContent: T.resign, onclick: () => confirm(T.confirmResign) && chessAct({ type: 'RESIGN' }) }),
      el('button', {
        textContent: state.drawOfferedBy ? T.drawWaiting : T.offerDraw,
        disabled: !state.mayOfferDraw,
        onclick: () => chessAct({ type: 'OFFER_DRAW' }),
      })));
  } else nodes.push(el('p', { className: 'hint' }, T.watching));
  $('ch-controls').replaceChildren(...nodes);
}

async function chessAct(params) {
  const { turn } = state;
  chessChoice = { turn, from: null, promotion: null };
  await send('action', { ...params, turn });
  if (state.game === 'CHESS') GAMES.CHESS();
}

/** Fills the two seats in the options: two people if possible, or else a bot. */
function fillChessSeats() {
  const people = state.players.filter((player) => player.bot === null);
  const mine = people.find((player) => player.id === state.you);
  const rival = people.find((player) => player !== mine);
  const options = [...people.map((player) => [player.id, player.name]), ['BOT', T.aBot]];
  const fill = (id, value) => {
    $(id).replaceChildren(...options.map(([key, text]) => el('option', { value: key }, text)));
    $(id).value = value;
  };
  fill('chess-white', mine ? mine.id : 'BOT');
  fill('chess-black', rival ? rival.id : 'BOT');
}
