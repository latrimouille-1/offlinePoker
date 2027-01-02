'use strict';

// What the screens of the newer games share.

/** Creates the screen of a game: a header, a body and controls. */
function newScreen(game) {
  const name = game.toLowerCase();
  const info = el('span');
  const help = el('button', { className: 'small open-help', textContent: '?', onclick: () => openSheet(state.game, false) });
  const menu = el('button', { className: 'small open-menu', onclick: openMenu });
  menu.dataset.text = 'menu';
  const body = el('section', { className: `stage ${name}-stage` });
  const controls = el('section', { className: 'controls' });
  document.body.insertBefore(
    el('main', { id: `${name}-screen`, className: 'screen game-screen', hidden: true }, el('header', { className: 'top' }, info, help, menu), body, controls),
    $('menu'));
  return { info, body, controls };
}

/** Plays a move, and draws the game again if it is refused. */
async function play(params) {
  const { turn, game } = state;
  const done = await send('action', { ...params, turn });
  if (state.game === game) GAMES[game]();
  return done;
}

const playButton = (textContent, params, className = '', disabled = false) =>
  el('button', { textContent, className, disabled, onclick: () => play(params) });
const buttonRow = (...buttons) => el('div', { className: 'buttons' }, ...buttons);
const messageLine = (text) => el('p', { className: 'message', role: 'status' }, text);
const hintLine = (text) => el('p', { className: 'hint' }, text);

/** "Your turn", or who everybody is waiting for. */
function turnMessage() {
  if (state.actions) return T.yourTurn;
  const actor = state.players.find((player) => player.id === state.actor);
  if (!actor) return '';
  return actor.connected || actor.bot !== null ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name);
}

/** The buttons shown once a game is over. */
const endButtons = (label = T.newGame, canContinue = true) => buttonRow(
  state.isHost && hallButton(),
  canContinue && el('button', { className: 'primary', textContent: label, onclick: () => send('next') }));

const SEAT_COLORS = ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'];

/** Without the robot of the bots, for the places where space is short. */
const shortName = (id) => nameOf(id).replace(/^🤖\s*/u, '');

function seatToken(seat, id = state.seats[seat].id || state.seats[seat]) {
  const node = el('span', { className: 'token' }, [...shortName(id)][0]);
  node.style.background = SEAT_COLORS[seat];
  return node;
}

/** Everyone at the table, in one or two rows. Each seat has a text, and maybe something to open. */
function seatStrip(ids, text, { acting = (id) => id === state.actor, out = () => false, onclick } = {}) {
  const strip = el('div', { className: 'es-players' }, ...ids.map((id, seat) =>
    el('button', { className: `es-seat${acting(id, seat) ? ' acting' : ''}${out(id, seat) ? ' out' : ''}`, disabled: !onclick, onclick: () => onclick(seat) },
      el('span', { className: 'name' }, seatToken(seat, id), ` ${shortName(id)}`),
      el('span', {}, ...[text(id, seat)].flat()))));
  strip.style.gridTemplateColumns = `repeat(${ids.length > 4 ? 4 : ids.length}, minmax(0, 1fr))`;
  return strip;
}

/** The final scores, best first. */
const rankingList = (rows) => el('ol', { className: 'es-ranking ranking' }, ...rows.map(({ id, seat, score }) =>
  el('li', {}, el('span', { className: 'name' }, seatToken(seat, id), ` ${shortName(id)}`), el('strong', {}, score))));

function picture(markup, viewBox, className = '') {
  const node = el('span', { className });
  // Only used with markup built from constants and numbers.
  node.innerHTML = `<svg viewBox="${viewBox}">${markup}</svg>`;
  return node;
}
