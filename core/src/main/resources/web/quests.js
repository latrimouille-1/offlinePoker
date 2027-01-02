'use strict';

// The two games where everyone is on the same side: the lost city and the horde.

const ruinsScreen = newScreen('RUINS');
const hordeScreen = newScreen('HORDE');
const RUINS_ROLES = { WARRIOR: '🗡️', ARCHER: '🏹', HEALER: '🌿', SCOUT: '🔦', SHAMAN: '⚡' };
const BEAST_ICONS = { SPIDER: '🕷️', SNAKE: '🐍', JAGUAR: '🐆', MUMMY: '💀', STATUE: '🗿', SERPENT: '🐉' };
const CONTENT_ICONS = { CHEST: '🎁', SHRINE: '⛲', KEY: '🗝️', STAIRS: '🪜' };
const LOOT_ICONS = { BLADE: '⚔️', SHIELD: '🛡️', POTION: '🧪', HEART: '❤️', TORCH: '🔥', ENERGY: '✨' };
const TALENT_ICONS = { RUNNER: '👟', FIGHTER: '🥊', SHOOTER: '🎯', SCOUT: '🔎', SHADOW: '🥷', MEDIC: '🩺' };
const HORDE_WEAPONS = { PAN: '🍳', CROWBAR: '🔧', MACHETE: '🔪', AXE: '🪓', CHAINSAW: '🪚', PISTOL: '🔫', SUBMACHINE: '🔫', SHOTGUN: '💥', RIFLE: '🔭', MOLOTOV: '🍾' };
const ZOMBIE_ICONS = { WALKER: '🧟', RUNNER: '🏃', BRUTE: '🦍', GIANT: '👹' };
const DANGER_COLORS = ['#338ced', '#f3c969', '#e76624', '#d3302f'];

/** What the next tap on the map is for. */
let questPick = { turn: null, mode: null };

const hearts = (life, maximum) => (life > 0 ? `❤️${life}/${maximum}` : '💫');
const diceText = (dice) => (dice.length ? ` 🎲 ${dice.join(' ')}` : '');

/** Small discs for those who stand in a room, over its top. */
function questTokens(x, y, seats, out, size) {
  const step = Math.min(size * 2 + 2, (96 - size * 2) / Math.max(1, seats.length - 1));
  return seats.map((seat, i) => {
    const cx = x + 2 + size + i * step;
    const label = escapeText([...shortName(state.seats[seat])][0]);
    return `<circle cx="${cx}" cy="${y + size + 3}" r="${size}" fill="${SEAT_COLORS[seat]}" stroke="${out(seat) ? '#d3302f' : seat === state.seats.indexOf(state.actor) ? '#f3c969' : '#fff'}" stroke-width="${seat === state.seats.indexOf(state.actor) ? 5 : 2}" opacity="${out(seat) ? 0.6 : 1}"/><text x="${cx}" y="${y + size + 4}" fill="#fff" style="font-size:${size * 1.2}px">${label}</text>`;
  }).join('');
}

const escapeText = (text) => text.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`);

/** A map where the marked places can be tapped. */
function questMap(markup, size, className, onTap) {
  const map = picture(markup, `-4 -4 ${size * 100 + 8} ${size * 100 + 8}`, `board-map ${className}`);
  map.onclick = (event) => {
    const { place } = event.target.dataset;
    if (place !== undefined) onTap(Number(place));
  };
  return map;
}

const marked = (i, size, color) => `<rect x="${(i % size) * 100 + 5}" y="${Math.floor(i / size) * 100 + 5}" width="90" height="90" rx="10" fill="${color}" fill-opacity=".14" stroke="${color}" stroke-width="6" data-place="${i}"/>`;

function resetQuestPick() {
  if (questPick.turn !== state.turn) questPick = { turn: state.turn, mode: null };
}

/** Attacks at once if there is a single target, or else waits for a tap. */
const aimButton = (text, mode, targets, params) => {
  const button = el('button', {
    textContent: text, disabled: !targets.length, onclick: () => {
      if (targets.length === 1) play({ ...params, target: targets[0] });
      else {
        questPick.mode = questPick.mode === mode ? null : mode;
        GAMES[state.game]();
      }
    },
  });
  button.setAttribute('aria-pressed', questPick.mode === mode);
  return button;
};

GAMES.RUINS = () => {
  const { info, body, controls } = ruinsScreen;
  const { seats, party, actions, floor, floors, light, hasKey, news, phase } = state;
  resetQuestPick();
  info.textContent = `${T.floorOf(floor, floors)} · 🔥 ${light}${hasKey ? ' · 🗝️' : ''}`;
  body.replaceChildren(
    seatStrip(seats, (_, seat) => `${RUINS_ROLES[party[seat].role]} ${hearts(party[seat].life, party[seat].maximum)}`, { out: (_, seat) => party[seat].life <= 0 }),
    ruinsMap());
  body.firstChild.style.gridTemplateColumns = `repeat(${seats.length}, minmax(0, 1fr))`;
  const nodes = news.slice(-3).map((event) => hintLine(ruinsNews(event)));
  if (phase === 'RESULT') nodes.push(messageLine(state.won ? T.ruinsWon : light <= 0 ? T.ruinsDark : T.ruinsLost), endButtons());
  else {
    const mine = seats.indexOf(state.you);
    if (mine >= 0) {
      const { role, attack, armor, potions, energy } = party[mine];
      nodes.push(hintLine(`${RUINS_ROLES[role]} ${T.roles[role]}   ⚔️ ${attack} 🎲   🛡️ ${armor}   🧪 ${potions}   ✨ ${energy}   ·   ${T.rolePowers[role]}`));
    }
    nodes.push(messageLine(actions ? questPick.mode ? T.touchTarget : T.actionsLeft(state.actionsLeft) : turnMessage()));
    if (actions) {
      const { role } = party[mine];
      const buttons = [
        actions.descend && playButton(T.descend, { type: 'DESCEND' }, 'primary'),
        actions.targets.length > 0 && aimButton(`⚔️ ${T.attack}`, 'ATTACK', actions.targets, { type: 'ATTACK' }),
        actions.power && (role === 'ARCHER' ? aimButton(`✨ ${T.powers[role]}`, 'POWER', actions.targets, { type: 'POWER' }) : playButton(`✨ ${T.powers[role]}`, { type: 'POWER' })),
        actions.open && playButton(`${CONTENT_ICONS[actions.open]} ${T.openContent[actions.open]}`, { type: 'OPEN' }),
        actions.drink && playButton(`🧪 ${T.drink}`, { type: 'DRINK' }),
        ...actions.fallen.map((seat) => playButton(T.helpUp(shortName(seats[seat])), { type: 'RAISE', target: seat })),
        playButton(T.endTurn, { type: 'END' }),
      ].filter(Boolean);
      nodes.push(el('div', { className: 'quest-buttons' }, ...buttons));
    }
  }
  controls.replaceChildren(...nodes);
};

function ruinsMap() {
  const { rooms, size, party, monsters, actions } = state;
  const rows = [];
  rooms.forEach((room, i) => {
    const [x, y] = [(i % size) * 100, Math.floor(i / size) * 100];
    if (!room) {
      const near = [i - size, i + size, i % size ? i - 1 : -1, i % size < size - 1 ? i + 1 : -1].some((other) => rooms[other] && rooms[other].doors.includes(i));
      rows.push(`<rect x="${x + 6}" y="${y + 6}" width="88" height="88" rx="8" fill="${near ? '#3b4a3c' : '#24332c'}"/>${near ? `<text x="${x + 50}" y="${y + 50}" fill="#9fb59a" style="font-size:38px">?</text>` : ''}`);
      return;
    }
    rows.push(`<rect x="${x + 4}" y="${y + 4}" width="92" height="92" rx="6" fill="#cdb98c" stroke="#7d6a45" stroke-width="5"/>`);
    for (const door of room.doors) {
      const [dx, dy] = [(door % size) - (i % size), Math.floor(door / size) - Math.floor(i / size)];
      rows.push(`<rect x="${x + 50 + dx * 48 - (dx ? 7 : 16)}" y="${y + 50 + dy * 48 - (dy ? 7 : 16)}" width="${dx ? 14 : 32}" height="${dy ? 14 : 32}" fill="#e9dbb4"/>`);
    }
  });
  rooms.forEach((room, i) => {
    if (!room) return;
    const [x, y] = [(i % size) * 100, Math.floor(i / size) * 100];
    const inside = monsters.filter(([, place]) => place === i);
    if (room.content !== 'NOTHING') rows.push(`<text x="${x + 50}" y="${y + (inside.length ? 48 : 62)}" style="font-size:${inside.length ? 26 : 42}px">${CONTENT_ICONS[room.content]}</text>`);
    inside.slice(0, 4).forEach(([beast, , life], n, all) => {
      const cx = x + 50 + (n - (all.length - 1) / 2) * (all.length > 2 ? 24 : 40);
      const large = beast === 'SERPENT' ? 44 : all.length > 2 ? 26 : 34;
      rows.push(`<text x="${cx}" y="${y + 66}" style="font-size:${large}px">${BEAST_ICONS[beast]}</text><text x="${cx}" y="${y + 89}" class="beast-life">${life}</text>`);
    });
    rows.push(questTokens(x, y, party.map((_, seat) => seat).filter((seat) => party[seat].room === i), (seat) => party[seat].life <= 0, 15));
  });
  const aiming = Boolean(questPick.mode);
  if (actions) for (const i of aiming ? actions.targets : actions.moves) rows.push(marked(i, size, aiming ? '#ff5b4d' : '#fff2a8'));
  return questMap(rows.join(''), size, 'ruins', (target) => play({ type: questPick.mode || 'MOVE', target }));
}

function ruinsNews({ kind, seat, beast, value, dice, loot }) {
  const who = seat >= 0 ? shortName(state.seats[seat]) : '';
  return T.ruinsNews[kind](who, beast && `${BEAST_ICONS[beast]} ${T.beasts[beast]}`, value, loot && `${LOOT_ICONS[loot]} ${T.loot[loot]}`) + diceText(dice);
}

GAMES.HORDE = () => {
  const { info, body, controls } = hordeScreen;
  const { seats, team, actions, crates, danger, round, news, phase } = state;
  resetQuestPick();
  info.replaceChildren(`${T.roundNumber(round)} · 📦 ${4 - crates}/4 · `, el('span', { className: 'danger-level' }, T.dangers[danger]));
  info.lastChild.style.color = DANGER_COLORS[danger];
  body.replaceChildren(
    seatStrip(seats, (_, seat) => [`${TALENT_ICONS[team[seat].talent]}${seats.length > 4 ? (team[seat].life > 0 ? `❤️${team[seat].life}` : '💫') : ` ${hearts(team[seat].life, 3)}`}`, el('br'), el('span', { className: 'hint' }, T.points(team[seat].points))], { out: (_, seat) => team[seat].life <= 0 }),
    hordeMap());
  body.firstChild.style.gridTemplateColumns = `repeat(${seats.length}, minmax(0, 1fr))`;
  const nodes = news.slice(-2).map((event) => hintLine(hordeNews(event)));
  if (phase === 'RESULT') nodes.push(messageLine(state.won ? T.hordeWon : T.hordeLost), endButtons());
  else {
    const mine = seats.indexOf(state.you);
    if (mine >= 0) nodes.push(hintLine(`${TALENT_ICONS[team[mine].talent]} ${T.talents[team[mine].talent]}   ·   🩹 ${team[mine].bandages}`));
    nodes.push(messageLine(actions ? questPick.mode ? T.touchTarget : `${crates ? '' : `${T.goToExit} · `}${T.actionsLeft(state.actionsLeft)}` : turnMessage()));
    if (mine >= 0) {
      const weapons = team[mine].weapons.filter((weapon, i, all) => all.findIndex((other) => other.name === weapon.name) === i);
      nodes.push(el('div', { className: 'quest-weapons' }, ...weapons.map(({ name, dice, atLeast, damage, range, loud }) => {
        const button = aimButton('', name, actions ? actions.targets[name] : [], { type: 'ATTACK', weapon: name });
        button.append(el('strong', {}, `${HORDE_WEAPONS[name]} ${T.weapons[name]}`), el('small', {}, name === 'MOLOTOV' ? T.burnsAll : `${dice}🎲 ${atLeast}+ 💥${damage}${range ? ` ↔${range}` : ''}${loud ? ' 🔊' : ''}`));
        return button;
      })));
    }
    if (actions) {
      nodes.push(el('div', { className: 'quest-buttons' }, ...[
        actions.take && playButton(`📦 ${T.takeCrate}`, { type: 'TAKE' }, 'primary'),
        actions.search && playButton(`🔎 ${T.search}`, { type: 'SEARCH' }),
        ...actions.heal.map((seat) => playButton(team[seat].life > 0 ? T.bandage(shortName(seats[seat])) : T.helpUp(shortName(seats[seat])), { type: 'HEAL', target: seat })),
        playButton(T.endTurn, { type: 'END' }),
      ].filter(Boolean)));
    }
  }
  controls.replaceChildren(...nodes);
};

function hordeMap() {
  const { places, size, team, actions, exit, entrances } = state;
  const parts = [];
  places.forEach(({ building }, i) => {
    const [x, y] = [(i % size) * 100, Math.floor(i / size) * 100];
    parts.push(`<rect x="${x}" y="${y}" width="100" height="100" fill="${building < 0 ? (i === exit ? '#7ec48a' : '#9aa0a3') : '#d9c6a5'}" stroke="${building < 0 ? '#8a9093' : '#c4ae88'}" stroke-width="2"/>`);
    if (i === exit) parts.push(`<text x="${x + 50}" y="${y + 58}" opacity=".8" style="font-size:44px">🚁</text>`);
    else if (entrances.includes(i)) parts.push(`<text x="${x + 50}" y="${y + 58}" opacity=".35" style="font-size:44px">🕳️</text>`);
  });
  for (let building = 0; building < 4; building++) {
    parts.push(`<rect x="${100 + (building % 2) * 300}" y="${100 + Math.floor(building / 2) * 300}" width="200" height="200" fill="none" stroke="#5a4326" stroke-width="9"/>`);
  }
  places.forEach(({ building, doors, open }, i) => {
    if (building < 0) return;
    for (const door of doors) {
      const [dx, dy] = [(door % size) - (i % size), Math.floor(door / size) - Math.floor(i / size)];
      const [x, y] = [(i % size) * 100 + 50 + dx * 50, Math.floor(i / size) * 100 + 50 + dy * 50];
      parts.push(`<rect x="${x - (dx ? 8 : 24)}" y="${y - (dy ? 8 : 24)}" width="${dx ? 16 : 48}" height="${dy ? 16 : 48}" rx="3" fill="${open.includes(door) ? '#efe3c8' : '#b5382c'}"/>`);
    }
  });
  places.forEach(({ crate, zombies, noise }, i) => {
    const [x, y] = [(i % size) * 100, Math.floor(i / size) * 100];
    const kinds = Object.entries(zombies);
    if (crate) parts.push(`<text x="${x + 50}" y="${y + (kinds.length ? 44 : 60)}" style="font-size:${kinds.length ? 26 : 42}px">📦</text>`);
    if (noise) parts.push(`<text x="${x + 84}" y="${y + 16}" style="font-size:20px">🔊</text>`);
    const large = kinds.length > 2 ? 23 : kinds.length > 1 ? 28 : 36;
    kinds.forEach(([kind, count], n) => {
      const cx = x + (kinds.length === 1 ? 50 : 27 + (n % 2) * 48);
      const cy = y + (kinds.length > 2 ? 54 + Math.floor(n / 2) * 28 : 70);
      parts.push(`<text x="${cx}" y="${cy}" class="zombies" style="font-size:${large}px">${ZOMBIE_ICONS[kind]}${count > 1 ? count : ''}</text>`);
    });
    parts.push(questTokens(x, y, team.map((_, seat) => seat).filter((seat) => team[seat].place === i), (seat) => team[seat].life <= 0, 17));
  });
  if (actions) {
    if (questPick.mode) for (const i of actions.targets[questPick.mode]) parts.push(marked(i, size, '#d3302f'));
    else {
      for (const i of actions.moves) parts.push(marked(i, size, '#fffbe0'));
      for (const i of actions.doors) parts.push(marked(i, size, '#f08a24'));
    }
  }
  return questMap(parts.join(''), size, 'horde', (target) => play(
    questPick.mode ? { type: 'ATTACK', weapon: questPick.mode, target } : { type: actions.doors.includes(target) ? 'DOOR' : 'MOVE', target }));
}

function hordeNews({ kind, seat, value, dice, thing }) {
  const who = seat >= 0 ? shortName(state.seats[seat]) : '';
  const what = thing && (thing === 'BANDAGE' ? `🩹 ${T.bandageName}` : HORDE_WEAPONS[thing] && kind !== 'BITTEN' && kind !== 'FELL' ? `${HORDE_WEAPONS[thing]} ${T.weapons[thing]}` : ZOMBIE_ICONS[thing]);
  return T.hordeNews[kind](who, value, what) + diceText(dice);
}
