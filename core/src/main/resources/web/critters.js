'use strict';

const warScreen = newArena('CRITTERS');
const WEAPON_ICONS = {
  ROCKET: '🚀', GRENADE: '🥥', SPIT: '🦙', POTATO: '🥔', CORN: '🌽', DYNAMITE: '🧨', CONDOR: '🦅', QUAKE: '🌋', PORTAL: '🌀', TEA: '🧉',
};
/** What flies, when it is not the weapon itself. */
const SHOT_ICONS = { SPIT: '💦', CONDOR: '🪶' };
/** Weapons for which one touches a place, and those that need nothing. */
const PLACED_WEAPONS = ['CONDOR', 'PORTAL'];
const SPELLS = ['QUAKE', 'TEA'];
const WAR_WIDTH = 800;
const WAR_HEIGHT = 400;

/** The hill, with the holes already shown. */
const hill = { canvas: el('canvas', { width: WAR_WIDTH * 2, height: WAR_HEIGHT * 2 }), key: null, holes: 0 };
const aim = { angle: 45, power: 60, weapon: 'ROCKET', x: 400, turn: null };
const camera = { x: 400, y: 200, scale: 1, held: null };
const showing = { number: null, from: 0, event: null };

GAMES.CRITTERS = () => {
  const { info, strip, controls } = warScreen;
  const { seats, critters, actions, active, event } = state;
  const now = performance.now();
  if (event && event.number !== showing.number) {
    // What happened before the page was opened is not shown again.
    const fresh = showing.number !== null || state.fired;
    Object.assign(showing, { number: event.number, from: now, event: fresh ? event : null });
    if (event.weapon) camera.held = null;
  } else if (!event) Object.assign(showing, { number: 0, event: null });
  const key = `${state.table}/${state.team}/${active}/${state.secondsLeft > 0 && !state.fired ? 'aim' : 'wait'}`;
  if (aim.turn !== key) {
    if (!state.fired) {
      camera.held = null;
      if (actions) {
        aim.angle = critters[active].facing > 0 ? 45 : 135;
        aim.x = critters[active].x;
        if (!actions.includes(aim.weapon)) aim.weapon = 'ROCKET';
      }
    }
    aim.turn = key;
  }
  info.textContent = T.games.CRITTERS;
  const life = (seat) => critters.filter((critter) => critter.team === seat).reduce((sum, critter) => sum + critter.health, 0);
  strip.replaceChildren(seatStrip(seats, (_, seat) => `❤️ ${life(seat)}`, { acting: (_, seat) => state.phase === 'PLAYING' && seat === state.team, out: (_, seat) => !life(seat) }));

  if (state.phase === 'RESULT') {
    controls.replaceChildren(messageLine(state.winner ? T.champion(nameOf(state.winner)) : T.draw), endButtons());
    controls.dataset.key = '';
    return;
  }
  if (!actions) {
    controls.replaceChildren(messageLine(state.fired && state.actor === state.you ? '' : turnMessage()));
    controls.dataset.key = '';
    return;
  }
  // The buttons stay the same during a turn, because they may be held.
  const shown = `${key}/${aim.weapon}`;
  if (controls.dataset.key === shown) return;
  controls.dataset.key = shown;
  const weapons = el('div', { className: 'buttons weapons' }, ...Object.keys(WEAPON_ICONS).map((weapon) => {
    const button = el('button', { textContent: WEAPON_ICONS[weapon], disabled: !actions.includes(weapon) || (weapon === 'TEA' && critters[active].health >= 100), onclick: () => { aim.weapon = weapon; GAMES.CRITTERS(); } });
    button.setAttribute('aria-pressed', aim.weapon === weapon);
    button.setAttribute('aria-label', T.weapons[weapon]);
    return button;
  }));
  const slider = (name, min, max, label) => {
    const input = el('input', { type: 'range', min, max, value: name === 'angle' ? 180 - aim.angle : aim[name], id: `aim-${name}` });
    input.oninput = () => { aim[name] = name === 'angle' ? 180 - Number(input.value) : Number(input.value); };
    return el('label', { className: 'aim' }, el('span', {}, label), input);
  };
  const walk = (direction) => () => state.actions && play({ type: 'WALK', direction });
  controls.replaceChildren(weapons,
    hintLine(`${T.weapons[aim.weapon]} : ${T.weaponHints[aim.weapon]}`),
    ...(PLACED_WEAPONS.includes(aim.weapon) || SPELLS.includes(aim.weapon) ? [] : [slider('angle', -60, 240, T.angle), slider('power', 5, 100, T.power)]),
    el('div', { className: 'war-moves' }, holdButton('◀\uFE0E', T.left, walk(-1), 130), holdButton('▶\uFE0E', T.right, walk(1), 130),
      holdButton('⤴\uFE0E', T.jump, () => state.actions && play({ type: 'JUMP', direction: state.critters[state.active].facing })),
      el('button', { className: 'primary', textContent: T.fire, onclick: () => {
        play(PLACED_WEAPONS.includes(aim.weapon) ? { type: 'FIRE', weapon: aim.weapon, x: Math.round(aim.x) } : { type: 'FIRE', weapon: aim.weapon, angle: aim.angle, power: aim.power });
      } })));
};

/** Draws the hill again for a new game, and digs the holes that are due. */
function shapeHill(due) {
  const key = `${state.table}/${state.round}`;
  const context = hill.canvas.getContext('2d');
  if (hill.key !== key || hill.holes > due) {
    hill.key = key;
    hill.holes = 0;
    context.setTransform(2, 0, 0, 2, 0, 0);
    context.globalCompositeOperation = 'source-over';
    context.clearRect(0, 0, WAR_WIDTH, WAR_HEIGHT);
    const shape = (shift) => {
      context.beginPath();
      context.moveTo(0, WAR_HEIGHT);
      state.ground.forEach((y, i) => context.lineTo(i * 8, y + shift));
      context.lineTo(WAR_WIDTH, WAR_HEIGHT);
      context.closePath();
      context.fill();
    };
    context.fillStyle = '#5f9e46';
    shape(0);
    context.fillStyle = '#8a6238';
    shape(7);
    // A few stones.
    context.save();
    context.globalCompositeOperation = 'source-atop';
    context.fillStyle = '#755130';
    for (let i = 0; i < 160; i++) {
      context.beginPath();
      context.ellipse((i * 197) % WAR_WIDTH, 150 + ((i * 83) % 250), 4 + (i % 5), 3, 0, 0, 7);
      context.globalAlpha = 0.5;
      context.fill();
    }
    context.restore();
  }
  context.globalCompositeOperation = 'destination-out';
  for (; hill.holes < due; hill.holes++) {
    const [x, y, radius] = state.holes.slice(hill.holes * 3, hill.holes * 3 + 3);
    context.beginPath();
    context.arc(x, y, radius, 0, 7);
    context.fill();
  }
}

/** The place on a path of points at every 40 ms. */
function along(path, time) {
  const last = path.length / 2 - 1;
  const step = Math.max(0, Math.min(last, time / 40));
  const i = Math.min(Math.floor(step), last - 1);
  if (last < 1) return [path[0], path[1]];
  const part = step - i;
  return [path[i * 2] + (path[i * 2 + 2] - path[i * 2]) * part, path[i * 2 + 1] + (path[i * 2 + 3] - path[i * 2 + 1]) * part];
}

ARCADE.CRITTERS = (now) => {
  const { context, arena } = warScreen;
  if (!arena.clientHeight) return;
  const time = now - showing.from;
  const event = showing.event && time < showing.event.duration + 900 ? showing.event : null;
  const pending = event && event.weapon !== 'SPIT' ? event.blasts.filter(([, , , at]) => at > time).length : 0;
  shapeHill(state.holes.length / 3 - pending);

  const [w, h] = [arena.clientWidth, arena.clientHeight];
  fitArena(warScreen, w, h);
  camera.scale = Math.max(0.8, h / 340);
  const shots = event ? event.shots.filter((shot) => time >= shot.at && time < shot.at + (shot.path.length / 2) * 40) : [];
  const moving = event && event.moves.find((move) => time >= move.at && time < move.at + (move.path.length / 2) * 40);
  const actor = state.critters[state.active];
  let target = [actor.x, actor.y - 20];
  if (shots.length) target = along(shots[0].path, time - shots[0].at);
  else if (event && event.weapon) {
    const last = event.blasts[event.blasts.length - 1];
    if (moving) target = along(moving.path, time - moving.at);
    else if (last) target = last;
    else target = [camera.x, camera.y];
  }
  if (camera.held) target = camera.held;
  camera.x += (target[0] - camera.x) * 0.14;
  camera.y += (target[1] - camera.y) * 0.14;
  const [halfW, halfH] = [w / 2 / camera.scale, h / 2 / camera.scale];
  camera.x = Math.max(Math.min(halfW, 400) - 60, Math.min(WAR_WIDTH + 60 - Math.min(halfW, 400), camera.x));
  camera.y = Math.max(-80 + halfH, Math.min(WAR_HEIGHT - halfH, camera.y));

  context.fillStyle = '#a7d3e6';
  context.fillRect(0, 0, w, h);
  context.save();
  context.translate(w / 2, h / 2);
  context.scale(camera.scale, camera.scale);
  const shake = event && event.weapon === 'QUAKE' && time < 1300 ? Math.sin(time / 18) * 6 * (1 - time / 1300) : 0;
  context.translate(-camera.x + shake, -camera.y + shake / 2);
  context.drawImage(hill.canvas, 0, 0, WAR_WIDTH, WAR_HEIGHT);
  context.fillStyle = 'rgb(38 110 160 / .85)';
  context.fillRect(-400, state.water + Math.sin(now / 500) * 1.5, WAR_WIDTH + 800, 200);

  context.textAlign = 'center';
  context.textBaseline = 'middle';
  const blastEnd = event ? Math.max(0, ...event.blasts.map(([, , , at]) => at)) : 0;
  state.critters.forEach((critter, i) => {
    const move = event && event.moves.find((other) => other.critter === i);
    const damage = (event && event.damages.find(([hurt]) => hurt === i)?.[1]) || 0;
    const over = !move || time >= move.at + (move.path.length / 2) * 40;
    if (critter.health <= 0 && (!event || (!damage && !move) || (over && time > blastEnd + 500))) return;
    const [x, y] = move && !over ? along(move.path, time - move.at) : [critter.x, critter.y];
    const health = time < blastEnd || (move && !over) ? Math.max(0, Math.min(100, critter.health + damage)) : critter.health;
    drawCritter(context, critter, x, y, i === state.active && state.phase === 'PLAYING' && !state.fired, now);
    context.fillStyle = '#1c2526';
    drawLabel(context, String(health), x, y - 27, 10);
    if (damage && time > blastEnd && time < blastEnd + 1500) {
      context.fillStyle = damage > 0 ? '#c01818' : '#0b7a2e';
      drawLabel(context, `${damage > 0 ? '−' : '+'}${Math.abs(damage)}`, x, y - 38 - (time - blastEnd) / 60, 14);
    }
  });

  if (event) {
    for (const shot of shots) {
      const [x, y] = along(shot.path, time - shot.at);
      drawEmoji(context, event.weapon === 'CORN' && shot !== event.shots[0] ? '🍿' : SHOT_ICONS[event.weapon] || WEAPON_ICONS[event.weapon], x, y, 14);
    }
    if (event.weapon === 'CONDOR' && time < 2600) drawEmoji(context, '🦅', event.shots[2].path[0] - 260 + time / 4, Math.max(20, camera.y - halfH + 24), 34);
    if (event.weapon === 'PORTAL' && time < 1200) {
      const { path } = event.moves[0];
      for (const [x, y] of [path, path.slice(-2)]) drawEmoji(context, '🌀', x, y - 10, 20 + 14 * Math.sin((time / 1200) * Math.PI));
    }
    for (const [x, y, radius, at] of event.blasts) {
      const part = (time - at) / 420;
      if (part < 0 || part > 1) continue;
      for (const [size, color] of event.weapon === 'SPIT' ? [[1, '#5fb3d9'], [0.6, '#d6f1fb']] : [[1, '#e7501f'], [0.7, '#f5a524'], [0.4, '#fff3b8']]) {
        context.globalAlpha = 1 - part;
        context.fillStyle = color;
        context.beginPath();
        context.arc(x, y, radius * size * (0.5 + part * 0.6), 0, 7);
        context.fill();
      }
      context.globalAlpha = 1;
    }
  } else if (state.actions) {
    context.strokeStyle = '#c01818';
    context.lineWidth = 2.5;
    context.beginPath();
    if (SPELLS.includes(aim.weapon)) {
      // Nothing to aim at.
    } else if (PLACED_WEAPONS.includes(aim.weapon)) {
      for (const x of aim.weapon === 'PORTAL' ? [aim.x] : [aim.x - 60, aim.x + 60]) { context.moveTo(x, -100); context.lineTo(x, WAR_HEIGHT); }
      context.setLineDash([6, 6]);
      context.stroke();
      context.setLineDash([]);
    } else {
      const [dx, dy] = [Math.cos((aim.angle * Math.PI) / 180), -Math.sin((aim.angle * Math.PI) / 180)];
      const reach = 20 + aim.power * 0.6;
      const [x, y] = [actor.x + dx * reach, actor.y - 8 + dy * reach];
      context.moveTo(actor.x + dx * 12, actor.y - 8 + dy * 12);
      context.lineTo(x, y);
      context.moveTo(x - dx * 8 - dy * 6, y - dy * 8 + dx * 6);
      context.lineTo(x, y);
      context.lineTo(x - dx * 8 + dy * 6, y - dy * 8 - dx * 6);
      context.stroke();
    }
  }
  context.restore();

  // The wind pushes the rockets.
  context.fillStyle = '#1c2526';
  drawLabel(context, `${T.wind} ${state.wind < 0 ? '◀' : state.wind > 0 ? '▶' : ''} ${Math.abs(state.wind)}`, 52, 14, 15);
  if (state.phase === 'PLAYING' && !state.fired) {
    const left = Math.max(0, Math.ceil(state.secondsLeft - (now - warClock.at) / 1000));
    drawLabel(context, `⏱ ${left}`, w - 42, 14, 15);
  }
};

const warClock = { version: null, at: 0 };
{
  const render = GAMES.CRITTERS;
  GAMES.CRITTERS = () => {
    if (warClock.version !== state.version) Object.assign(warClock, { version: state.version, at: performance.now() });
    render();
  };
}

/** A guinea pig that stands on ([x], [y]), with a scarf in the color of its team. */
function drawCritter(context, { team, facing }, x, y, acting, now) {
  context.save();
  context.translate(x, y);
  context.scale(facing * 1.15, 1.15);
  const shape = (color, ...ellipse) => {
    context.fillStyle = color;
    context.beginPath();
    context.ellipse(...ellipse, 0, 0, 7);
    context.fill();
  };
  shape('#3d2a1c', -4, -1, 3, 1.6);
  shape('#3d2a1c', 4, -1, 3, 1.6);
  shape(['#c98b4b', '#8a5a34', '#d9b48a'][team % 3], 0, -7, 9.5, 6.5);
  shape('#f4ead8', 7, -9, 5, 4.6);
  shape('#8a5a34', 4.5, -13.5, 2.6, 2);
  shape('#1c2526', 8.5, -10, 1.1, 1.1);
  shape('#d98b8b', 11.8, -8.5, 1, 0.8);
  context.strokeStyle = SEAT_COLORS[team];
  context.lineWidth = 3.4;
  context.beginPath();
  context.moveTo(2.5, -13);
  context.lineTo(3, -2.5);
  context.stroke();
  context.restore();
  if (acting) {
    context.fillStyle = '#c01818';
    const top = y - 40 + Math.sin(now / 150) * 2;
    context.beginPath();
    context.moveTo(x - 5, top - 6);
    context.lineTo(x + 5, top - 6);
    context.lineTo(x, top);
    context.fill();
  }
}

// Dragging from the guinea pig aims, and anywhere else looks around.
{
  const { arena } = warScreen;
  let drag = null;
  const place = (event) => {
    const box = arena.getBoundingClientRect();
    return [(event.clientX - box.left - box.width / 2) / camera.scale + camera.x, (event.clientY - box.top - box.height / 2) / camera.scale + camera.y];
  };
  const setAim = ([x, y]) => {
    const actor = state.critters[state.active];
    const [dx, dy] = [x - actor.x, actor.y - 8 - y];
    if (Math.hypot(dx, dy) < 12) return;
    let angle = Math.round((Math.atan2(dy, dx) * 180) / Math.PI);
    if (angle < -60) angle += 360;
    aim.angle = Math.max(-60, Math.min(240, angle));
    aim.power = Math.max(5, Math.min(100, Math.round((Math.hypot(dx, dy) - 20) / 0.6)));
    if ($('aim-angle')) { $('aim-angle').value = 180 - aim.angle; $('aim-power').value = aim.power; }
  };
  arena.addEventListener('pointerdown', (event) => {
    if (!state || state.game !== 'CRITTERS') return;
    const from = place(event);
    const actor = state.critters[state.active];
    const aims = state.actions && !PLACED_WEAPONS.includes(aim.weapon) && !SPELLS.includes(aim.weapon) && Math.hypot(from[0] - actor.x, from[1] - actor.y + 8) < 34;
    drag = { aims, x: event.clientX, y: event.clientY, camera: [camera.x, camera.y], moved: false };
    arena.setPointerCapture(event.pointerId);
  });
  arena.addEventListener('pointermove', (event) => {
    if (!drag) return;
    if (drag.aims) { if (state.actions) setAim(place(event)); return; }
    const [dx, dy] = [event.clientX - drag.x, event.clientY - drag.y];
    if (Math.hypot(dx, dy) > 8) drag.moved = true;
    if (drag.moved) {
      camera.held = [drag.camera[0] - dx / camera.scale, drag.camera[1] - dy / camera.scale];
      [camera.x, camera.y] = camera.held;
    }
  });
  arena.addEventListener('pointerup', (event) => {
    if (drag && !drag.moved && !drag.aims && state.actions && PLACED_WEAPONS.includes(aim.weapon)) aim.x = Math.max(0, Math.min(WAR_WIDTH, place(event)[0]));
    drag = null;
  });
  arena.addEventListener('pointercancel', () => { drag = null; });
}
