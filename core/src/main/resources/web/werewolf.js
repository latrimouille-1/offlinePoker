'use strict';

const wolfScreen = newScreen('WEREWOLF');
const ROLE_ICONS = { WOLF: '🐺', SEER: '🔮', WITCH: '🧪', HUNTER: '🏹', VILLAGER: '🧑‍🌾' };

/** The player tapped in this phase, what the witch decides, and whether one's own role is in sight. */
let wolfChoice = { turn: null, target: null, heal: false, shown: false };

GAMES.WEREWOLF = () => {
  const { info, body, controls } = wolfScreen;
  const { phase, seats, seat, roles, dead, actions } = state;
  if (wolfChoice.turn !== state.turn) wolfChoice = { turn: state.turn, target: null, heal: false, shown: phase === 'ROLES' && wolfChoice.shown };
  const night = ['NIGHT', 'WITCH'].includes(phase);
  $('werewolf-screen').classList.toggle('night', night);
  info.textContent = phase === 'ROLES' || phase === 'RESULT' ? T.games.WEREWOLF : night ? T.nightNumber(state.night) : T.dayNumber(state.night);
  const role = seat === null ? null : roles[seat];
  const choosing = actions && ['NIGHT', 'WITCH', 'VOTE', 'HUNTER'].includes(phase) && !(phase === 'WITCH' && state.poisoned);
  const votes = new Map((phase === 'DAY' || phase === 'RESULT' ? [] : state.choices).map(([voter, target]) => [voter, target]));
  const seen = new Map(state.seen);

  const people = el('div', { className: 'village' }, ...seats.map((id, i) => {
    const own = i === seat && !wolfChoice.shown;
    const open = choosing && !dead[i] && i !== seat && !(phase === 'NIGHT' && role === 'WOLF' && roles[i] === 'WOLF') && !votes.has(seat);
    const voters = [...votes].filter(([, target]) => target === i).map(([voter]) => voter);
    const notes = [
      dead[i] && '💀',
      roles[i] && !own && `${ROLE_ICONS[roles[i]]} ${T.roles[roles[i]]}`,
      !dead[i] && seen.has(i) && (seen.get(i) ? `🔮 ${T.isWolf}` : `🔮 ${T.isInnocent}`),
      phase === 'WITCH' && state.victim === i && T.attacked,
    ].filter(Boolean).join(' ');
    const node = el('button', {
      className: `villager${dead[i] ? ' dead' : ''}${wolfChoice.target === i || votes.get(seat) === i ? ' chosen' : ''}`,
      disabled: !open, onclick: () => { wolfChoice.target = wolfChoice.target === i ? null : i; GAMES.WEREWOLF(); },
    }, el('span', { className: 'name' }, seatToken(i, id), ` ${shortName(id)}${i === seat ? ` (${T.you})` : ''}`),
    el('span', { className: 'hint' }, notes || '\u00a0'),
    voters.length > 0 && el('span', { className: 'voters' }, ...voters.map((voter) => seatToken(voter, seats[voter]))));
    return node;
  }));

  const news = el('div', { className: 'news' }, ...wolfNews().map((line) => el('p', {}, line)));
  const card = role && phase !== 'RESULT' && el('button', { className: 'role-card', onclick: () => { wolfChoice.shown = !wolfChoice.shown; GAMES.WEREWOLF(); } },
    ...(wolfChoice.shown ? [el('strong', {}, `${ROLE_ICONS[role]} ${T.roles[role]}`), el('span', {}, T.roleHelp[role])] : [el('strong', {}, `🂠 ${T.myRole}`), el('span', { className: 'hint' }, T.tapToSee)]));
  body.replaceChildren(news, people, ...(card ? [card] : []));

  const nodes = [];
  const confirmTarget = (label, params = { type: 'CHOOSE' }) =>
    playButton(wolfChoice.target === null ? label : `${label} : ${shortName(seats[wolfChoice.target])}`, { ...params, target: wolfChoice.target }, 'primary', wolfChoice.target === null);
  if (phase === 'RESULT') nodes.push(endButtons());
  else if (actions) {
    if (phase === 'ROLES') nodes.push(messageLine(T.learnRole), playButton(T.gotIt, { type: 'READY' }, 'primary', !wolfChoice.shown));
    else if (phase === 'NIGHT') nodes.push(messageLine(T.nightQuestion[wolfChoice.shown ? role : 'ANYONE']), confirmTarget(T.choose));
    else if (phase === 'WITCH') {
      nodes.push(messageLine(state.healed ? T.witchPoison : T.witchQuestion(nameOf(seats[state.victim]))));
      if (!state.healed) {
        const heal = el('button', { textContent: T.heal, onclick: () => { wolfChoice.heal = !wolfChoice.heal; GAMES.WEREWOLF(); } });
        heal.setAttribute('aria-pressed', wolfChoice.heal);
        nodes.push(el('div', { className: 'buttons toggles' }, heal));
      }
      if (!state.poisoned) nodes.push(hintLine(wolfChoice.target === null ? T.poisonHint : T.poisoning(nameOf(seats[wolfChoice.target]))));
      nodes.push(playButton(T.confirm, { type: 'BREW', heal: wolfChoice.heal, target: wolfChoice.target ?? -1 }, 'primary'));
    } else if (phase === 'DAY') nodes.push(messageLine(T.discuss), playButton(T.readyToVote, { type: 'READY' }, 'primary'));
    else if (phase === 'VOTE') nodes.push(messageLine(T.voteQuestion), buttonRow(playButton(T.abstain, { type: 'CHOOSE', target: -1 }), confirmTarget(T.accuse)));
    else nodes.push(messageLine(T.hunterQuestion), buttonRow(playButton(T.nobody, { type: 'CHOOSE', target: -1 }), confirmTarget(T.shoot)));
  } else {
    nodes.push(messageLine(phase === 'WITCH' ? T.witchActs : phase === 'NIGHT' ? T.nightWait(state.waiting)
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
  if (phase === 'RESULT') lines.push(state.wolvesWin ? `🐺 ${T.wolvesWin}` : `🎉 ${T.villageWins}`);
  if (phase === 'ROLES') {
    const counts = {};
    for (const role of state.allRoles) counts[role] = (counts[role] || 0) + 1;
    lines.push(T.inThisVillage, Object.entries(counts).map(([role, count]) => `${ROLE_ICONS[role]} ${T.roles[role]}${count > 1 ? ` ×${count}` : ''}`).join(', '));
  } else if (phase === 'DAY') lines.push(died.length ? T.nightDeaths(died) : T.quietNight);
  else if (phase === 'NIGHT' && lastVote.length) lines.push(died.length ? T.condemned(died) : T.nobodyCondemned);
  else if (phase === 'HUNTER') lines.push(T.nightDeaths(died));
  else if (phase === 'RESULT' && died.length) lines.push(T.lastDeaths(died));
  if (['DAY', 'VOTE'].includes(phase)) {
    for (const [wolf, seer] of state.accused) if (!state.dead[wolf]) lines.push(T.accuses(nameOf(seats[seer]), nameOf(seats[wolf])));
  }
  return lines;
}
