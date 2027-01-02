'use strict';

const wolfScreen = newScreen('WEREWOLF');
const ROLE_ICONS = { WOLF: '🐺', SEER: '🔮', WITCH: '🧪', HUNTER: '🏹', CUPID: '💘', VILLAGER: '🧑‍🌾' };

/** The player tapped in this phase, what the witch decides, and whether one's own role is in sight. */
let wolfChoice = { turn: null, target: null, lovers: [], heal: false, shown: false };

GAMES.WEREWOLF = () => {
  const { info, body, controls } = wolfScreen;
  const { phase, seats, seat, roles, dead, actions } = state;
  if (wolfChoice.turn !== state.turn) wolfChoice = { turn: state.turn, target: null, lovers: [], heal: false, shown: phase === 'ROLES' && wolfChoice.shown };
  const night = ['CUPID', 'NIGHT', 'WITCH'].includes(phase);
  $('werewolf-screen').classList.toggle('night', night);
  info.textContent = phase === 'ROLES' || phase === 'RESULT' ? T.games.WEREWOLF : night ? T.nightNumber(state.night || 1) : T.dayNumber(state.night);
  const role = seat === null ? null : roles[seat];
  const votes = new Map(state.choices.map(([voter, target]) => [voter, target]));
  const seen = new Map(state.seen);

  // Lovers are a secret, hidden along with the role.
  const lovesShown = wolfChoice.shown || phase === 'RESULT' || (seat !== null && dead[seat]);
  const people = el('div', { className: 'village' }, ...seats.map((id, i) => {
    const own = i === seat && !wolfChoice.shown;
    const open = state.targets.includes(i);
    const chosen = phase === 'CUPID' ? wolfChoice.lovers.includes(i) : wolfChoice.target === i || votes.get(seat) === i;
    const voters = [...votes].filter(([, target]) => target === i).map(([voter]) => voter);
    const notes = [
      dead[i] && '💀',
      roles[i] && !own && `${ROLE_ICONS[roles[i]]} ${T.roles[roles[i]]}`,
      !dead[i] && !roles[i] && seen.has(i) && `🔮 ${ROLE_ICONS[seen.get(i)]} ${T.roles[seen.get(i)]}`,
      phase === 'WITCH' && state.victim === i && T.attacked,
    ].filter(Boolean).join(' ');
    const node = el('button', {
      className: `villager${dead[i] ? ' dead' : ''}${chosen ? ' chosen' : ''}`,
      disabled: !open, onclick: () => {
        // Cupid picks two people, and the oldest choice makes room for a third one.
        if (phase === 'CUPID') wolfChoice.lovers = wolfChoice.lovers.includes(i) ? wolfChoice.lovers.filter((lover) => lover !== i) : [...wolfChoice.lovers, i].slice(-2);
        else wolfChoice.target = wolfChoice.target === i ? null : i;
        GAMES.WEREWOLF();
      },
    }, el('span', { className: 'name' }, seatToken(i, id), ` ${shortName(id)}${i === seat ? ` (${T.you})` : ''}${state.sheriff === i ? ' ⭐' : ''}${lovesShown && state.lovers.includes(i) ? ' 💘' : ''}`),
    el('span', { className: 'hint' }, notes || '\u00a0'),
    voters.length > 0 && el('span', { className: 'voters' }, ...voters.map((voter) => seatToken(voter, seats[voter]))));
    return node;
  }));

  const news = el('div', { className: 'news' }, ...wolfNews().map((line) => el('p', {}, line)));
  const loved = state.lovers.includes(seat) && nameOf(seats[state.lovers.find((lover) => lover !== seat)]);
  const card = role && phase !== 'RESULT' && el('button', { className: 'role-card', onclick: () => { wolfChoice.shown = !wolfChoice.shown; GAMES.WEREWOLF(); } },
    ...(wolfChoice.shown ? [el('strong', {}, `${ROLE_ICONS[role]} ${T.roles[role]}`), el('span', {}, T.roleHelp[role]), loved && el('span', {}, `💘 ${T.inLove(loved)}`)] : [el('strong', {}, `🂠 ${T.myRole}`), el('span', { className: 'hint' }, T.tapToSee)]));
  // The role comes first when it is time to read it.
  body.replaceChildren(news, ...(card && phase === 'ROLES' ? [card, people] : [people, card || '']));

  const nodes = [];
  const confirmTarget = (label, params = { type: 'CHOOSE' }) =>
    playButton(wolfChoice.target === null ? label : `${label} : ${shortName(seats[wolfChoice.target])}`, { ...params, target: wolfChoice.target }, 'primary', wolfChoice.target === null);
  if (phase === 'RESULT') nodes.push(endButtons());
  else if (actions) {
    if (phase === 'ROLES') nodes.push(messageLine(T.learnRole), playButton(T.gotIt, { type: 'READY' }, 'primary', !wolfChoice.shown));
    else if (phase === 'CUPID') {
      const [one, two] = wolfChoice.lovers;
      nodes.push(messageLine(T.cupidQuestion), playButton(two === undefined ? T.choose : `${shortName(seats[one])} 💘 ${shortName(seats[two])}`, { type: 'JOIN', one, two }, 'primary', two === undefined));
    } else if (phase === 'NIGHT') {
      nodes.push(messageLine(T.nightQuestion[wolfChoice.shown ? role : 'ANYONE']),
        state.targets.length ? confirmTarget(T.choose) : playButton(T.nobody, { type: 'CHOOSE', target: -1 }, 'primary'));
    }
    else if (phase === 'WITCH') {
      nodes.push(messageLine(state.victim === null ? T.witchQuiet : state.healed ? T.witchPoison : T.witchQuestion(nameOf(seats[state.victim]))));
      if (!state.healed && state.victim !== null) {
        const heal = el('button', { textContent: T.heal, onclick: () => { wolfChoice.heal = !wolfChoice.heal; GAMES.WEREWOLF(); } });
        heal.setAttribute('aria-pressed', wolfChoice.heal);
        nodes.push(el('div', { className: 'buttons toggles' }, heal));
      }
      if (!state.poisoned) nodes.push(hintLine(wolfChoice.target === null ? T.poisonHint : T.poisoning(nameOf(seats[wolfChoice.target]))));
      nodes.push(playButton(T.confirm, { type: 'BREW', heal: wolfChoice.heal, target: wolfChoice.target ?? -1 }, 'primary'));
    } else if (phase === 'DAY') nodes.push(messageLine(T.discuss), playButton(T.readyToVote, { type: 'READY' }, 'primary'));
    else if (phase === 'VOTE') nodes.push(messageLine(T.voteQuestion), confirmTarget(T.accuse));
    else if (phase === 'ELECTION') nodes.push(messageLine(T.electionQuestion), confirmTarget(T.elect));
    else if (phase === 'SUCCESSOR') nodes.push(messageLine(T.successorQuestion), confirmTarget(T.elect));
    else nodes.push(messageLine(T.hunterQuestion), confirmTarget(T.shoot));
  } else {
    nodes.push(messageLine(phase === 'CUPID' ? T.cupidActs : phase === 'WITCH' ? T.witchActs : phase === 'NIGHT' ? T.nightWait(state.waiting)
      : T.waitingForBets(state.waitingFor.map((i) => shortName(seats[i])))));
  }
  if (state.isHost && phase !== 'RESULT' && !actions) nodes.push(el('button', { className: 'small', textContent: T.goOnWithoutWaiting, onclick: () => send('host/launch') }));
  controls.replaceChildren(...nodes);
};

/** What everybody has just learned. */
function wolfNews() {
  const { phase, seats, roles, deaths, lastVote } = state;
  const died = deaths.map((i) => `${nameOf(seats[i])} (${ROLE_ICONS[roles[i]]} ${T.roles[roles[i]]})`);
  const lines = [];
  if (phase === 'RESULT') lines.push(T.villageEnds[state.won]);
  if (phase === 'ROLES') {
    const counts = {};
    for (const role of state.allRoles) counts[role] = (counts[role] || 0) + 1;
    lines.push(T.inThisVillage, Object.entries(counts).map(([role, count]) => `${ROLE_ICONS[role]} ${T.roles[role]}${count > 1 ? ` ×${count}` : ''}`).join(', '));
  } else if (phase === 'ELECTION' || phase === 'DAY') lines.push(died.length ? T.nightDeaths(died) : T.quietNight);
  else if (phase === 'NIGHT' && lastVote.length) lines.push(died.length ? T.condemned(died) : T.nobodyCondemned);
  else if (phase === 'SUCCESSOR') lines.push(T.nightDeaths(died));
  else if (phase === 'HUNTER') lines.push(T.nightDeaths(died));
  else if (phase === 'RESULT' && died.length) lines.push(T.lastDeaths(died));
  if (phase === 'NIGHT' && state.night === 1 && state.allRoles.includes('CUPID')) lines.push(`💘 ${T.cupidShot}`);
  if (phase === 'DAY' && state.sheriff !== null) lines.push(`⭐ ${T.isSheriff(nameOf(seats[state.sheriff]))}`);
  if (['DAY', 'VOTE'].includes(phase)) {
    for (const [wolf, seer] of state.accused) if (!state.dead[wolf]) lines.push(T.accuses(nameOf(seats[seer]), nameOf(seats[wolf])));
  }
  return lines;
}
