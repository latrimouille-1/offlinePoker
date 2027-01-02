'use strict';

const llamaScreen = newArena('LLAMAS');
const LOOK_KEY = 'casino-llama';
const WOOLS = ['#f6efe0', '#c99a62', '#6b4a35', '#3a3638', '#e7b6c4', '#9db7d6'];
const PONCHOS = [null, ['#d8342c', '#f3c969'], ['#2b6fd0', '#f4f1e6'], ['#2f9e4f', '#f3c969'], ['#8a4bb0', '#f4a9b8'], ['#f08a24', '#7a2b2b'], ['#1c2526', '#39b8d8'], ['#f4f1e6', '#d8342c']];
const LOOK_SIZES = [6, 8, 5, 5];

/** The drawing of a llama. Its legs are spread differently for each [step]. */
function llamaMarkup(look, step = 0) {
  const [wool, poncho, hat, extra] = [...look].map(Number);
  const color = WOOLS[wool];
  const legs = step ? 'M30 62l-9 24M38 62l6 24M62 62l-7 24M70 62l10 23' : 'M30 62v26M39 62v26M62 62v26M71 62v26';
  const cloth = PONCHOS[poncho];
  return `<g stroke-linecap="round" stroke-linejoin="round"><path d="${legs}" stroke="${color}" stroke-width="7" fill="none"/>
<path d="${legs}" stroke="#1c2526" stroke-width="7" stroke-dasharray="0 23.5 4 99" fill="none" opacity=".75"/>
<circle cx="18" cy="42" r="6" fill="${color}"/>
<path d="M72 48L76 18" stroke="${color}" stroke-width="14"/><ellipse cx="48" cy="50" rx="32" ry="17" fill="${color}"/>
<path d="M68 12q0-8 10-8h6q12 2 12 9 0 6-9 6H76z" fill="${color}"/><path d="M71 7L68-5l7 8zM78 5l0-12 6 11z" fill="${color}"/>
<circle cx="83" cy="10" r="2" fill="#1c2526"/><path d="M92 15h4" stroke="#1c2526" stroke-width="1.6"/>
${cloth ? `<path d="M30 34q18-6 36 0l3 22q-21 7-42 0z" fill="${cloth[0]}"/><path d="M29 42q19 6 38 0M28 50q20 6 40 0" stroke="${cloth[1]}" stroke-width="3.4" fill="none"/>` : ''}
${['', '<path d="M68 5q9-14 20-1z" fill="#d8342c"/><path d="M68 5q10-4 20-1" stroke="#f3c969" stroke-width="3" fill="none"/><path d="M70 6l-2 11" stroke="#d8342c" stroke-width="3"/><circle cx="78" cy="-7" r="3" fill="#f3c969"/>',
    '<path d="M60 4q18 6 36-2" stroke="#d9a441" stroke-width="5" fill="none"/><path d="M70 3q2-13 9-13t8 12z" fill="#d9a441"/><path d="M71 1q8 3 16-1" stroke="#a03030" stroke-width="3" fill="none"/>',
    '<path d="M69 4l-2-13 6 6 5-9 4 8 6-6 0 13z" fill="#f3c130" stroke="#a87b0c" stroke-width="1.2"/>',
    '<g fill="#e24d8b"><circle cx="72" cy="-1" r="4"/><circle cx="79" cy="-4" r="4"/><circle cx="76" cy="4" r="4"/></g><circle cx="76" cy="-1" r="2.6" fill="#f3c130"/>'][hat]}
${['', '<path d="M76 8h16" stroke="#1c2526" stroke-width="2"/><path d="M78 7h7v5q-4 3-7 0zM87 7h6v4q-3 3-6 0z" fill="#1c2526"/>',
    '<path d="M67 27q8 5 16 1" stroke="#d8342c" stroke-width="7" fill="none"/><path d="M68 30l-7 14" stroke="#d8342c" stroke-width="6"/>',
    '<path d="M67 32q7 5 13 1" stroke="#7a2b2b" stroke-width="3" fill="none"/><path d="M71 36q3-6 7 0l1 5h-9z" fill="#f3c130"/>',
    '<circle cx="68" cy="-5" r="3.4" fill="#39b8d8"/><circle cx="78" cy="-8" r="3.4" fill="#e24d8b"/><path d="M69 24l12 2" stroke="#39b8d8" stroke-width="3"/>'][extra]}</g>`;
}

const LLAMA_BOX = '8 -14 92 104';
const llamaImages = {};

function llamaImage(look, step) {
  const key = look + step;
  if (!llamaImages[key]) {
    llamaImages[key] = new Image();
    llamaImages[key].src = `data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="${LLAMA_BOX}" width="276" height="312">${llamaMarkup(look, step)}</svg>`)}`;
  }
  return llamaImages[key];
}

// ---- Before the race ----

let llamaLook = localStorage.getItem(LOOK_KEY);
if (!/^[0-5][0-7][0-4][0-4]$/.test(llamaLook || '')) llamaLook = '0110';

const llamaYard = el('div', { className: 'llama-yard' });
llamaScreen.body.append(llamaYard);

function changeLook(part, step) {
  const look = [...llamaLook].map(Number);
  look[part] = (look[part] + step + LOOK_SIZES[part]) % LOOK_SIZES[part];
  llamaLook = look.join('');
  localStorage.setItem(LOOK_KEY, llamaLook);
  play({ type: 'LOOK', look: llamaLook });
}

GAMES.LLAMAS = () => {
  const { arena, controls, info, strip } = llamaScreen;
  const getting = state.phase === 'READY';
  arena.hidden = getting;
  llamaYard.hidden = !getting;
  if (getting) {
    info.textContent = T.games.LLAMAS;
    controls.dataset.game = '';
    strip.replaceChildren();
    const mine = state.seats.indexOf(state.you);
    const choosing = Boolean(state.actions);
    const others = state.seats.map((id, seat) => [id, seat]).filter(([, seat]) => seat !== mine || !choosing);
    llamaYard.replaceChildren(
      ...(choosing ? [el('div', { className: 'llama-mirror' }, picture(llamaMarkup(llamaLook), LLAMA_BOX)),
        el('div', { className: 'llama-choices' }, ...T.llamaParts.map((name, part) => el('div', { className: 'stepper' },
          ...[-1, 1].map((step) => {
            const button = el('button', { textContent: step < 0 ? '◀\uFE0E' : '▶\uFE0E', onclick: () => changeLook(part, step) });
            button.setAttribute('aria-label', `${name} ${step < 0 ? '−' : '+'}`);
            return button;
          }).flatMap((button, i) => (i ? [el('span', {}, name), button] : [button])))))] : []),
      el('div', { className: 'llama-others' }, ...others.map(([id, seat]) => el('div', { className: state.ready[seat] ? 'ready' : '' },
        picture(llamaMarkup(state.looks[seat]), LLAMA_BOX), el('span', {}, `${state.ready[seat] ? '✓ ' : ''}${shortName(id)}`)))));
    const waiting = state.seats.filter((_, seat) => !state.ready[seat]).map(nameOf);
    controls.replaceChildren(...(choosing ? [playButton(T.ready, { type: 'READY', look: llamaLook }, 'primary')] : [messageLine(T.waitingForBets(waiting))]),
      ...(state.isHost && !choosing ? [el('button', { className: 'small', textContent: T.goOnWithoutWaiting, onclick: () => send('host/launch') })] : []));
    return;
  }
  renderArena(llamaScreen, {
    controls: [el('div', { className: 'llama-controls' },
      holdButton(`🦙\n${T.jump}`, T.jump, jumpLlama, 0, 'primary'), holdButton(`💦\n${T.spit}`, T.spit, () => useHerb('spit')), holdButton(`⚡\n${T.rush}`, T.rush, () => useHerb('rush')))],
    hint: T.llamaHint,
  });
  if (state.phase === 'RESULT') {
    const time = (seat) => (state.times[seat] ? T.seconds((state.times[seat] / 1000).toFixed(1)) : '–');
    controls.prepend(rankingList(state.ranking.slice(0, 4).map((seat) => ({ id: state.seats[seat], seat, score: time(seat) }))));
  }
};

// ---- The race ----

/** The llama of this phone. Distances are in decimeters, as on the server. */
let runner = { round: null };
let llamaFrame = null;

FRAMES.LLAMAS = (frame) => {
  if (!frame.runners) return;
  llamaFrame = { ...frame, at: performance.now() };
  const mine = state.seats.indexOf(state.you);
  const round = `${state.table}/${state.round}`;
  if (mine < 0 || frame.round !== state.round || state.phase !== 'PLAYING') return;
  if (runner.round !== round) {
    const x = frame.runners[mine][0];
    runner = {
      round, x, y: 0, vy: 0, speed: 85, slowUntil: 0, rushUntil: 0, herbs: 1, hits: frame.runners[mine][1],
      next: state.course.filter((value, i) => i % 2 === 0 && value < x).length, at: 0, sentAt: 0, note: '', noteUntil: 0, taken: new Set(),
    };
  }
  if (frame.runners[mine][1] > runner.hits) {
    runner.hits = frame.runners[mine][1];
    runner.slowUntil = performance.now() + 1500;
    llamaNote(T.spitOn);
  }
};

function llamaNote(text) {
  runner.note = text;
  runner.noteUntil = performance.now() + 1100;
}

const isRacing = () => state && state.game === 'LLAMAS' && state.phase === 'PLAYING' && runner.round && performance.now() >= arenaStart && runner.x < state.length;

function jumpLlama() {
  if (isRacing() && runner.y === 0) runner.vy = 105;
}

function useHerb(how) {
  if (!isRacing() || !runner.herbs) return;
  runner.herbs--;
  if (how === 'rush') runner.rushUntil = performance.now() + 1100;
  else {
    queueLive({ type: 'SPIT' });
    llamaNote('💦');
  }
}

function runLlama(now) {
  const seconds = Math.min(0.1, (now - (runner.at || now)) / 1000);
  runner.at = now;
  if (!isRacing()) return;
  runner.speed = Math.min(125, runner.speed + 4 * seconds);
  const pace = (now < runner.slowUntil ? runner.speed * 0.4 : runner.speed) + (now < runner.rushUntil ? 40 : 0);
  runner.x += pace * seconds;
  if (runner.vy || runner.y) {
    runner.y += runner.vy * seconds;
    runner.vy -= 285 * seconds;
    if (runner.y <= 0) { runner.y = 0; runner.vy = 0; }
  }
  const { course } = state;
  while (runner.next * 2 < course.length && course[runner.next * 2] < runner.x + 7) {
    const [x, kind] = [course[runner.next * 2], course[runner.next * 2 + 1]];
    const gone = x < runner.x - 6;
    if (kind === 3) {
      if (runner.y > 5) {
        runner.herbs = Math.min(3, runner.herbs + 1);
        runner.taken.add(runner.next);
      } else if (!gone) break;
    } else if (runner.y < [9, 6, 1.5][kind]) {
      runner.speed = 85;
      runner.slowUntil = now + 800;
      runner.rushUntil = 0;
      llamaNote(['🌵', '🪨', '💧'][kind].replace('🪨', '💥'));
      if (navigator.vibrate) navigator.vibrate(60);
    } else if (!gone) break;
    runner.next++;
  }
  if (now > runner.sentAt + 110 || runner.x >= state.length) {
    runner.sentAt = now;
    sendLive({ type: 'RUN', x: Math.round(runner.x) });
  }
}

ARCADE.LLAMAS = (now) => {
  if (state.phase === 'READY') return;
  const { context } = llamaScreen;
  const mine = state.seats.indexOf(state.you);
  showCountdown(llamaScreen, now);
  if (!llamaFrame || llamaFrame.runners.length !== state.seats.length) return;
  if (mine >= 0) runLlama(now);
  const since = state.phase === 'PLAYING' ? (now - llamaFrame.at) / 1000 : 0;
  const places = llamaFrame.runners.map(([x, , , , slow, done], seat) =>
    (seat === mine && runner.round ? runner.x : done || llamaFrame.elapsed < 0 ? x : x + Math.min(since, 0.3) * (slow ? 45 : 110)));
  const view = 190;
  const { arena } = llamaScreen;
  const height = Math.max(90, Math.min(165, (arena.clientHeight / arena.clientWidth) * view));
  fitArena(llamaScreen, view, height);
  const eye = (mine >= 0 ? places[mine] : Math.max(...places)) - 42;
  const floor = height - 34;

  context.fillStyle = '#8fc9e8';
  context.fillRect(0, 0, view, height);
  // Mountains far away, then closer hills.
  for (const [color, rate, size, peak] of [['#b9cbd8', 0.08, 95, 0.62], ['#7f9c86', 0.25, 62, 0.34]]) {
    context.fillStyle = color;
    context.beginPath();
    context.moveTo(0, floor);
    const start = Math.floor((eye * rate) / size) - 1;
    for (let i = start; i < start + view / size + 3; i++) {
      const x = i * size - eye * rate;
      context.lineTo(x, floor - 8);
      context.lineTo(x + size / 2, floor - Math.min(height, 130) * peak * (0.75 + 0.25 * Math.sin(i * 2.4)));
      context.lineTo(x + size, floor - 8);
    }
    context.lineTo(view, floor);
    context.fill();
  }
  context.fillStyle = '#c7a25f';
  context.fillRect(0, floor, view, 40);
  context.fillStyle = '#b28c49';
  for (let x = -((eye % 24) + 24) % 24; x < view; x += 24) context.fillRect(x, floor + 9, 12, 1.5);

  for (const [x, colors] of [[0, ['#fff', '#fff']], [state.length, ['#1c2526', '#fff']]]) {
    const at = x - eye + 10;
    if (at > -10 && at < view) for (let i = 0; i < 12; i++) { context.fillStyle = colors[i % 2]; context.fillRect(at + (i % 2 ? 0 : 3), floor + i * 2.9, 3, 2.9); context.fillRect(at + (i % 2 ? 3 : 0), floor + i * 2.9, 3, 2.9); }
  }
  context.textAlign = 'center';
  context.textBaseline = 'middle';
  for (let i = 0; i < state.course.length; i += 2) {
    const x = state.course[i] - eye;
    if (x < -15 || x > view + 15 || (runner.taken && mine >= 0 && runner.taken.has(i / 2))) continue;
    const kind = state.course[i + 1];
    if (kind === 0) drawEmoji(context, '🌵', x, floor - 1, 17);
    else if (kind === 1) {
      context.fillStyle = '#77716b';
      context.beginPath();
      context.ellipse(x, floor + 5, 8, 9, 0, Math.PI, 0);
      context.fill();
    } else if (kind === 2) {
      context.fillStyle = '#4a90c2';
      context.beginPath();
      context.ellipse(x, floor + 6, 11, 3, 0, 0, 7);
      context.fill();
    } else drawEmoji(context, '🌿', x, floor - 22, 12);
  }

  // One's own llama is in front of the others.
  const order = state.seats.map((_, seat) => seat).sort((a, b) => (a === mine) - (b === mine));
  for (const seat of order) {
    const x = places[seat] - eye;
    if (x < -25 || x > view + 25) continue;
    const own = seat === mine;
    const moving = state.phase === 'PLAYING' && llamaFrame.elapsed > 0 && places[seat] < state.length;
    const lane = own ? 0 : 6 + (seat % 4) * 4;
    const image = llamaImage(own ? llamaLook : state.looks[seat], moving && Math.floor(places[seat] / 13) % 2);
    const up = own ? runner.y || 0 : 0;
    context.globalAlpha = own ? 1 : 0.8;
    if (image.complete && image.naturalWidth) context.drawImage(image, x - 15, floor + 9 - 34 - up + lane, 30, 34);
    context.globalAlpha = 1;
    context.fillStyle = '#1c2526';
    if (!own) drawLabel(context, [...shortName(state.seats[seat])].slice(0, 8).join(''), x, floor - 28 + lane, 6);
  }
  if (mine >= 0) {
    context.fillStyle = '#1c2526';
    if (now < runner.noteUntil) drawLabel(context, runner.note, 62, floor - 48, 11);
    for (let i = 0; i < 3; i++) { context.globalAlpha = i < runner.herbs ? 1 : 0.25; drawEmoji(context, '🌿', 9 + i * 12, 24, 10); }
    context.globalAlpha = 1;
  }

  // The whole course, above.
  context.fillStyle = 'rgb(28 37 38 / .55)';
  context.fillRect(6, 9, view - 12, 2.5);
  for (const seat of order) {
    context.fillStyle = SEAT_COLORS[seat];
    context.strokeStyle = seat === mine ? '#fff' : '#1c2526';
    context.lineWidth = 1;
    context.beginPath();
    context.arc(6 + (view - 12) * Math.min(1, places[seat] / state.length), 10, 4, 0, 7);
    context.fill();
    context.stroke();
  }
};

llamaScreen.arena.addEventListener('pointerdown', jumpLlama);
document.addEventListener('keydown', (event) => {
  if (state && state.game === 'LLAMAS' && state.phase === 'PLAYING' && [' ', 'ArrowUp'].includes(event.key)) { event.preventDefault(); jumpLlama(); }
});
