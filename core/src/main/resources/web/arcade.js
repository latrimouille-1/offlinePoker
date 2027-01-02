'use strict';

// What the games that move all the time share, then the snakes and the bombs.

/** Draws each of these games, at every image of the screen. */
const ARCADE = {};

(function animate() {
  requestAnimationFrame(animate);
  if (state && ARCADE[state.game] && !document.hidden) ARCADE[state.game](performance.now());
})();

/** A screen with the scores, a canvas that fills the room left, and the controls. */
function newArena(game) {
  const screen = newScreen(game);
  const canvas = el('canvas');
  const text = el('p', { className: 'arena-text' });
  const arena = el('div', { className: 'arena' }, canvas, text);
  const strip = el('div');
  screen.body.append(strip, arena);
  return { ...screen, strip, arena, canvas, text, context: canvas.getContext('2d') };
}

/** Fits the canvas in its box, for a drawing of [width] by [height], and returns the scale. */
function fitArena({ arena, canvas, context }, width, height) {
  const scale = Math.min(arena.clientWidth / width, arena.clientHeight / height);
  const sharpness = Math.min(window.devicePixelRatio || 1, 2);
  const [w, h] = [Math.round(width * scale * sharpness), Math.round(height * scale * sharpness)];
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
    canvas.style.width = `${width * scale}px`;
    canvas.style.height = `${height * scale}px`;
  }
  context.setTransform(scale * sharpness, 0, 0, scale * sharpness, 0, 0);
  return scale;
}

let arenaStart = 0;
let arenaState = null;

/** Finds when the round starts. The same state may be drawn again later. */
function timeArena() {
  if (arenaState !== state) arenaStart = performance.now() + (state.startsIn || -5000);
  arenaState = state;
}
const arenaStarted = () => { timeArena(); return performance.now() >= arenaStart; };

/** What is common to the states of these games. Returns the seat of the player, or -1. */
function renderArena(screen, { alive = () => true, hint, controls = [] }) {
  const { info, strip, controls: bar } = screen;
  const { phase, seats, wins, winner } = state;
  timeArena();
  info.textContent = T.games[state.game];
  strip.replaceChildren(seatStrip(seats, (_, seat) => `🏆 ${wins[seat]}`, { acting: (id) => id === state.you, out: (_, seat) => !alive(seat) }));
  const mine = seats.indexOf(state.you);
  if (phase === 'RESULT') bar.replaceChildren(messageLine(winner ? T.champion(nameOf(winner)) : T.draw), endButtons());
  else if (!bar.dataset.game || bar.dataset.table !== `${state.table}/${state.round}`) {
    bar.replaceChildren(...(mine < 0 ? [hintLine(T.watching)] : [...controls, ...(hint ? [hintLine(hint)] : [])]));
  }
  // The buttons being held must not be replaced during the game.
  bar.dataset.game = phase === 'RESULT' ? '' : state.game;
  bar.dataset.table = `${state.table}/${state.round}`;
  return mine;
}

function showCountdown({ text }, now) {
  const left = state.phase === 'PLAYING' ? Math.ceil((arenaStart - now) / 1000) : 0;
  const shown = left > 0 ? String(Math.min(left, 3)) : left > -1 && state.phase === 'PLAYING' ? T.go : '';
  if (text.textContent !== shown) text.textContent = shown;
}

/** Calls [turn] with a direction when a finger slides or an arrow is pressed: 0 up, 1 right, 2 down, 3 left. */
function onSwipe(node, turn, distance = 22) {
  let from = null;
  node.addEventListener('pointerdown', (event) => { from = [event.clientX, event.clientY]; });
  node.addEventListener('pointermove', (event) => {
    if (!from) return;
    const [dx, dy] = [event.clientX - from[0], event.clientY - from[1]];
    if (Math.max(Math.abs(dx), Math.abs(dy)) < distance) return;
    turn(Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? 1 : 3) : dy > 0 ? 2 : 0);
    from = [event.clientX, event.clientY];
  });
  for (const type of ['pointerup', 'pointercancel']) node.addEventListener(type, () => { from = null; });
}

const ARROWS = { ArrowUp: 0, ArrowRight: 1, ArrowDown: 2, ArrowLeft: 3 };

/** A button that acts as soon as it is touched, and again while it is held if [every] is given. */
function holdButton(label, name, act, every = 0, className = '') {
  const node = el('button', { className: `hold ${className}` }, label);
  node.setAttribute('aria-label', name);
  let timer = null;
  const stop = () => { clearTimeout(timer); timer = null; };
  node.addEventListener('pointerdown', (event) => {
    event.preventDefault();
    stop();
    act();
    const again = () => { act(); timer = setTimeout(again, every); };
    if (every) timer = setTimeout(again, Math.max(every, 190));
  });
  for (const type of ['pointerup', 'pointercancel', 'pointerleave']) node.addEventListener(type, stop);
  node.addEventListener('contextmenu', (event) => event.preventDefault());
  return node;
}

// ---- Snakes ----

const snakeScreen = newArena('SNAKES');
let snakeFrames = { before: null, now: null, at: 0, gap: 150 };

GAMES.SNAKES = () => {
  const alive = (seat) => !snakeFrames.now || !arenaStarted() || snakeFrames.now.snakes[seat]?.length > 0;
  renderArena(snakeScreen, { hint: T.swipeToTurn, alive });
};

const turnSnake = (direction) => state.phase === 'PLAYING' && queueLive({ direction });
onSwipe($('snakes-screen'), turnSnake);

FRAMES.SNAKES = (frame) => {
  const now = performance.now();
  const died = snakeFrames.now && frame.snakes.some((cells, seat) => !cells.length && snakeFrames.now.snakes[seat]?.length);
  snakeFrames = { before: snakeFrames.now, now: frame, at: now, gap: Math.min(200, Math.max(80, now - snakeFrames.at)) };
  if (died) {
    if (navigator.vibrate && !frame.snakes[state.seats.indexOf(state.you)]?.length) navigator.vibrate(150);
    GAMES.SNAKES();
  }
};

ARCADE.SNAKES = (now) => {
  const { width, height } = state;
  const { context } = snakeScreen;
  const frame = snakeFrames.now;
  showCountdown(snakeScreen, now);
  if (!frame || frame.snakes.length !== state.seats.length) return;
  fitArena(snakeScreen, width, height);
  context.fillStyle = '#5b4632';
  context.fillRect(0, 0, width, height);
  context.fillStyle = '#2c7049';
  context.fillRect(frame.margin, frame.margin, width - 2 * frame.margin, height - 2 * frame.margin);
  context.fillStyle = '#f3c969';
  for (const cell of frame.food) {
    context.beginPath();
    context.arc((cell % width) + 0.5, Math.floor(cell / width) + 0.5, 0.38, 0, 7);
    context.fill();
  }
  const part = Math.min(1, (now - snakeFrames.at) / snakeFrames.gap);
  const place = (cell) => [(cell % width) + 0.5, Math.floor(cell / width) + 0.5];
  const between = (a, b) => a.map((value, i) => value + (b[i] - value) * part);
  frame.snakes.forEach((cells, seat) => {
    if (!cells.length) return;
    const before = snakeFrames.before?.snakes[seat];
    const points = cells.map(place);
    const moving = before && before.length && before[0] === cells[1];
    if (moving) {
      points[0] = between(points[1], points[0]);
      if (before[before.length - 1] !== cells[cells.length - 1]) points.push(between(place(before[before.length - 1]), points[points.length - 1]));
    }
    context.strokeStyle = SEAT_COLORS[seat];
    context.lineWidth = 0.78;
    context.lineCap = 'round';
    context.lineJoin = 'round';
    context.beginPath();
    context.moveTo(...points[0]);
    for (const point of points.slice(1)) context.lineTo(...point);
    context.stroke();
    // The eyes look where the snake goes.
    const [dx, dy] = cells.length > 1 ? place(cells[0]).map((value, i) => value - place(cells[1])[i]) : [1, 0];
    for (const side of [-1, 1]) {
      const [x, y] = [points[0][0] + dx * 0.12 - dy * 0.2 * side, points[0][1] + dy * 0.12 + dx * 0.2 * side];
      context.fillStyle = '#fff';
      context.beginPath();
      context.arc(x, y, 0.16, 0, 7);
      context.fill();
      context.fillStyle = '#111';
      context.beginPath();
      context.arc(x + dx * 0.06, y + dy * 0.06, 0.08, 0, 7);
      context.fill();
    }
    if (state.seats[seat] === state.you && state.phase === 'PLAYING' && now < arenaStart + 1500) {
      context.strokeStyle = '#fff';
      context.lineWidth = 0.15;
      context.beginPath();
      context.arc(points[0][0], points[0][1], 1.6, 0, 7);
      context.stroke();
    }
  });
};

// ---- Bombs ----

const bombScreen = newArena('BOMBS');
let bombFrame = null;

/** Where each player is drawn. It runs after the real place, so that the moves look smooth. */
let bombPlaces = [];
let bombDirection = -1;

GAMES.BOMBS = () => {
  const alive = (seat) => !bombFrame || !arenaStarted() || Boolean(bombFrame.people[seat]);
  const pad = el('div', { className: 'pad' }, ...['▲', '▶', '▼', '◀'].map((arrow, i) => el('span', { className: `arrow a${i}` }, `${arrow}\uFE0E`)));
  const steer = (event) => {
    const box = pad.getBoundingClientRect();
    const [x, y] = [event.clientX - box.left - box.width / 2, event.clientY - box.top - box.height / 2];
    if (Math.hypot(x, y) > 10) walkBomber(Math.abs(x) > Math.abs(y) ? (x > 0 ? 1 : 3) : y > 0 ? 2 : 0, pad);
  };
  pad.addEventListener('pointerdown', (event) => { pad.setPointerCapture(event.pointerId); steer(event); });
  pad.addEventListener('pointermove', (event) => { if (event.pressure > 0 || event.buttons) steer(event); });
  for (const type of ['pointerup', 'pointercancel']) pad.addEventListener(type, () => walkBomber(-1, pad));
  const bomb = holdButton('💣', T.dropBomb, () => queueLive({ type: 'BOMB' }), 0, 'bomb-button');
  renderArena(bombScreen, { alive, controls: [el('div', { className: 'bomb-controls' }, pad, bomb)] });
};

function walkBomber(direction, pad) {
  if (direction === bombDirection || state.phase !== 'PLAYING') return;
  bombDirection = direction;
  if (pad) pad.dataset.direction = direction;
  queueLive({ type: 'WALK', direction });
}

FRAMES.BOMBS = (frame) => {
  const died = bombFrame && frame.people.some((person, seat) => !person && bombFrame.people[seat]);
  if (bombFrame && navigator.vibrate && !frame.people[state.seats.indexOf(state.you)] && bombFrame.people[state.seats.indexOf(state.you)]) navigator.vibrate(200);
  bombFrame = frame;
  if (died) GAMES.BOMBS();
};

ARCADE.BOMBS = (now) => {
  const { width, height } = state;
  const { context } = bombScreen;
  showCountdown(bombScreen, now);
  if (!bombFrame || bombFrame.people.length !== state.seats.length) return;
  fitArena(bombScreen, width, height);
  context.fillStyle = '#7fa35a';
  context.fillRect(0, 0, width, height);
  context.textAlign = 'center';
  context.textBaseline = 'middle';
  const box = (x, y, color, edge, inset = 0.03) => {
    context.fillStyle = edge;
    context.fillRect(x + inset, y + inset, 1 - 2 * inset, 1 - 2 * inset);
    context.fillStyle = color;
    context.fillRect(x + inset + 0.06, y + inset + 0.04, 0.88 - 2 * inset, 0.8 - 2 * inset);
  };
  [...bombFrame.cells].forEach((kind, i) => {
    const [x, y] = [i % width, Math.floor(i / width)];
    if ((x + y) % 2) { context.fillStyle = '#769a52'; context.fillRect(x, y, 1, 1); }
    if (kind === '1') box(x, y, '#8d9499', '#5a6166', 0);
    else if (kind === '2') {
      box(x, y, '#c48a4b', '#8a5a2b');
      context.fillStyle = '#8a5a2b';
      context.fillRect(x + 0.1, y + 0.4, 0.8, 0.07);
    } else if (kind > '2') {
      box(x, y, '#fffdf6', '#d28e05', 0.1);
      drawEmoji(context, { 3: '💣', 4: '🔥', 5: '👟' }[kind], x + 0.5, y + 0.5, 0.55);
    }
  });
  for (const cell of bombFrame.falls) {
    context.fillStyle = `rgb(200 40 40 / ${0.25 + 0.2 * Math.sin(now / 90)})`;
    context.fillRect(cell % width, Math.floor(cell / width), 1, 1);
  }
  for (const cell of bombFrame.flames) {
    const [x, y] = [(cell % width) + 0.5, Math.floor(cell / width) + 0.5];
    for (const [size, color] of [[0.5, '#e7501f'], [0.38, '#f5a524'], [0.2, '#fff3b8']]) {
      context.fillStyle = color;
      context.beginPath();
      context.arc(x, y, size * (0.92 + 0.08 * Math.sin(now / 40 + cell)), 0, 7);
      context.fill();
    }
  }
  for (const [cell, left] of bombFrame.bombs) {
    drawEmoji(context, '💣', (cell % width) + 0.5, Math.floor(cell / width) + 0.5, 0.8 + 0.1 * Math.sin(now / (left < 800 ? 45 : 120)));
  }
  bombFrame.people.forEach((person, seat) => {
    if (!person) { bombPlaces[seat] = null; return; }
    const target = [person[0] / 100 + 0.5, person[1] / 100 + 0.5];
    const place = bombPlaces[seat];
    bombPlaces[seat] = place && Math.hypot(place[0] - target[0], place[1] - target[1]) < 1.5
      ? place.map((value, i) => value + (target[i] - value) * 0.4) : target;
    const [x, y] = bombPlaces[seat];
    context.fillStyle = 'rgb(0 0 0 / .25)';
    context.beginPath();
    context.ellipse(x, y + 0.36, 0.3, 0.1, 0, 0, 7);
    context.fill();
    context.fillStyle = SEAT_COLORS[seat];
    context.strokeStyle = state.seats[seat] === state.you ? '#fff' : '#1c2526';
    context.lineWidth = 0.07;
    context.beginPath();
    context.arc(x, y, 0.38, 0, 7);
    context.fill();
    context.stroke();
    context.fillStyle = '#fff';
    context.font = 'bold .5px system-ui';
    drawLabel(context, [...shortName(state.seats[seat])][0], x, y, 0.5);
  });
};

/** Very small fonts are not drawn well everywhere, so the text is drawn large, then reduced. */
function drawLabel(context, text, x, y, size, font = 'bold 40px system-ui') {
  context.save();
  context.translate(x, y);
  context.scale(size / 40, size / 40);
  context.font = font;
  context.fillText(text, 0, 3);
  context.restore();
}
const drawEmoji = (context, emoji, x, y, size) => { context.fillStyle = '#000'; drawLabel(context, emoji, x, y, size, '40px sans-serif'); };

document.addEventListener('keydown', (event) => {
  if (!state || !(event.key in ARROWS || event.key === ' ')) return;
  if (state.game === 'SNAKES' && event.key in ARROWS) turnSnake(ARROWS[event.key]);
  else if (state.game === 'BOMBS' && !event.repeat) event.key === ' ' ? queueLive({ type: 'BOMB' }) : walkBomber(ARROWS[event.key]);
  else return;
  event.preventDefault();
});
document.addEventListener('keyup', (event) => {
  if (state && state.game === 'BOMBS' && ARROWS[event.key] === bombDirection) walkBomber(-1);
});
