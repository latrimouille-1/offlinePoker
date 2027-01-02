'use strict';

const islandScreen = newScreen('SETTLERS');
const RESOURCE_ICONS = ['🌲', '🧱', '🐑', '🌽', '⛰️'];
const LAND_COLORS = ['#3c7d47', '#b8572f', '#9ccb62', '#e5b93c', '#8f98a6'];
const DESERT_COLOR = '#dccb9e';
const ISLAND_CARDS = ['KNIGHT', 'POINT', 'ROADS', 'PLENTY', 'MONOPOLY'];
const ISLAND_CARD_ICONS = ['⚔️', '⭐', '🛤️', '🎁', '📣'];
const BUILDING_COSTS = { ROAD: [0, 1], VILLAGE: [0, 1, 2, 3], TOWN: [3, 3, 4, 4, 4], BUY: [2, 3, 4] };

/** What the player is preparing: a place, a victim, a panel and some cards. */
let pioneer = { key: null };

GAMES.SETTLERS = () => {
  const { info, body, controls } = islandScreen;
  const { seats, phase, actions, dice } = state;
  const key = `${state.table}/${state.turn}`;
  if (pioneer.key !== key) pioneer = { key, mode: null, spot: null, victim: null, panel: actions && actions.main ? pioneer.panel : null, give: [0, 0, 0, 0, 0], get: [0, 0, 0, 0, 0] };
  info.replaceChildren(T.games.SETTLERS, ...dice.map((face) => { const node = die(face); node.classList.add('tiny'); return node; }));
  const strip = seatStrip(seats.map((seat) => seat.id), (_, i) => {
    const { points, hand, cards, knights, road } = seats[i];
    return [el('strong', {}, `⭐ ${points}`), ` 🂠${hand}${cards ? `+${cards}` : ''}`, el('br'),
      el('span', { className: i === state.largestArmy ? 'holder' : '' }, `⚔️ ${knights}`), ' ', el('span', { className: i === state.longestRoad ? 'holder' : '' }, `🛤️ ${road}`)];
  }, { acting: (_, i) => phase !== 'RESULT' && i === state.turnOf });
  strip.querySelectorAll('.es-seat > span:last-child').forEach((node) => { node.className = 'small-print'; });
  body.replaceChildren(strip, islandMap(), el('div', { className: 'island-news' }, ...islandNews().map((line) => el('p', {}, line))));
  controls.replaceChildren(...islandControls());
};

const islandSeat = () => state.seats.findIndex((seat) => seat.id === state.you);
const pioneerName = (seat) => shortName(state.seats[seat].id);
const resourceList = (counts) => counts.map((count, i) => (count ? `${count > 1 ? count : ''}${RESOURCE_ICONS[i]}` : '')).filter(Boolean).join(' ');

/** The places to tap now, as corners, edges or hexes. */
function islandTargets() {
  const { actions, phase } = state;
  if (!actions) return [null, []];
  if (phase === 'ROBBER') return ['HEX', state.hexes.map((_, i) => i).filter((i) => i !== state.robber)];
  if (phase === 'SETUP_VILLAGE' || pioneer.mode === 'VILLAGE') return ['VILLAGE', actions.villages];
  if (phase === 'SETUP_ROAD' || actions.freeRoads > 0 || pioneer.mode === 'ROAD') return ['ROAD', actions.roads];
  if (pioneer.mode === 'TOWN') return ['TOWN', actions.towns];
  return [null, []];
}

// ---- The map ----

function islandMap() {
  const { hexes, corners, edges, ports, villages, towns, roads, robber } = state;
  const corner = (i) => [corners[i * 2], corners[i * 2 + 1]];
  const ends = (edge) => [corner(edges[edge * 2]), corner(edges[edge * 2 + 1])];
  const [kind, targets] = islandTargets();
  const parts = [];
  for (const [edge, resource] of ports) {
    const [[x1, y1], [x2, y2]] = ends(edge);
    const [x, y] = [(x1 + x2) / 2, (y1 + y2) / 2];
    const far = 1 + 62 / Math.hypot(x, y);
    parts.push(`<path d="M${x1} ${y1}L${x * far} ${y * far}L${x2} ${y2}" fill="none" stroke="#e8d9b0" stroke-width="7" stroke-dasharray="10 7"/>`,
      `<circle cx="${x * far}" cy="${y * far}" r="33" fill="#fffdf6" stroke="#8a5a2b" stroke-width="4"/>`,
      resource < 0 ? `<text x="${x * far}" y="${y * far}" class="port">3:1</text>`
        : `<text x="${x * far}" y="${y * far - 9}" class="port">2:1</text><text x="${x * far}" y="${y * far + 15}" class="port">${RESOURCE_ICONS[resource]}</text>`);
  }
  hexes.forEach(([x, y, land, number], i) => {
    const points = [30, 90, 150, 210, 270, 330].map((angle) => `${x + 97 * Math.cos((angle * Math.PI) / 180)},${y + 97 * Math.sin((angle * Math.PI) / 180)}`).join(' ');
    const open = kind === 'HEX' && targets.includes(i);
    parts.push(`<polygon points="${points}" fill="${land < 0 ? DESERT_COLOR : LAND_COLORS[land]}" stroke="${pioneer.spot === i && kind === 'HEX' ? '#fff' : '#e8d9b0'}" stroke-width="${pioneer.spot === i && kind === 'HEX' ? 14 : 5}" ${open ? `data-spot="${i}"` : ''}/>`);
    if (land >= 0) parts.push(`<text x="${x}" y="${y - 42}" class="land">${RESOURCE_ICONS[land]}</text>`);
    if (number) {
      const red = number === 6 || number === 8;
      const dots = 6 - Math.abs(7 - number);
      parts.push(`<circle cx="${x}" cy="${y + 20}" r="34" fill="#fffdf6" stroke="#8a5a2b" stroke-width="2"/><text x="${x}" y="${y + 14}" class="number" fill="${red ? '#c22f35' : '#1c2526'}">${number}</text>`,
        ...Array.from({ length: dots }, (_, d) => `<circle cx="${x + (d - (dots - 1) / 2) * 9}" cy="${y + 38}" r="3" fill="${red ? '#c22f35' : '#1c2526'}"/>`));
    }
  });
  const [robberX, robberY] = hexes[robber];
  parts.push(`<g transform="translate(${robberX + 52} ${robberY + 12})"><path d="M-20 34q0-34 12-40a15 15 0 1 1 16 0q12 6 12 40z" fill="#1c2526" stroke="#fff" stroke-width="4"/></g>`);
  const line = (edge, color, width, extra = '') => {
    const [[x1, y1], [x2, y2]] = ends(edge);
    const [dx, dy] = [(x2 - x1) * 0.17, (y2 - y1) * 0.17];
    return `<line x1="${x1 + dx}" y1="${y1 + dy}" x2="${x2 - dx}" y2="${y2 - dy}" stroke="${color}" stroke-width="${width}" stroke-linecap="round" ${extra}/>`;
  };
  roads.forEach((owner, edge) => { if (owner >= 0) parts.push(line(edge, '#1c2526', 24), line(edge, SEAT_COLORS[owner], 15)); });
  if (kind === 'ROAD') {
    for (const edge of targets) parts.push(line(edge, pioneer.spot === edge ? SEAT_COLORS[islandSeat()] : '#fff', pioneer.spot === edge ? 22 : 13, 'opacity=".9"'), line(edge, 'transparent', 54, `data-spot="${edge}"`));
  }
  villages.forEach((owner, i) => {
    const [x, y] = corner(i);
    if (owner >= 0) {
      const town = towns.includes(i);
      parts.push(`<path transform="translate(${x} ${y})" d="${town ? 'M-34 26V-8L-17-30 0-8H34V26z' : 'M-22 22V-6L0-28 22-6V22z'}" fill="${SEAT_COLORS[owner]}" stroke="#1c2526" stroke-width="6" stroke-linejoin="round"/>`);
    }
    if ((kind === 'VILLAGE' || kind === 'TOWN') && targets.includes(i)) {
      parts.push(`<circle cx="${x}" cy="${y}" r="${pioneer.spot === i ? 30 : 19}" fill="${pioneer.spot === i ? SEAT_COLORS[islandSeat()] : 'rgb(255 255 255 / .85)'}" stroke="#1c2526" stroke-width="4"/>`,
        `<circle cx="${x}" cy="${y}" r="48" fill="transparent" data-spot="${i}"/>`);
    }
  });
  const map = picture(parts.join(''), '-485 -465 970 930', 'island');
  map.onclick = (event) => {
    const { spot } = event.target.dataset;
    if (spot === undefined) return;
    pioneer.spot = Number(spot);
    pioneer.victim = null;
    GAMES.SETTLERS();
  };
  return map;
}

function islandNews() {
  const { offer, news, seats, turnOf } = state;
  const lines = news.slice(-3).map(({ kind, seat, other, value, cards }) => {
    const name = nameOf(seats[seat].id);
    if (kind === 'GAIN') return `${name} : +${resourceList(cards)}`;
    return T.islandNews[kind](name, other >= 0 ? nameOf(seats[other].id) : null, kind === 'MONOPOLY' ? RESOURCE_ICONS[value] : value);
  });
  if (offer) lines.push(T.offers(nameOf(seats[turnOf].id), resourceList(offer.give), resourceList(offer.get)));
  return lines.slice(-3);
}

// ---- The controls ----

/** The five resources, with the number of cards of each. */
function resourceRow(counts, { onTap, limits, label } = {}) {
  return el('div', { className: 'resources' }, label && el('span', { className: 'hint' }, label), ...counts.map((count, i) => {
    const node = el(onTap ? 'button' : 'span', { className: `resource${count ? '' : ' none'}` }, RESOURCE_ICONS[i], el('strong', {}, String(count)));
    node.setAttribute('aria-label', `${T.resources[i]} : ${count}`);
    if (onTap) {
      node.disabled = limits && !limits[i];
      // One more card at each tap, then back to none.
      node.onclick = () => { onTap(i, count + 1 > (limits ? limits[i] : 4) ? 0 : count + 1); GAMES.SETTLERS(); };
    }
    return node;
  }));
}

const choiceButton = (textContent, onclick, { pressed = false, disabled = false, className = '' } = {}) => {
  const node = el('button', { textContent, onclick: () => { onclick(); GAMES.SETTLERS(); }, disabled, className });
  node.setAttribute('aria-pressed', pressed);
  return node;
};
const cardTotal = (counts) => counts.reduce((sum, count) => sum + count, 0);

function islandControls() {
  const { phase, actions, hand, offer, seats, winner } = state;
  const mine = islandSeat();
  const nodes = [];
  if (phase === 'RESULT') {
    const ranking = seats.map((seat, i) => ({ id: seat.id, seat: i, score: T.pointCount(seat.points) })).sort((a, b) => seats[b.seat].points - seats[a.seat].points);
    return [messageLine(T.champion(nameOf(winner))), rankingList(ranking), endButtons()];
  }
  if (hand) nodes.push(resourceRow(hand));
  if (!actions) return [...nodes, messageLine(turnMessage())];

  if (phase === 'DISCARD') {
    const count = seats[mine].discard;
    return [messageLine(T.mustDiscard(count)), resourceRow(hand, {}), resourceRow(pioneer.give, { limits: hand, onTap: (i, value) => { pioneer.give[i] = value; } }),
      playButton(T.discard(cardTotal(pioneer.give), count), { type: 'DISCARD', give: pioneer.give.join() }, 'primary', cardTotal(pioneer.give) !== count)];
  }
  if (offer && state.turnOf !== mine) {
    const able = offer.get.every((count, i) => hand[i] >= count);
    return [...nodes, messageLine(T.getsFor(resourceList(offer.give), resourceList(offer.get))),
      buttonRow(playButton(T.refuse, { type: 'ANSWER', a: 0 }), playButton(T.accept, { type: 'ANSWER', a: 1 }, 'primary', !able))];
  }
  if (offer) {
    const yes = offer.answers.filter(([, answer]) => answer).map(([seat]) => seat);
    return [...nodes, messageLine(yes.length ? T.choosePartner : T.nobodyTrades),
      buttonRow(playButton(T.withdraw, { type: 'CANCEL' }), ...yes.map((seat) => playButton(pioneerName(seat), { type: 'TRADE', a: seat }, 'primary')))];
  }
  if (phase === 'ROLL') {
    return [...nodes, buttonRow(state.cards[0][1] > 0 && playButton(`⚔️ ${T.islandCards.KNIGHT}`, { type: 'KNIGHT' }), playButton(T.roll, { type: 'ROLL' }, 'primary'))];
  }
  if (phase === 'ROBBER') {
    const victims = pioneer.spot === null ? [] : actions.victims[pioneer.spot];
    if (victims.length === 1) [pioneer.victim] = victims;
    return [...nodes, messageLine(T.moveRobber),
      ...(victims.length > 1 ? [el('div', { className: 'buttons toggles' }, ...victims.map((seat) => choiceButton(pioneerName(seat), () => { pioneer.victim = seat; }, { pressed: pioneer.victim === seat })))] : []),
      playButton(pioneer.victim !== null ? T.stealFrom(pioneerName(pioneer.victim)) : T.confirm, { type: 'ROBBER', a: pioneer.spot, b: pioneer.victim ?? -1 }, 'primary',
        pioneer.spot === null || (victims.length > 0 && pioneer.victim === null))];
  }

  const [kind] = islandTargets();
  if (kind) {
    const forced = phase !== 'MAIN' || actions.freeRoads > 0;
    return [...nodes, messageLine(T.choosePlace[kind]), buttonRow(!forced && choiceButton(T.cancel, () => { pioneer.mode = null; pioneer.spot = null; }),
      playButton(T.build, { type: kind, a: pioneer.spot }, 'primary', pioneer.spot === null))];
  }
  if (pioneer.panel === 'TRADE') return [...nodes, ...tradePanel()];
  if (pioneer.panel === 'CARDS') return [...nodes, ...cardPanel()];
  const build = (type, spots) => {
    const node = el('button', { disabled: !spots, onclick: () => {
      if (type === 'BUY') { play({ type }); return; }
      pioneer.mode = type;
      pioneer.spot = null;
      GAMES.SETTLERS();
    } }, T.builds[type], el('span', { className: 'cost' }, BUILDING_COSTS[type].map((i) => RESOURCE_ICONS[i]).join('')));
    return node;
  };
  const owned = state.cards.reduce((sum, [count]) => sum + count, 0);
  return [...nodes,
    el('div', { className: 'buttons builds' }, build('ROAD', actions.roads.length), build('VILLAGE', actions.villages.length), build('TOWN', actions.towns.length), build('BUY', actions.buy)),
    el('div', { className: 'buttons' }, choiceButton(T.trade, () => { pioneer.panel = 'TRADE'; }, { disabled: !cardTotal(hand) }),
      owned > 0 && choiceButton(`${T.myCards} (${owned})`, () => { pioneer.panel = 'CARDS'; }), playButton(T.endTurn, { type: 'END' }, 'primary'))];
}

function tradePanel() {
  const { hand, rates } = state;
  const { give, get } = pioneer;
  const given = give.findIndex((count) => count > 0);
  const wanted = get.findIndex((count) => count > 0);
  const valid = given >= 0 && wanted >= 0 && !give.some((count, i) => count && get[i]);
  const bank = valid && cardTotal(get) === 1 && cardTotal(give) === give[given] && give[given] === rates[given];
  return [resourceRow(give, { label: T.iGive, limits: hand, onTap: (i, value) => { give[i] = value; } }),
    resourceRow(get, { label: T.iWant, onTap: (i, value) => { get[i] = value; } }),
    hintLine(T.bankRates(rates.map((rate, i) => `${rate}\u2060${RESOURCE_ICONS[i]}`).join(', '))),
    el('div', { className: 'buttons' }, choiceButton(T.cancel, () => { pioneer.panel = null; give.fill(0); get.fill(0); }),
      playButton(T.bank, { type: 'BANK', a: given, b: wanted }, '', !bank), playButton(T.propose, { type: 'OFFER', give: give.join(), get: get.join() }, 'primary', !valid))];
}

function cardPanel() {
  const { cards } = state;
  const { get } = pioneer;
  const picked = get.flatMap((count, i) => Array(count).fill(i));
  const needs = { PLENTY: 2, MONOPOLY: 1 };
  const rows = ISLAND_CARDS.map((card, i) => {
    const [count, open] = cards[i];
    if (!count) return null;
    return el('div', { className: 'island-card' }, el('span', {}, `${ISLAND_CARD_ICONS[i]} ${T.islandCards[card]}${count > 1 ? ` ×${count}` : ''}`, el('span', { className: 'hint' }, T.islandCardHelp[card])),
      card !== 'POINT' && el('button', { className: 'small', textContent: T.play, disabled: !open || (needs[card] && picked.length !== needs[card]),
        onclick: () => { pioneer.panel = null; play({ type: card, ...(needs[card] ? { a: picked[0], b: picked[1] ?? -1 } : {}) }); } }));
  }).filter(Boolean);
  return [el('div', { className: 'island-cards' }, ...rows), ...(cards[3][0] + cards[4][0] > 0 ? [resourceRow(get, { label: T.iWant, onTap: (i, value) => { get[i] = value; } })] : []),
    choiceButton(T.close, () => { pioneer.panel = null; get.fill(0); })];
}
