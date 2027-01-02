'use strict';

const toyScreen = newScreen('TOYS');
const TOY_ICONS = { DOLL: '🪆', CAPTAIN: '💂', TANK: '🚜', PARACHUTIST: '🪂', ROBOT: '🤖', BEAR: '🧸', DINOSAUR: '🦖', DUCK: '🦆' };
const TOY_STRENGTHS = { DOLL: 1, CAPTAIN: 2, TANK: 3, PARACHUTIST: 4, ROBOT: 5, BEAR: 6, DINOSAUR: 7, DUCK: '?' };
let toyPick = { key: null, toy: null };

GAMES.TOYS = () => {
  const { info, body, controls } = toyScreen;
  const { first, second, medals, racks, reserves, target, side, rack, actions, last, phase } = state;
  if (toyPick.key !== state.turn) toyPick = { key: state.turn, toy: null };
  info.textContent = `${T.games.TOYS} · 🏅 ${target}`;
  body.replaceChildren(
    seatStrip([first, second], (_, i) => [el('strong', {}, `🏅 ${medals[i]}/${target}`), ` ${T.toysLeft(racks[i], reserves[i])}`]), toyBoard());
  const nodes = [];
  if (last) nodes.push(hintLine(toyNews(last)));
  if (phase === 'RESULT') nodes.push(messageLine(T.champion(nameOf(state.winner))), endButtons(T.rematch, state.canContinue));
  else {
    if (side >= 0) {
      nodes.push(el('div', { className: 'toy-rack' }, ...rack.map((toy, i) => {
        const open = actions && !actions.remove && actions.places[toy].length > 0;
        const button = el('button', { disabled: !open, onclick: () => { toyPick.toy = toyPick.toy === toy ? null : toy; GAMES.TOYS(); } }, TOY_ICONS[toy], el('small', {}, String(TOY_STRENGTHS[toy])));
        button.setAttribute('aria-pressed', toyPick.toy === toy && rack.indexOf(toy) === i);
        button.setAttribute('aria-label', T.toys[toy]);
        return button;
      })));
      if (toyPick.toy) nodes.push(hintLine(`${T.toys[toyPick.toy]} (${TOY_STRENGTHS[toyPick.toy]}) : ${T.toyEffects[toyPick.toy]}`));
    }
    nodes.push(messageLine(!actions ? turnMessage() : actions.remove ? T.toyRemove : toyPick.toy ? T.toyWhere : actions.stop ? T.toyAgain : T.yourTurn));
    if (actions) nodes.push(buttonRow(actions.stop ? playButton(T.toyStop, { type: 'STOP' }) : playButton(T.toyTake, { type: 'TAKE' }, 'primary', !actions.take)));
    if (side >= 0) nodes.push(el('button', { className: 'small', textContent: T.resign, onclick: () => confirm(T.confirmResign) && play({ type: 'RESIGN' }) }));
  }
  controls.replaceChildren(...nodes);
};

function toyNews({ side, toy, removed, medals }) {
  const who = shortName(side ? state.second : state.first);
  if (!toy) return T.toyTook(who);
  if (removed) return T.toyRemoved(who, `${TOY_ICONS[removed]} ${T.toys[removed]}`);
  return `${T.toyPlaced(who, `${TOY_ICONS[toy]} ${T.toys[toy]}`)}${medals ? ` +${medals} 🏅` : ''}`;
}

function toyBoard() {
  const { bases, links, regions, side, actions, last } = state;
  // Everyone sees their own headquarters at the bottom.
  const flip = side === 1;
  const place = (i) => {
    const [x, y] = bases[i];
    const spot = x < 0 ? [150, y < 0 ? -95 : 495] : [x * 100, y * 100];
    return flip ? [300 - spot[0], 400 - spot[1]] : spot;
  };
  const targets = !actions ? [] : actions.remove || (toyPick.toy && actions.places[toyPick.toy]) || [];
  const parts = [];
  for (const [around, medals, owner] of regions) {
    const points = around.map(place);
    const [x, y] = [0, 1].map((axis) => points.reduce((sum, point) => sum + point[axis], 0) / 4);
    parts.push(`<polygon points="${points.join(' ')}" fill="${owner < 0 ? '#e9d9a8' : SEAT_COLORS[owner]}" opacity="${owner < 0 ? 1 : 0.65}"/>`,
      `<text x="${x}" y="${y}" style="font-size:26px">${medals}🏅</text>`);
  }
  for (const [a, b] of links) {
    const [[x1, y1], [x2, y2]] = [place(a), place(b)];
    parts.push(`<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="#7a5a34" stroke-width="5" stroke-dasharray="8 5"/>`);
  }
  bases.forEach(([column, , owner, toy, size], i) => {
    const [x, y] = place(i);
    const home = column < 0 ? i - bases.length + 2 : -1;
    const open = targets.includes(i);
    const fill = owner >= 0 ? SEAT_COLORS[owner] : home >= 0 ? SEAT_COLORS[home] : '#fffaf0';
    const edge = open ? '#f3c969' : last && last.base === i ? '#1c2526' : '#7a5a34';
    if (size > 1) parts.push(`<circle cx="${x + 4}" cy="${y + 5}" r="31" fill="#7a5a34"/>`);
    parts.push(home >= 0 ? `<rect x="${x - 62}" y="${y - 31}" width="124" height="62" rx="14" fill="${fill}" stroke="${edge}" stroke-width="${open ? 9 : 5}"/>`
      : `<circle cx="${x}" cy="${y}" r="31" fill="${fill}" stroke="${edge}" stroke-width="${open ? 9 : 5}"/>`);
    if (toy) parts.push(`<text x="${x}" y="${y}" style="font-size:36px">${TOY_ICONS[toy]}</text><circle cx="${x + 25}" cy="${y - 23}" r="12" fill="#1c2526"/><text x="${x + 25}" y="${y - 22}" fill="#fff" style="font-size:16px">${TOY_STRENGTHS[toy]}</text>`);
    else if (home >= 0) parts.push(`<text x="${x}" y="${y}" style="font-size:38px">🏰</text>`);
    if (open) parts.push(`<circle cx="${x}" cy="${y}" r="48" fill="transparent" data-base="${i}"/>`);
  });
  const board = picture(parts.join(''), '-45 -135 390 670', 'board-map toys');
  board.onclick = (event) => {
    const { base } = event.target.dataset;
    if (base !== undefined) play(state.actions.remove ? { type: 'REMOVE', base } : { type: 'PLACE', toy: toyPick.toy, base });
  };
  return board;
}
