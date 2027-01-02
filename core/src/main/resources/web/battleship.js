'use strict';

const seaScreen = newScreen('BATTLESHIP');

/** The fleet being placed, before the game starts. */
let harbor = { table: null, ships: [], selected: 0 };

const shipCells = ({ cell, size, vertical }) => Array.from({ length: size }, (_, i) => cell + i * (vertical ? 10 : 1));
const shipFits = ({ cell, size, vertical }) => (vertical ? Math.floor(cell / 10) : cell % 10) + size <= 10;

GAMES.BATTLESHIP = () => {
  const { info, body, controls } = seaScreen;
  info.textContent = T.games.BATTLESHIP;
  const plays = [state.first, state.second].includes(state.you);
  const placing = state.phase === 'PLACING' && state.actions;
  if (placing) {
    const key = `${state.table}/${state.first}`;
    if (harbor.table !== key) harbor = { table: key, ships: state.grids[state.you].ships.map((ship) => ({ ...ship })), selected: 0 };
    body.replaceChildren(seaGrid(state.you, harbor.ships, tapHarbor, 'big'));
    controls.replaceChildren(messageLine(T.placeFleet), hintLine(T.placeFleetHint),
      buttonRow(el('button', { textContent: T.rotate, onclick: rotateShip }), el('button', { textContent: T.shuffle, onclick: shuffleFleet })),
      buttonRow(playButton(T.ready, {
        type: 'READY', fleet: harbor.ships.map(({ cell, size, vertical }) => `${cell}-${size}-${vertical ? 'v' : 'h'}`).join(),
      }, 'primary')));
    return;
  }
  const enemy = plays ? (state.you === state.first ? state.second : state.first) : state.second;
  const mine = plays ? state.you : state.first;
  const fire = (cell) => state.phase === 'PLAYING' && state.actions && play({ type: 'FIRE', cell });
  const title = (id) => el('p', { className: 'sea-title' }, el('strong', {}, nameOf(id)),
    el('span', { className: 'hint' }, ` ${T.shipsLeft(state.grids[id].left)}`));
  body.replaceChildren(title(enemy), seaGrid(enemy, state.grids[enemy].ships, fire, plays ? 'large' : 'medium'),
    title(mine), seaGrid(mine, state.grids[mine].ships, null, plays ? 'small' : 'medium'));
  let message = state.phase === 'PLACING' ? T.waitingFor(nameOf(state.actor)) : state.actions ? T.fireAt(nameOf(enemy)) : turnMessage();
  const shot = state.lastShot;
  const grid = shot && state.grids[shot.grid];
  const note = shot && (grid.hits.includes(shot.cell)
    ? (grid.sunk.some((ship) => shipCells(ship).includes(shot.cell)) ? T.shotSunk : T.shotHit) : T.shotMiss);
  if (state.phase === 'RESULT') message = T.champion(nameOf(state.winner));
  controls.replaceChildren(messageLine(message), ...(note ? [hintLine(note)] : []),
    ...(state.phase === 'RESULT' ? [endButtons(T.rematch, state.canContinue)] : []));
};

function seaGrid(id, ships, onTap, size) {
  const { hits, misses, sunk } = state.grids[id];
  const afloat = new Set(ships.flatMap(shipCells));
  const lost = new Set(sunk.flatMap(shipCells));
  const selected = onTap === tapHarbor ? new Set(shipCells(ships[harbor.selected])) : new Set();
  const last = state.lastShot && state.lastShot.grid === id ? state.lastShot.cell : -1;
  const grid = el('div', { className: `sea ${size}` }, ...Array.from({ length: 100 }, (_, i) => {
    const classes = ['water'];
    if (afloat.has(i)) classes.push('ship');
    if (selected.has(i)) classes.push('selected');
    if (lost.has(i)) classes.push('lost');
    if (i === last) classes.push('last');
    const node = el('button', { className: classes.join(' '), disabled: !onTap, onclick: () => onTap(i) },
      hits.includes(i) ? '✕' : misses.includes(i) ? '•' : '');
    node.setAttribute('aria-label', `${'ABCDEFGHIJ'[i % 10]}${Math.floor(i / 10) + 1}`);
    return node;
  }));
  return grid;
}

/** Puts a ship somewhere, unless it would leave the grid or meet another. */
function moveShip(ship) {
  const others = new Set(harbor.ships.filter((_, i) => i !== harbor.selected).flatMap(shipCells));
  if (!shipFits(ship) || shipCells(ship).some((cell) => others.has(cell))) return false;
  harbor.ships[harbor.selected] = ship;
  return true;
}

function tapHarbor(cell) {
  const tapped = harbor.ships.findIndex((ship) => shipCells(ship).includes(cell));
  if (tapped >= 0 && tapped !== harbor.selected) harbor.selected = tapped;
  else {
    const ship = harbor.ships[harbor.selected];
    // Near the edge, the ship is pushed back into the grid.
    const limit = 10 - ship.size;
    const row = ship.vertical ? Math.min(Math.floor(cell / 10), limit) : Math.floor(cell / 10);
    const column = ship.vertical ? cell % 10 : Math.min(cell % 10, limit);
    if (!moveShip({ ...ship, cell: row * 10 + column })) toast(T.noRoom);
  }
  GAMES.BATTLESHIP();
}

function rotateShip() {
  const ship = harbor.ships[harbor.selected];
  const limit = 10 - ship.size;
  const row = Math.floor(ship.cell / 10);
  const column = ship.cell % 10;
  const turned = { ...ship, vertical: !ship.vertical };
  turned.cell = ship.vertical ? row * 10 + Math.min(column, limit) : Math.min(row, limit) * 10 + column;
  if (!moveShip(turned)) toast(T.noRoom);
  GAMES.BATTLESHIP();
}

function shuffleFleet() {
  const ships = [];
  for (const { size } of harbor.ships) {
    for (;;) {
      const ship = { size, cell: Math.floor(Math.random() * 100), vertical: Math.random() < 0.5 };
      const taken = new Set(ships.flatMap(shipCells));
      if (shipFits(ship) && !shipCells(ship).some((cell) => taken.has(cell))) { ships.push(ship); break; }
    }
  }
  harbor.ships = ships;
  GAMES.BATTLESHIP();
}
