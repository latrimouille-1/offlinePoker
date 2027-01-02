'use strict';

const blocksScreen = newArena('BLOCKS');
const BLOCK_COLORS = ['', '#39b8d8', '#f3c130', '#9a5fd0', '#3db05a', '#dd4040', '#3b73d9', '#ee8b2d', '#7d868b'];
const BLOCK_SHAPES = [[[0, 1], [1, 1], [2, 1], [3, 1]], [[1, 0], [2, 0], [1, 1], [2, 1]], [[1, 0], [0, 1], [1, 1], [2, 1]],
  [[1, 0], [2, 0], [0, 1], [1, 1]], [[0, 0], [1, 0], [1, 1], [2, 1]], [[0, 0], [0, 1], [1, 1], [2, 1]], [[2, 0], [0, 1], [1, 1], [2, 1]]];

/** The game of this phone: the blocks that lie, the piece that falls, and the next ones. */
let blocks = { round: null };
let blocksFrame = null;

GAMES.BLOCKS = () => {
  const alive = (seat) => !blocksFrame || !arenaStarted() || blocksFrame.alive[seat];
  const buttons = el('div', { className: 'block-controls' },
    holdButton('◀\uFE0E', T.left, () => slideBlock(-1), 60), holdButton('▶\uFE0E', T.right, () => slideBlock(1), 60),
    holdButton('⟳', T.rotate, turnBlock), holdButton('▼\uFE0E', T.down, () => lowerBlock(), 45), holdButton('⤓', T.drop, dropBlock));
  renderArena(blocksScreen, { alive, controls: [buttons] });
};

FRAMES.BLOCKS = (frame) => {
  const lost = blocksFrame && frame.alive.some((alive, seat) => !alive && blocksFrame.alive[seat]);
  blocksFrame = { ...frame, table: state.table, at: performance.now() };
  if (lost) GAMES.BLOCKS();
};

/** Starts a game, or goes on with it after the page was loaded again. */
function beginBlocks() {
  const frame = blocksFrame;
  const mine = state.seats.indexOf(state.you);
  const round = `${state.table}/${state.round}`;
  if (state.phase === 'PLAYING' && mine >= 0 && blocks.round !== round && `${frame.table}/${frame.round}` === round) {
    blocks = {
      round, cells: [...frame.boards[mine]].map(Number), raised: frame.raised, bag: [], piece: null, over: !frame.alive[mine],
      fallsAt: 0, startedAt: frame.at - frame.elapsed, saidAt: 0,
    };
  }
}

const blockCells = (piece) => piece.squares.map(([x, y]) => [piece.x + x, piece.y + y]);
const blockFits = (piece) => blockCells(piece).every(([x, y]) => x >= 0 && x < 10 && y < 20 && (y < 0 || !blocks.cells[y * 10 + x]));
const blocksRun = () => state && state.game === 'BLOCKS' && state.phase === 'PLAYING' && blocks.piece && !blocks.over;

function nextShape() {
  // Every shape comes once before any comes back.
  while (blocks.bag.length < 2) {
    const shapes = [0, 1, 2, 3, 4, 5, 6];
    while (shapes.length) blocks.bag.push(shapes.splice(Math.floor(Math.random() * shapes.length), 1)[0]);
  }
  return blocks.bag.shift();
}

function newBlock(now) {
  const shape = nextShape();
  const piece = { shape, squares: BLOCK_SHAPES[shape], x: 3, y: -1 };
  blocks.piece = piece;
  blocks.fallsAt = now + fallDelay(now);
  if (!blockFits(piece)) {
    blocks.over = true;
    blocks.piece = null;
    queueLive({ type: 'OVER' });
    if (navigator.vibrate) navigator.vibrate(200);
  }
}

const fallDelay = (now) => Math.max(70, 800 * 0.84 ** ((now - blocks.startedAt) / 20000));

function tryBlock(change) {
  if (!blocksRun()) return false;
  const moved = { ...blocks.piece, ...change };
  if (!blockFits(moved)) return false;
  blocks.piece = moved;
  return true;
}

const slideBlock = (step) => blocksRun() && tryBlock({ x: blocks.piece.x + step });

function turnBlock() {
  if (!blocksRun() || blocks.piece.shape === 1) return;
  const size = blocks.piece.shape === 0 ? 3 : 2;
  const squares = blocks.piece.squares.map(([x, y]) => [size - y, x]);
  // Next to a wall or another block, the piece is pushed a little.
  for (const [dx, dy] of [[0, 0], [-1, 0], [1, 0], [0, -1], [-2, 0], [2, 0]]) {
    if (tryBlock({ squares, x: blocks.piece.x + dx, y: blocks.piece.y + dy })) return;
  }
}

function lowerBlock(now = performance.now()) {
  if (!blocksRun()) return;
  if (tryBlock({ y: blocks.piece.y + 1 })) blocks.fallsAt = now + fallDelay(now);
  else lockBlock(now);
}

function dropBlock() {
  if (!blocksRun()) return;
  while (tryBlock({ y: blocks.piece.y + 1 }));
  lockBlock(performance.now());
}

function lockBlock(now) {
  for (const [x, y] of blockCells(blocks.piece)) if (y >= 0) blocks.cells[y * 10 + x] = blocks.piece.shape + 1;
  const rows = Array.from({ length: 20 }, (_, y) => blocks.cells.slice(y * 10, y * 10 + 10)).filter((row) => row.includes(0));
  const lines = 20 - rows.length;
  while (rows.length < 20) rows.unshift(Array(10).fill(0));
  let crushed = false;
  // Clearing rows protects from those of the others, until the next piece.
  if (!lines) {
    for (; blocks.raised < blocksFrame.received.length; blocks.raised++) {
      if (rows.shift().some(Boolean)) crushed = true;
      rows.push(Array.from({ length: 10 }, (_, x) => (x === blocksFrame.received[blocks.raised] ? 0 : 8)));
    }
  }
  blocks.cells = rows.flat();
  queueLive({ type: 'LOCK', board: blocks.cells.join(''), lines, raised: blocks.raised });
  blocks.saidAt = now;
  if (crushed) {
    blocks.over = true;
    blocks.piece = null;
    queueLive({ type: 'OVER' });
  } else newBlock(now);
}

ARCADE.BLOCKS = (now) => {
  const { context } = blocksScreen;
  showCountdown(blocksScreen, now);
  if (!blocksFrame || blocksFrame.boards.length !== state.seats.length) return;
  beginBlocks();
  const mine = state.seats.indexOf(state.you);
  if (mine >= 0 && state.phase === 'PLAYING' && now >= arenaStart && blocks.round && !blocks.over) {
    if (!blocks.piece) newBlock(now);
    else if (now >= blocks.fallsAt) lowerBlock(now);
    if (now > blocks.saidAt + 4000) {
      blocks.saidAt = now;
      queueLive({ type: 'HERE' });
    }
  }
  const others = state.seats.map((_, seat) => seat).filter((seat) => seat !== mine);
  // One's own board is large, with the others on its right.
  const columns = others.length > 4 ? 2 : 1;
  const rows = Math.ceil(others.length / columns);
  const small = Math.min(0.4, 19 / (rows * 23));
  const width = mine < 0 ? 16 : 10.5 + columns * 10.6 * Math.max(small, 0.24);
  fitArena(blocksScreen, width, 20);
  context.clearRect(0, 0, width, 20);
  if (mine >= 0) {
    drawBlocks(context, blocks.cells || [...blocksFrame.boards[mine]], 0, 0, 1, blocks.over);
    if (blocks.piece) {
      const ghost = { ...blocks.piece };
      while (blockFits({ ...ghost, y: ghost.y + 1 })) ghost.y++;
      context.globalAlpha = 0.28;
      for (const [x, y] of blockCells(ghost)) drawBlock(context, x, y, 1, ghost.shape + 1);
      context.globalAlpha = 1;
      for (const [x, y] of blockCells(blocks.piece)) if (y >= 0) drawBlock(context, x, y, 1, blocks.piece.shape + 1);
    }
    const pending = blocksFrame.received.length - (blocks.raised || 0);
    context.fillStyle = '#eb4a3b';
    if (pending > 0) context.fillRect(10.05, 20 - Math.min(20, pending), 0.25, Math.min(20, pending));
  }
  const left = mine < 0 ? 0.2 : 10.6;
  context.textAlign = 'center';
  context.textBaseline = 'middle';
  let top = 0;
  if (mine >= 0 && blocks.bag && blocks.bag.length) {
    const size = (width - left) / 5;
    for (const [x, y] of BLOCK_SHAPES[blocks.bag[0]]) drawBlock(context, left + (x + 0.5) * size, 0.3 + y * size, size, blocks.bag[0] + 1);
    top = 2.4;
  }
  const size = Math.min((width - left) / columns / 10.4, (20 - top) / rows / 23);
  others.forEach((seat, i) => {
    const [x, y] = [left + (i % columns) * 10.4 * size, top + Math.floor(i / columns) * 23 * size];
    context.fillStyle = SEAT_COLORS[seat];
    context.fillRect(x, y, 10 * size, 2.2 * size);
    context.fillStyle = '#fff';
    drawLabel(context, `${[...shortName(state.seats[seat])].slice(0, 5).join('')} ${blocksFrame.lines[seat]}`, x + 5 * size, y + 1.1 * size, 1.7 * size);
    drawBlocks(context, [...blocksFrame.boards[seat]], x, y + 2.4 * size, size, !blocksFrame.alive[seat]);
  });
};

function drawBlock(context, x, y, size, kind) {
  context.fillStyle = BLOCK_COLORS[kind];
  context.fillRect(x, y, size * 0.96, size * 0.96);
  context.fillStyle = 'rgb(255 255 255 / .28)';
  context.fillRect(x, y, size * 0.96, size * 0.14);
}

function drawBlocks(context, cells, left, top, size, over) {
  context.fillStyle = '#0a1f1d';
  context.fillRect(left, top, 10 * size, 20 * size);
  context.globalAlpha = over ? 0.35 : 1;
  cells.forEach((kind, i) => { if (Number(kind)) drawBlock(context, left + (i % 10) * size, top + Math.floor(i / 10) * size, size, Number(kind)); });
  context.globalAlpha = 1;
}

// A tap turns the piece, sliding sideways moves it, and sliding down quickly drops it.
{
  const { arena } = blocksScreen;
  let touch = null;
  arena.addEventListener('pointerdown', (event) => { touch = { x: event.clientX, y: event.clientY, from: event.clientY, at: performance.now(), moved: false }; });
  arena.addEventListener('pointermove', (event) => {
    if (!touch) return;
    const size = arena.clientHeight / 20;
    while (Math.abs(event.clientX - touch.x) > size) {
      const step = Math.sign(event.clientX - touch.x);
      slideBlock(step);
      touch.x += step * size;
      touch.moved = true;
    }
    if (event.clientY - touch.y > size * 1.2) {
      touch.y += size * 1.2;
      if (performance.now() - touch.at > 220) lowerBlock();
      touch.moved = true;
    }
  });
  arena.addEventListener('pointerup', (event) => {
    if (!touch) return;
    if (!touch.moved) turnBlock();
    else if (event.clientY - touch.from > 60 && performance.now() - touch.at < 260) dropBlock();
    touch = null;
  });
  arena.addEventListener('pointercancel', () => { touch = null; });
  document.addEventListener('keydown', (event) => {
    if (!blocksRun()) return;
    const act = { ArrowLeft: () => slideBlock(-1), ArrowRight: () => slideBlock(1), ArrowUp: turnBlock, ArrowDown: () => lowerBlock(), ' ': dropBlock }[event.key];
    if (act) { event.preventDefault(); act(); }
  });
}
