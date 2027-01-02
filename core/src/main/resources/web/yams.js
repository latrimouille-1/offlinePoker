'use strict';

const yamsScreen = newScreen('YAMS');
const YAMS_LINES = ['ONES', 'TWOS', 'THREES', 'FOURS', 'FIVES', 'SIXES',
  'THREE_OF_A_KIND', 'FOUR_OF_A_KIND', 'FULL_HOUSE', 'SMALL_STRAIGHT', 'LARGE_STRAIGHT', 'YAMS', 'CHANCE'];

/** The dice to keep and the line about to be written, and whose sheet is open if it is not the player's. */
let yamsChoice = { key: null, kept: new Set(), line: null, seat: null };

GAMES.YAMS = () => {
  const { info, body, controls } = yamsScreen;
  const { seats, dice, rollsLeft, actions } = state;
  const mine = seats.indexOf(state.you);
  const key = `${state.actor}/${state.totals.join()}/${state.sheets.map((sheet) => Object.keys(sheet).length).join()}`;
  if (yamsChoice.key !== key) yamsChoice = { key, kept: new Set(), line: null, seat: null };
  const { kept } = yamsChoice;
  if (!actions || !(yamsChoice.line in actions.scores)) yamsChoice.line = null;
  info.textContent = T.yamsInfo(Math.min(13, Object.keys(state.sheets[mine < 0 ? 0 : mine]).length + 1));

  const shown = yamsChoice.seat ?? (mine >= 0 ? mine : seats.indexOf(state.actor || seats[0]));
  const strip = seatStrip(seats, (_, seat) => T.number(state.totals[seat]), {
    onclick: (seat) => { yamsChoice.seat = seat === mine ? null : seat; GAMES.YAMS(); },
  });
  const over = state.phase === 'RESULT';
  const ranking = seats.map((id, seat) => ({ id, seat, score: state.totals[seat] })).sort((a, b) => b.score - a.score);
  body.replaceChildren(strip, over && yamsChoice.seat === null ? rankingList(ranking) : yamsSheet(shown, shown === mine && actions));

  const nodes = [];
  if (over) {
    const best = ranking.filter(({ score }) => score === ranking[0].score);
    nodes.push(messageLine(best.length > 1 ? T.sharedWin(best.map(({ id }) => nameOf(id))) : T.champion(nameOf(best[0].id))), endButtons());
  } else {
    nodes.push(el('div', { className: 'yams-dice' }, ...(dice.length ? dice : [0, 0, 0, 0, 0]).map((face, i) => {
      const node = el('button', {
        className: kept.has(i) ? 'kept' : '',
        disabled: !actions || !dice.length || !rollsLeft,
        onclick: () => { if (!kept.delete(i)) kept.add(i); yamsChoice.line = null; GAMES.YAMS(); },
      }, die(face));
      node.setAttribute('aria-pressed', kept.has(i));
      return node;
    })));
    const { written } = state;
    if (actions) {
      nodes.push(hintLine(!dice.length ? T.yamsStart : rollsLeft ? T.yamsKeep(rollsLeft) : T.yamsWrite));
      nodes.push(yamsChoice.line
        ? buttonRow(playButton(T.writeLine(actions.scores[yamsChoice.line], T.yamsLines[yamsChoice.line]), { type: 'WRITE', line: yamsChoice.line }, 'primary'))
        : buttonRow(el('button', {
          className: 'primary', textContent: T.roll, disabled: !rollsLeft || kept.size === 5,
          onclick: () => play({ type: 'ROLL', keep: [...kept].join() }),
        })));
    } else {
      if (written) nodes.push(hintLine(T.yamsWritten(nameOf(seats[written.seat]), written.score, T.yamsLines[written.line])));
      nodes.push(messageLine(turnMessage()));
    }
  }
  controls.replaceChildren(...nodes);
};

function yamsSheet(seat, actions) {
  const sheet = state.sheets[seat];
  const line = (name) => {
    const open = actions && name in actions.scores;
    const classes = ['yams-line'];
    if (name in sheet) classes.push('written');
    if (yamsChoice.line === name) classes.push('chosen');
    return el('button', { className: classes.join(' '), disabled: !open, onclick: () => { yamsChoice.line = yamsChoice.line === name ? null : name; GAMES.YAMS(); } },
      el('span', {}, T.yamsLines[name]), el('strong', {}, name in sheet ? String(sheet[name]) : open ? el('i', {}, String(actions.scores[name])) : ''));
  };
  return el('div', { className: 'yams-sheet' },
    el('div', {}, ...YAMS_LINES.slice(0, 6).map(line),
      el('div', { className: 'yams-line total' }, el('span', {}, T.yamsBonus), el('strong', {}, `${state.upper[seat]}/63`))),
    el('div', {}, ...YAMS_LINES.slice(6).map(line)),
    el('p', { className: 'yams-total' }, shortName(state.seats[seat]), ' ', el('strong', {}, T.number(state.totals[seat]))));
}
