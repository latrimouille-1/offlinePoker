'use strict';

const valleyScreen = newScreen('VALLEY');
const CROP_ICONS = { CORN: '🌽', SUN: '☀️', HOUSE: '🏠' };
const VALLEY_COLORS = { FREE: '#a9c77c', CORN: '#d9c65a', SUN: '#eda95b', CITY: '#c8a98a', FORT: '#8d8f99', TEMPLE: '#8d8f99' };
let valleyPick = { key: null, space: null };

/** The middle of a space, for hexagons with a side of 100. */
const valleyPlace = (i) => [(i % 8) * 173 + (Math.floor(i / 8) % 2) * 87, Math.floor(i / 8) * 150];
const hexagon = (x, y, size) => [30, 90, 150, 210, 270, 330].map((angle) => `${Math.round(x + size * Math.cos((angle * Math.PI) / 180))},${Math.round(y + size * Math.sin((angle * Math.PI) / 180))}`).join(' ');

GAMES.VALLEY = () => {
  const { info, body, controls } = valleyScreen;
  const { seats, scores, left, missionCounts, actions, hand, missions, last, phase, endPoints } = state;
  if (valleyPick.key !== state.turn) valleyPick = { key: state.turn, space: null };
  const { space } = valleyPick;
  info.textContent = T.games.VALLEY;
  const held = (seat) => state.forts.filter(([, owner]) => owner === seat).length;
  body.replaceChildren(seatStrip(seats, (_, seat) => [el('strong', {}, `⭐ ${scores[seat]}`), el('br'), `🏰${held(seat)} 📜${missionCounts[seat]}`, el('br'), el('span', { className: 'hint' }, T.tilesLeft(left[seat]))]), valleyMap());

  const list = el('ul', { className: 'missions' }, ...missions.map(([name, points, done]) => el('li', { className: done ? 'done' : '' }, `${done ? '✅' : '📜'} ${T.valleyMissions[name]} (${points})`)));
  const nodes = [];
  if (phase === 'RESULT') {
    const ranking = seats.map((id, seat) => ({ id, seat, score: scores[seat] })).sort((a, b) => b.score - a.score);
    nodes.push(rankingList(ranking.map((row) => ({ ...row, score: `${row.score} (🏰 ${endPoints[row.seat][0]} · 📜 ${endPoints[row.seat][1]} · 🏠 ${endPoints[row.seat][2]})` }))),
      messageLine(T.champion(nameOf(ranking[0].id))), endButtons());
  } else {
    if (last) nodes.push(hintLine(valleyNews(last)));
    if (missions.length) nodes.push(list);
    if (hand) {
      nodes.push(el('div', { className: 'valley-hand' }, el('span', { className: 'valley-tile' }, CROP_ICONS[hand[0]].repeat(hand[1])),
        actions ? el('button', { className: 'primary', textContent: space === null ? T.touchSpace : T.placeHere, disabled: space === null, onclick: () => play({ space }) }) : messageLine(turnMessage())));
    } else nodes.push(messageLine(turnMessage()));
  }
  controls.replaceChildren(...nodes);
};

function valleyNews({ seat, points, fort, mission, city }) {
  const parts = points.map(([who, won]) => `${shortName(state.seats[who])} +${won}`);
  const gains = [city && T.cityFinished, parts.join(', '), fort && '🏰', mission && '📜'].filter(Boolean).join(' ');
  return gains || T.hasPlayed(shortName(state.seats[seat]));
}

function valleyMap() {
  const { spaces, rows, actions, hand, last, forts } = state;
  const mine = state.seats.indexOf(state.you);
  const holders = new Map(forts);
  const shapes = [];
  const texts = [];
  spaces.forEach(([kind, city, owner, tile], i) => {
    const [x, y] = valleyPlace(i);
    const open = actions && actions.includes(i);
    const shown = tile || (valleyPick.space === i ? hand : null);
    const color = tile ? SEAT_COLORS[owner] : valleyPick.space === i ? SEAT_COLORS[mine] : VALLEY_COLORS[kind];
    const edge = valleyPick.space === i ? '#fff' : last && last.space === i ? '#1c2526' : open ? '#fffbe0' : '#6f8f57';
    shapes.push(`<polygon points="${hexagon(x, y, shown || open ? 94 : 97)}" fill="${color}" ${actions && !open && !tile && !['FORT', 'TEMPLE'].includes(kind) ? 'opacity=".55"' : ''} stroke="${edge}" stroke-width="${valleyPick.space === i || (last && last.space === i) ? 14 : open ? 10 : 4}" ${open ? `data-space="${i}"` : ''}/>`);
    const text = (value, dx, dy, size) => texts.push(`<text x="${x + dx}" y="${y + dy}" style="font-size:${size}px">${value}</text>`);
    if (shown) {
      if (shown[0] !== 'HOUSE' || shown[1] === 1) text(CROP_ICONS[shown[0]], 0, 0, 84);
      else if (shown[1] === 2) { text('🏠', -34, 0, 60); text('🏠', 34, 0, 60); } else { text('🏠', -34, 22, 56); text('🏠', 34, 22, 56); text('🏠', 0, -32, 56); }
    } else if (kind === 'FORT') {
      if (holders.has(i)) shapes.push(`<circle cx="${x}" cy="${y}" r="72" fill="${SEAT_COLORS[holders.get(i)]}" stroke="#fff" stroke-width="6"/>`);
      text('🏰', 0, 0, 84);
    } else if (kind === 'TEMPLE') text('🛕', 0, 0, 84);
    else if (kind === 'CORN' || kind === 'SUN') texts.push(`<text x="${x}" y="${y}" opacity=".55" style="font-size:50px">${CROP_ICONS[kind]}</text>`);
    else if (kind === 'CITY') texts.push(`<text x="${x}" y="${y}" class="city">${String.fromCharCode(65 + city)}</text>`);
  });
  const map = picture(shapes.join('') + texts.join(''), `-100 -110 ${173 * 7 + 287} ${150 * (rows - 1) + 220}`, 'board-map valley');
  map.onclick = (event) => {
    const chosen = event.target.dataset.space;
    if (chosen === undefined) return;
    valleyPick.space = Number(chosen);
    GAMES.VALLEY();
  };
  return map;
}
