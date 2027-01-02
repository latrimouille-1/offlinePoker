'use strict';

/** Connect four, draughts and Reversi: a board, and moves that go through a list of cells. */
const DUEL_COLORS = { CONNECT_FOUR: ['red', 'yellow'], CHECKERS: ['white', 'black'], REVERSI: ['black', 'white'] };
let duelPath = { turn: null, cells: [] };

for (const game of Object.keys(DUEL_COLORS)) {
  const screen = newScreen(game);
  GAMES[game] = () => renderDuel(screen);
}

function duelDisc(piece) {
  const color = DUEL_COLORS[state.game][piece > 0 ? 0 : 1];
  return el('span', { className: `disc ${color}` }, Math.abs(piece) === 2 && '♛\uFE0E');
}

function renderDuel({ info, body, controls }) {
  if (duelPath.turn !== state.turn) duelPath = { turn: state.turn, cells: [] };
  info.textContent = T.games[state.game];
  // Draughts have a direction, so each player has their own side at the bottom.
  const flipped = state.game === 'CHECKERS' && state.you === state.second;
  const [top, bottom] = flipped || (state.game !== 'CHECKERS' && state.you === state.first) ? [state.first, state.second].sort((a) => (a === state.you ? 1 : -1)) : [state.second, state.first];
  const count = (id) => state.board.filter((piece) => (id === state.first ? piece > 0 : piece < 0)).length;
  const row = (id) => el('div', { className: `seat duel-seat${id === state.actor ? ' acting' : ''}${id === state.winner ? ' winner' : ''}` },
    el('span', { className: 'name' }, duelDisc(id === state.first ? 1 : -1), ` ${id === state.you ? `${nameOf(id)} (${T.you})` : nameOf(id)}`),
    state.game !== 'CONNECT_FOUR' && el('strong', {}, String(count(id))));
  body.replaceChildren(row(top), duelBoard(flipped), row(bottom));

  let message = turnMessage();
  if (state.phase === 'RESULT') message = state.winner ? T.champion(nameOf(state.winner)) : T.draw;
  const notes = [state.phase === 'PLAYING' && state.passed && T.skipped(nameOf(state.actor === state.first ? state.second : state.first)),
    state.phase === 'RESULT' && state.resigned && T.chessEnds.RESIGNATION,
    state.actions && state.mustTake && T.mustTake].filter(Boolean);
  const plays = [state.first, state.second].includes(state.you);
  controls.replaceChildren(messageLine(message), ...notes.map(hintLine),
    state.phase === 'RESULT' ? endButtons(T.rematch, state.canContinue)
      : plays ? buttonRow(el('button', { textContent: T.resign, onclick: () => confirm(T.confirmResign) && play({ type: 'RESIGN' }) }))
        : hintLine(T.watching));
}

function duelBoard(flipped) {
  const { columns } = state;
  const moves = (state.actions || []).map((code) => code.split('-').map(Number));
  const chosen = duelPath.cells;
  const open = moves.filter((move) => chosen.every((cell, i) => move[i] === cell));
  const targets = new Set(chosen.length ? open.flatMap((move) => [move[chosen.length], move[move.length - 1]]) : open.map((move) => move[0]));
  const cells = state.board.map((piece, i) => {
    const classes = ['cell'];
    if (state.game === 'CHECKERS') classes.push((Math.floor(i / 10) + i) % 2 ? 'dark' : 'light');
    if (chosen.includes(i)) classes.push('chosen');
    if (state.highlight.includes(i)) classes.push('line');
    if (state.lastMove && (state.lastMove.includes(i))) classes.push('last');
    if (targets.has(i) && state.game !== 'CONNECT_FOUR') classes.push('open');
    const node = el('button', { className: classes.join(' '), onclick: () => tapDuel(i) }, piece !== 0 && duelDisc(piece));
    node.setAttribute('aria-label', `${Math.floor(i / columns) + 1}-${(i % columns) + 1}${piece ? ` ${T.discs[DUEL_COLORS[state.game][piece > 0 ? 0 : 1]]}` : ''}`);
    return node;
  });
  if (flipped) cells.reverse();
  const board = el('div', { className: `duel-board ${state.game.toLowerCase()}-board` }, ...cells);
  board.style.gridTemplateColumns = `repeat(${columns}, minmax(0, 1fr))`;
  return board;
}

function tapDuel(cell) {
  if (!state.actions) return;
  const moves = state.actions.map((code) => code.split('-').map(Number));
  if (state.game !== 'CHECKERS') {
    // In connect four, the whole column can be tapped.
    const move = moves.find((to) => (state.game === 'CONNECT_FOUR' ? to[0] % 7 === cell % 7 : to[0] === cell));
    if (move) play({ type: 'MOVE', move: move.join('-') });
    return;
  }
  const chosen = duelPath.cells;
  const open = moves.filter((move) => chosen.length && chosen.every((other, i) => move[i] === other));
  const ends = open.filter((move) => move[move.length - 1] === cell);
  if (ends.length === 1 || ends.some((move) => move.length === chosen.length + 1)) {
    const move = ends.find((other) => other.length === chosen.length + 1) || ends[0];
    duelPath.cells = [];
    play({ type: 'MOVE', move: move.join('-') });
    return;
  }
  if (open.some((move) => move[chosen.length] === cell)) chosen.push(cell);
  else duelPath.cells = moves.some((move) => move[0] === cell) && cell !== chosen[0] ? [cell] : [];
  GAMES.CHECKERS();
}
