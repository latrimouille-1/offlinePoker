'use strict';

const ludoScreen = newScreen('LUDO');
const LUDO_COLORS = ['#338ced', '#e8b62c', '#0aac23', '#d83030'];

/** Turns a place of the first quarter of the board, as [row, column], to another corner. */
function turnPlace([row, column], corner) {
  return corner ? turnPlace([column, 14 - row], corner - 1) : [row, column];
}

const trackPlace = (cell) => {
  const step = cell % 14;
  return turnPlace(step <= 6 ? [6, step] : step <= 12 ? [12 - step, 6] : [0, 7], Math.floor(cell / 14));
};

/** Where a horse stands, for its corner, its number and its progress. */
function horsePlace(corner, horse, progress) {
  if (progress < 0) return turnPlace([1.5 + 2 * Math.floor(horse / 2), 1.5 + 2 * (horse % 2)], corner);
  if (progress > 55) return turnPlace([7, progress - 55], corner);
  return trackPlace((progress + corner * 14) % 56);
}

GAMES.LUDO = () => {
  const { info, body, controls } = ludoScreen;
  const { seats, corners, horses, actions, last } = state;
  info.textContent = T.games.LUDO;
  const home = (seat) => `${horses[seat].filter((progress) => progress === 61).length}/${horses[seat].length} 🏠`;
  const strip = seatStrip(seats, (_, seat) => home(seat));
  strip.querySelectorAll('.token').forEach((token, seat) => { token.style.background = LUDO_COLORS[corners[seat]]; });
  const targets = (actions && actions.moves) || [];
  const mine = seats.indexOf(state.you);

  const nodes = [];
  const put = (node, [row, column], size = 1) => {
    node.style.left = `${(column / 15) * 100}%`;
    node.style.top = `${(row / 15) * 100}%`;
    node.style.width = `${(size / 15) * 100}%`;
    node.style.height = node.style.width;
    nodes.push(node);
  };
  for (let corner = 0; corner < 4; corner++) {
    const stable = el('div', { className: 'stable' });
    stable.style.background = LUDO_COLORS[corner];
    const [row, column] = turnPlace([2.5, 2.5], corner);
    put(stable, [row - 2.5, column - 2.5], 6);
  }
  for (let cell = 0; cell < 56; cell++) {
    const node = el('div', { className: 'track' });
    if (cell % 14 === 0) node.style.background = LUDO_COLORS[cell / 14];
    put(node, trackPlace(cell));
  }
  for (let corner = 0; corner < 4; corner++) {
    for (let step = 1; step <= 6; step++) {
      const node = el('div', { className: 'track ladder' }, String(step));
      node.style.background = LUDO_COLORS[corner];
      put(node, turnPlace([7, step], corner));
    }
  }
  put(el('div', { className: 'track center' }, '🏠'), [7, 7]);
  for (const { to } of targets) put(el('div', { className: 'track-target' }), horsePlace(corners[mine], 0, to));
  horses.forEach((mounts, seat) => mounts.forEach((progress, horse) => {
    const movable = seat === mine && targets.some((move) => move.horse === horse);
    const node = el('button', {
      className: `horse${movable ? ' movable' : ''}${last && last.seat === seat && last.horse === horse ? ' moved' : ''}`,
      disabled: !movable, onclick: () => play({ type: 'MOVE', horse }),
    }, picture(CHESS_SHAPES[2] + '<path d="M10 39.5h25v-4.5H10z"/>', '6 3 33 38'));
    node.style.color = LUDO_COLORS[corners[seat]];
    node.setAttribute('aria-label', `${shortName(seats[seat])} ${horse + 1}`);
    const [row, column] = horsePlace(corners[seat], horse, progress);
    put(node, [row - 0.15, column - 0.15], 1.3);
  }));
  body.replaceChildren(strip, el('div', { className: 'ludo-board' }, ...nodes));

  const shown = state.die || (last && last.die);
  const line = [];
  if (shown) line.push(die(shown));
  let message = turnMessage();
  if (state.phase === 'RESULT') message = T.champion(nameOf(state.winner));
  else if (state.stuck) message = T.cannotMove(nameOf(seats[state.turnOf]));
  else if (actions && state.die) message = T.chooseHorse;
  const notes = last && last.victims.length ? [hintLine(T.sentHome(nameOf(seats[last.seat]), last.victims.map((seat) => nameOf(seats[seat]))))] : [];
  controls.replaceChildren(el('div', { className: 'ludo-status' }, ...line, messageLine(message)), ...notes,
    ...(state.phase === 'RESULT' ? [endButtons()] : actions && !state.die ? [buttonRow(playButton(T.rollOne, { type: 'ROLL' }, 'primary'))] : []));
};
