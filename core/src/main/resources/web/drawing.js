'use strict';

const drawScreen = newScreen('DRAWING');
const DRAW_COLORS = ['#1c2526', '#d83030', '#f08a24', '#f5d93a', '#2f9e4f', '#2b6fd0', '#8a4bb0', '#8b5a3c', '#f4a9b8', '#ffffff'];
const DRAW_WIDTHS = [8, 22, 60];

const drawParts = {
  head: el('div', { className: 'draw-head' }),
  form: el('form', { className: 'draw-form' }),
  canvas: el('canvas', { width: 1000, height: 1000, className: 'draw-canvas' }),
  foot: el('div', { className: 'draw-foot' }),
};
drawParts.input = el('input', { maxLength: 40, autocomplete: 'off', spellcheck: false });
drawParts.send = el('button', { className: 'primary' }, '➤');
drawParts.form.append(drawParts.input, drawParts.send);
drawScreen.body.append(drawParts.head, drawParts.form, drawParts.canvas, drawParts.foot);

const pen = { color: 0, width: 0, stroke: 1, points: null, queue: [], sending: false };
const drawContext = drawParts.canvas.getContext('2d');

const wordText = (word) => word[document.documentElement.lang] || word.fr;
const isDrawing = () => state.phase === 'DRAWING' && state.seats[state.drawer] === state.you;

GAMES.DRAWING = () => {
  const { head, form, canvas, foot, input } = drawParts;
  const { phase, seats, drawer } = state;
  const drawing = isDrawing();
  const artist = nameOf(seats[drawer]);
  drawScreen.info.textContent = T.drawInfo(state.turnNumber, state.turnCount);
  const strip = seatStrip(seats, (_, seat) => {
    const found = state.guessed.find((guess) => guess.seat === seat);
    return `${seat === drawer && phase !== 'RESULT' ? '✏️ ' : ''}${T.number(state.scores[seat])}${found ? ` +${found.points}` : ''}`;
  }, { acting: (_, seat) => seat === drawer && phase !== 'RESULT' });
  const word = state.word ? wordText(state.word) : state.hint ? [...wordText(state.hint)].join('\u2009') : '';
  head.replaceChildren(strip, el('div', { className: 'draw-word' }, el('strong', {}, word), phase === 'RESULT' ? '' : countdown()));

  const guessing = Boolean(state.actions) && phase === 'DRAWING';
  form.hidden = !guessing;
  input.placeholder = T.guessHere;
  canvas.hidden = phase === 'CHOOSING' || phase === 'RESULT';
  canvas.classList.toggle('mine', drawing);

  const nodes = [];
  if (phase === 'DRAWING' || phase === 'REVEAL') {
    nodes.push(...(drawing ? drawingTools() : [el('div', { className: 'draw-feed' }, ...state.feed.slice(-5).map(({ seat, text }) =>
      el('p', { className: text === null ? 'gain' : '' }, text === null ? T.foundIt(nameOf(seats[seat])) : `${shortName(seats[seat])} : ${text}`)))]));
    if (state.close) nodes.unshift(el('p', { className: 'gain' }, T.almost));
  }
  foot.replaceChildren(...nodes);

  const controls = [];
  if (phase === 'CHOOSING') {
    controls.push(messageLine(state.choices ? T.chooseWord : T.isChoosing(artist)));
    if (state.choices) controls.push(el('div', { className: 'stack' }, ...state.choices.map((choice, i) => playButton(wordText(choice), { type: 'CHOOSE', word: i }, 'primary'))));
  } else if (phase === 'REVEAL') controls.push(messageLine(T.wordWas(word)));
  else if (phase === 'RESULT') {
    const ranking = seats.map((id, seat) => ({ id, seat, score: T.number(state.scores[seat]) })).sort((a, b) => state.scores[b.seat] - state.scores[a.seat]);
    controls.push(rankingList(ranking), messageLine(T.champion(nameOf(ranking[0].id))), endButtons());
  } else if (!drawing && !guessing) controls.push(hintLine(state.word ? T.youFoundIt : T.drawsNow(artist)));
  if (state.isHost && (phase === 'DRAWING' || phase === 'CHOOSING') && !state.choices) {
    controls.push(el('button', { className: 'small', textContent: T.goOnWithoutWaiting, onclick: () => send('host/launch') }));
  }
  drawScreen.controls.replaceChildren(...controls);
};

drawParts.form.onsubmit = async (event) => {
  event.preventDefault();
  const text = drawParts.input.value.trim();
  if (!text) return;
  drawParts.input.value = '';
  await play({ type: 'GUESS', text });
};

function drawingTools() {
  const choice = (key, i, node) => {
    node.setAttribute('aria-pressed', pen[key] === i);
    node.onclick = () => { pen[key] = i; GAMES.DRAWING(); };
    return node;
  };
  return [
    el('div', { className: 'draw-colors' }, ...DRAW_COLORS.map((color, i) => {
      const node = el('button');
      node.setAttribute('aria-label', i === DRAW_COLORS.length - 1 ? T.eraser : T.color(i + 1));
      node.style.background = color;
      if (i === DRAW_COLORS.length - 1) node.textContent = '⌫';
      return choice('color', i, node);
    })),
    el('div', { className: 'buttons draw-tools' }, ...DRAW_WIDTHS.map((width, i) => {
      const dot = el('span', { className: 'pen-dot' });
      dot.style.width = dot.style.height = `${8 + i * 8}px`;
      const node = el('button', {}, dot);
      node.setAttribute('aria-label', T.penWidth(i + 1));
      return choice('width', i, node);
    }), el('button', { textContent: T.undo, onclick: () => queueStroke({ type: 'UNDO' }) }),
    el('button', { textContent: T.clear, onclick: () => queueStroke({ type: 'CLEAR' }) })),
  ];
}

// ---- The drawing ----

/** Draws a piece of line: its number, color and width, then its points. */
function drawPiece(piece) {
  const [, color, width, ...points] = piece;
  drawContext.strokeStyle = DRAW_COLORS[color] || DRAW_COLORS[0];
  drawContext.lineWidth = DRAW_WIDTHS[width] || DRAW_WIDTHS[0];
  drawContext.lineCap = 'round';
  drawContext.lineJoin = 'round';
  drawContext.beginPath();
  drawContext.moveTo(points[0], points[1]);
  if (points.length === 2) drawContext.lineTo(points[0] + 0.1, points[1]);
  for (let i = 2; i < points.length; i += 2) drawContext.lineTo(points[i], points[i + 1]);
  drawContext.stroke();
}

FRAMES.DRAWING = ({ fresh, strokes }) => {
  if (fresh) {
    drawContext.fillStyle = '#ffffff';
    drawContext.fillRect(0, 0, 1000, 1000);
  }
  for (const piece of strokes) drawPiece(piece.split(',').map(Number));
};

/** Sends the pieces one after the other, so that they arrive in order. */
async function queueStroke(params) {
  pen.queue.push(params);
  if (pen.sending) return;
  pen.sending = true;
  while (pen.queue.length) await sendLive(pen.queue.shift());
  pen.sending = false;
}

function penPoint(event) {
  const box = drawParts.canvas.getBoundingClientRect();
  const scale = (value, start, size) => Math.max(0, Math.min(1000, Math.round(((value - start) / size) * 1000)));
  return [scale(event.clientX, box.left, box.width), scale(event.clientY, box.top, box.height)];
}

function flushPen() {
  if (!pen.points || pen.points.length < 2) return;
  const piece = [pen.stroke, pen.color, pen.width, ...pen.points];
  queueStroke({ type: 'STROKE', points: piece.join() });
  // The next piece starts where this one ends.
  pen.points = pen.points.slice(-2);
  pen.sent = true;
}

drawParts.canvas.addEventListener('pointerdown', (event) => {
  if (!isDrawing()) return;
  event.preventDefault();
  drawParts.canvas.setPointerCapture(event.pointerId);
  pen.stroke = (pen.stroke + 1) % 1e6;
  pen.points = penPoint(event);
  pen.sent = false;
  drawPiece([pen.stroke, pen.color, pen.width, ...pen.points]);
});
drawParts.canvas.addEventListener('pointermove', (event) => {
  if (!pen.points) return;
  const before = pen.points.slice(-2);
  for (const step of event.getCoalescedEvents && event.getCoalescedEvents().length ? event.getCoalescedEvents() : [event]) {
    const [x, y] = penPoint(step);
    const [lastX, lastY] = pen.points.slice(-2);
    if (Math.abs(x - lastX) + Math.abs(y - lastY) > 4) pen.points.push(x, y);
  }
  drawPiece([pen.stroke, pen.color, pen.width, ...before, ...pen.points.slice(-2)]);
  if (pen.points.length > 200) flushPen();
});
for (const type of ['pointerup', 'pointercancel']) {
  drawParts.canvas.addEventListener(type, () => {
    if (pen.points && (pen.points.length > 2 || !pen.sent)) flushPen();
    pen.points = null;
  });
}
setInterval(() => { if (pen.points && pen.points.length > 2) flushPen(); }, 70);
