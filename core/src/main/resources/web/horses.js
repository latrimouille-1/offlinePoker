'use strict';

const HORSES = [0, 1, 2, 3, 4, 5];
let shownRace = null;
let raceStart = 0;

const horseBadge = (horse) => el('span', { className: `past horse-${horse}` }, String(horse + 1));

/** The odds are sent in tenths. */
const oddsText = (tenths) => `× ${T.number(tenths / 10)}`;

/**
 * How far a horse is, from 0 to 1, once a share [time] of the race has passed. It only depends on the
 * race, so that all phones show the same one. The lead changes on the way, but not the known result.
 */
function horsePosition(horse, time) {
  const progress = Math.min(1, time / (0.8 + state.order.indexOf(horse) * 0.035));
  const seed = (state.round % 9973) * (horse + 1);
  const wave = 0.06 * Math.sin(9 * progress + seed) + 0.015 * Math.sin(19 * progress + seed * 1.7);
  return Math.max(0, progress + wave * 4 * progress * (1 - progress));
}

function animateRace() {
  if (state.game !== 'HORSES' || state.phase !== 'PLAYING') return;
  moveHorses((performance.now() - raceStart) / state.duration);
  requestAnimationFrame(animateRace);
}

function moveHorses(time) {
  document.querySelectorAll('#hr-track .runner').forEach((runner, horse) => {
    runner.style.left = `${horsePosition(horse, time) * 100}%`;
  });
}

SPOT_GAMES.HORSES = {
  board: () => [
    el('div', { className: 'race-row hint' }, el('span'), el('span', {}, T.toWin), el('span', {}, T.toPlace)),
    ...HORSES.map((horse) => el('div', { className: 'race-row' },
      el('span', { className: 'horse-name' }, horseBadge(horse), ` ${T.horseNames[horse]}`),
      spotCell(`g${horse + 1}`), spotCell(`p${horse + 1}`))),
  ],
  cell: (spot) => [oddsText((spot[0] === 'g' ? state.winOdds : state.placeOdds)[spot[1] - 1])],
  draw() {
    shownRace = null;
    return [el('div', { id: 'hr-track', className: 'track' }, ...HORSES.map((horse) =>
      el('div', { className: 'lane' },
        horseBadge(horse),
        el('div', { className: 'lane-run' }, el('span', { className: 'runner' }, '🐎')),
        el('span', { className: 'rank' }))))];
  },
  renderDraw() {
    if (state.phase === 'PLAYING') {
      if (shownRace !== state.round) {
        shownRace = state.round;
        raceStart = performance.now() - state.elapsed;
        requestAnimationFrame(animateRace);
      }
    } else moveHorses(1);
    document.querySelectorAll('#hr-track .rank').forEach((node, horse) => {
      node.textContent = state.phase === 'RESULT' ? T.rank(state.order.indexOf(horse) + 1) : '';
    });
  },
  summary: () => T.raceResult(T.horseNames[state.order[0]], T.horseNames[state.order[1]]),
  past: (number) => horseBadge(number - 1),
};
