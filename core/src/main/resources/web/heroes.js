'use strict';

const heroScreen = newScreen('HEROES');
const GUILDS = { FIGHTER: ['⚔️', '#b5382c'], RANGER: ['🏹', '#2c8449'], GUARDIAN: ['🛡️', '#a8790f'], WIZARD: ['🔮', '#2f6fb5'], THIEF: ['🗝️', '#66757a'], BARD: ['🎵', '#a8447f'] };
const HERO_MONSTERS = { TROLL: '🧌', GHOST: '👻', SPIDER: '🕷️', YETI: '⛄', OGRE: '👹', HYDRA: '🐍', KRAKEN: '🐙', DRAGON: '🐉', VAMPIRE: '🧛', GOLEM: '🗿', MINOTAUR: '🐂', SCORPION: '🦂' };
const HERO_CARDS = { RING: '💍', CHAIN: '⛓️', MASK: '🎭', FIREBALL: '🔥', FEAST: '🍗', BLESSING: '🕊️', AWAKENING: '🌅', MODIFIER: '🎲', CHALLENGE: '🤺' };
const heroName = (name) => name[0] + name.slice(1).toLowerCase();

/** The chosen card or hero, and the company shown below. */
let heroPick = { table: null, turn: null, kind: null, index: null, seat: null };

const sixes = (dice) => dice.map((value) => String.fromCodePoint(0x267f + value)).join('');

function heroCardText(code) {
  const [kind, detail] = code.split(':');
  if (kind === 'HERO') return [GUILDS[state.catalog[detail].guild][0], heroName(detail)];
  if (kind === 'MODIFIER') return ['🎲', `± ${detail}`];
  if (kind === 'MASK') return ['🎭', `${T.heroCards.MASK} ${GUILDS[detail][0]}`];
  return [HERO_CARDS[kind], T.heroCards[kind]];
}

function heroDetail(code) {
  const [kind, detail] = code.split(':');
  if (kind === 'HERO') {
    const { guild, roll, gift } = state.catalog[detail];
    return `${GUILDS[guild][0]} ${T.guilds[guild]} · 🎲 ${roll}+ : ${T.gifts[gift]}`;
  }
  return T.heroCardEffects[kind];
}

GAMES.HEROES = () => {
  const { info, body, controls } = heroScreen;
  const { seats, companies, monsters, hand, actions, phase, current, inspiration } = state;
  const mine = seats.indexOf(state.you);
  if (heroPick.table !== state.table || heroPick.turn !== state.turn) heroPick = { table: state.table, turn: state.turn, kind: null, index: null, seat: heroPick.table === state.table ? heroPick.seat : null };
  if (heroPick.seat === null) heroPick.seat = mine >= 0 ? mine : 0;
  const shown = heroPick.seat;
  info.textContent = T.games.HEROES;
  const pick = (kind, index) => () => {
    Object.assign(heroPick, heroPick.kind === kind && heroPick.index === index ? { kind: null, index: null } : { kind, index });
    GAMES.HEROES();
  };
  const chosen = (kind, index) => heroPick.kind === kind && heroPick.index === index;
  const aim = actions && heroAim();

  const strip = seatStrip(seats, (_, seat) => {
    const { guilds, trophies, cards, leader } = companies[seat];
    return [el('strong', {}, `🏆${trophies.length}/${state.trophiesToWin}`), el('br'), `🂠 ${cards}`, el('br'), el('span', { className: 'hero-guilds' }, [leader, ...guilds.filter((guild) => guild !== leader)].map((guild) => GUILDS[guild][0]).join(''))];
  }, { acting: (_, seat) => seat === current, onclick: (seat) => { heroPick.seat = seat; GAMES.HEROES(); } });
  strip.children[shown].classList.add('shown');

  const lairs = el('div', { className: 'hero-row' }, ...monsters.map(([name, heroes, slay, fail], i) => {
    const button = el('button', { className: `hero-monster${chosen('MONSTER', i) ? ' chosen' : ''}`, onclick: pick('MONSTER', i) },
      el('span', { className: 'hero-icon' }, HERO_MONSTERS[name]), el('span', {}, T.heroMonsters[name]), el('small', {}, `👥${heroes} 🎲${slay}+`), el('small', {}, `💀 ≤${fail}`));
    return button;
  }));

  const company = companies[shown];
  const fellows = el('div', { className: 'hero-row' },
    guildCard('👑', T.guilds[company.leader], company.leader, { onclick: pick('LEADER', shown), chosen: chosen('LEADER', shown) }),
    ...company.heroes.map(({ hero, item, used, fresh, guild }, i) => {
      const target = aim && aim.fellows && aim.allowed(shown, i);
      const node = guildCard(GUILDS[guild][0], heroName(hero), guild, {
        small: `🎲${state.catalog[hero].roll}+ ${item ? HERO_CARDS[item.split(':')[0]] : ''}${shown === current && !used && fresh ? ' ✨' : ''}`,
        chosen: chosen('FELLOW', i), onclick: target ? () => aim.go(shown, i) : pick('FELLOW', i),
      });
      if (target) node.classList.add('target');
      if (used && shown === current) node.classList.add('spent');
      return node;
    }));
  const cards = mine < 0 ? null : el('div', { className: 'hero-row hero-hand' }, ...hand.map((code, i) => {
    const [icon, name] = heroCardText(code);
    const guild = code.startsWith('HERO:') ? state.catalog[code.slice(5)].guild : code.startsWith('MASK:') ? code.slice(5) : null;
    return guildCard(icon, name, guild, { chosen: chosen('CARD', i), onclick: pick('CARD', i) });
  }));
  const scroll = body.scrollTop;
  body.replaceChildren(...[strip, lairs, el('h2', { className: 'hero-title' }, shown === mine ? T.myCompany : T.companyOf(shortName(seats[shown]))), fellows,
    company.trophies.length > 0 && hintLine(company.trophies.map((name) => `🏆 ${HERO_MONSTERS[name]} ${T.heroRewards[heroReward(name)]}`).join(' · ')),
    cards && el('h2', { className: 'hero-title' }, T.myHand), cards].filter(Boolean));
  body.scrollTop = scroll;

  const nodes = phase === 'RESULT' ? [] : companies.map((one, seat) => one.complete && hintLine(T.guildsComplete(shortName(seats[seat]))));
  if (phase === 'RESULT') nodes.push(messageLine(T.champion(nameOf(state.winner))), endButtons());
  else if (phase === 'CHALLENGE' || phase === 'MODIFY') nodes.push(...heroAnswers());
  else {
    for (const event of state.news.slice(-2)) nodes.push(hintLine(heroNews(event)));
    nodes.push(...heroChoice(aim));
    if (actions) {
      nodes.push(messageLine(`${T.actionsLeft(state.actionsLeft)}${inspiration ? ` · 🎲 +${inspiration}` : ''}`));
      nodes.push(buttonRow(playButton(T.drawOne, { type: 'DRAW' }, '', state.actionsLeft < 1), playButton(T.renewHand, { type: 'RENEW' }, '', state.actionsLeft < 3),
        el('button', { textContent: T.endTurn, onclick: () => { if (state.actionsLeft < 1 || confirm(T.confirmHeroEnd)) play({ type: 'END' }); } })));
    } else nodes.push(messageLine(turnMessage()));
  }
  controls.replaceChildren(...nodes.filter(Boolean));
};

function guildCard(icon, name, guild, { small, chosen, onclick }) {
  const node = el('button', { className: `hero-card${chosen ? ' chosen' : ''}`, onclick }, el('span', { className: 'hero-icon' }, icon), el('span', {}, name), small && el('small', {}, small));
  node.style.setProperty('--guild', guild ? GUILDS[guild][1] : '#4b4467');
  return node;
}

/** The reward of a monster that may not be on display any more. */
const HERO_REWARDS = { TROLL: 'ATTACK', GHOST: 'GIFTS', SPIDER: 'CARD', YETI: 'CHALLENGE', OGRE: 'ACTION', HYDRA: 'GIFTS', KRAKEN: 'ACTION', DRAGON: 'ATTACK', VAMPIRE: 'CARD', GOLEM: 'CHALLENGE', MINOTAUR: 'ATTACK', SCORPION: 'GIFTS' };
const heroReward = (name) => HERO_REWARDS[name];

/** What the chosen card or hero can be aimed at: a hero of a company, or a whole company. */
function heroAim() {
  const { hand, companies, seats } = state;
  const mine = seats.indexOf(state.you);
  const { kind, index } = heroPick;
  if (kind === 'CARD' && state.actionsLeft > 0) {
    const card = (hand[index] || '').split(':')[0];
    const go = (target, fellow) => play({ type: 'PLAY', card: index, target, fellow });
    if (card === 'RING' || card === 'MASK') return { fellows: true, go, allowed: (seat, i) => seat === mine && !companies[seat].heroes[i].item };
    if (card === 'CHAIN') return { fellows: true, go, allowed: (seat, i) => seat !== mine && !companies[seat].heroes[i].item };
    if (card === 'FIREBALL') return { fellows: true, go, allowed: (seat) => seat !== mine };
    return null;
  }
  if (kind !== 'USE') return null;
  const { aimed, atHero } = state.catalog[companies[mine].heroes[index].hero];
  const go = (target, fellow = -1) => play({ type: 'USE', hero: index, target, fellow });
  return aimed ? { fellows: atHero, go, allowed: (seat) => seat !== mine } : null;
}

/** What the player has touched, and what can be done with it. */
function heroChoice(aim) {
  const { kind, index, seat: shown } = heroPick;
  const { seats, companies, hand, actions, monsters, actionsLeft } = state;
  const mine = seats.indexOf(state.you);
  const nodes = [];
  if (kind === 'MONSTER') {
    const [name, heroes, slay, fail, penalty, reward] = monsters[index];
    nodes.push(el('p', { className: 'star-detail' }, el('strong', {}, `${HERO_MONSTERS[name]} ${T.heroMonsters[name]}`), ` : ${T.monsterNeeds(heroes, slay)} ${T.heroPenalties[penalty](fail)} ${T.rewardIs} ${T.heroRewards[reward]}.`));
    if (actions) nodes.push(playButton(T.attackMonster, { type: 'ATTACK', monster: index }, 'primary', actionsLeft < 2 || companies[mine].heroes.length < heroes));
  } else if (kind === 'LEADER') {
    nodes.push(el('p', { className: 'star-detail' }, el('strong', {}, `👑 ${T.guilds[companies[shown].leader]}`), ` : ${T.leaderPowers[companies[shown].leader]}.`));
  } else if (kind === 'FELLOW' && companies[shown].heroes[index]) {
    const { hero, item, used, fresh } = companies[shown].heroes[index];
    nodes.push(el('p', { className: 'star-detail' }, el('strong', {}, heroName(hero)), ` · ${heroDetail(`HERO:${hero}`)}.`, item && ` ${heroCardText(item).join(' ')} : ${T.heroCardEffects[item.split(':')[0]]}.`));
    if (actions && shown === mine) {
      const { aimed } = state.catalog[hero];
      nodes.push(el('button', {
        className: 'primary', textContent: fresh ? T.useFree : T.useGift, disabled: used || item === 'CHAIN' || (!fresh && actionsLeft < 1),
        onclick: () => {
          if (!aimed) return play({ type: 'USE', hero: index });
          heroPick.kind = 'USE';
          const rivals = seats.map((_, seat) => seat).filter((seat) => seat !== mine);
          heroPick.seat = rivals.find((seat) => companies[seat].heroes.length) ?? rivals[0];
          return GAMES.HEROES();
        },
      }));
    }
  } else if (kind === 'CARD' && hand[index]) {
    const code = hand[index];
    nodes.push(el('p', { className: 'star-detail' }, el('strong', {}, heroCardText(code).join(' ')), ` : ${heroDetail(code)}.`));
    if (aim) nodes.push(hintLine(T.touchHero), ...heroSwitch(aim));
    else if (actions && !code.startsWith('MODIFIER') && code !== 'CHALLENGE') nodes.push(playButton(T.playCard, { type: 'PLAY', card: index }, 'primary', actionsLeft < 1 || (code === 'AWAKENING' && !state.salvage)));
  } else if (kind === 'USE' && aim) {
    nodes.push(hintLine(aim.fellows ? T.touchHero : T.choosePlayer));
    if (aim.fellows) nodes.push(...heroSwitch(aim));
    else nodes.push(el('div', { className: 'quest-buttons' }, ...seats.map((id, seat) => seat !== mine && el('button', { textContent: `${shortName(id)} 🂠${companies[seat].cards}`, onclick: () => aim.go(seat) })).filter(Boolean)));
  }
  return nodes;
}

/** Shows another company, for cards that aim at someone else. */
function heroSwitch(aim) {
  const seats = state.seats.map((_, seat) => seat).filter((seat) => state.companies[seat].heroes.some((_, i) => aim.allowed(seat, i)));
  if (!seats.length) return [hintLine(T.nobodyToAim)];
  if (seats.includes(heroPick.seat)) return [];
  return [el('div', { className: 'quest-buttons' }, ...seats.map((seat) => el('button', { textContent: T.companyOf(shortName(state.seats[seat])), onclick: () => { heroPick.seat = seat; GAMES.HEROES(); } })))];
}

/** A card or a roll that anyone may answer. */
function heroAnswers() {
  const { played, rolled, seats, hand, companies, monsters, answer } = state;
  const nodes = [];
  if (played) {
    const aimed = played.target >= 0 && companies[played.target].heroes[played.index];
    nodes.push(messageLine(T.heroPlays(shortName(seats[played.seat]), heroCardText(played.card).join(' '))),
      hintLine(`${heroDetail(played.card)}${aimed ? ` → ${heroName(aimed.hero)} (${shortName(seats[played.target])})` : ''}`));
    nodes.push(answer ? buttonRow(playButton(`🤺 ${T.challengeIt}`, { type: 'CHALLENGE' }, 'primary'), playButton(T.letItBe, { type: 'PASS' })) : hintLine(T.waitChallenge));
    return nodes;
  }
  const { hero, monster, target, index, dice, bonus, modifiers, total, need, seat } = rolled;
  const what = monster >= 0 ? `⚔️ ${HERO_MONSTERS[monsters[monster][0]]} ${T.heroMonsters[monsters[monster][0]]}` : `${heroName(companies[seat].heroes[hero].hero)} : ${T.gifts[state.catalog[companies[seat].heroes[hero].hero].gift]}`;
  const victim = target >= 0 ? ` → ${index >= 0 ? `${heroName(companies[target].heroes[index].hero)} (${shortName(seats[target])})` : shortName(seats[target])}` : '';
  const signed = (value) => `${value < 0 ? '−' : '+'} ${Math.abs(value)}`;
  nodes.push(hintLine(`${shortName(seats[seat])} · ${what}${victim}`),
    el('p', { className: `hero-roll ${total >= need ? 'good' : 'bad'}` }, el('span', { className: 'hero-dice' }, sixes(dice)), bonus ? ` ${signed(bonus)}` : '', modifiers ? ` ${signed(modifiers)} 🎲` : '', ` = ${total} ${total >= need ? '≥' : '<'} ${need}`));
  if (answer) {
    const values = [...new Set(hand.filter((code) => code.startsWith('MODIFIER')).map((code) => Number(code.split(':')[1])))].sort();
    nodes.push(el('div', { className: 'quest-buttons modifiers' },
      ...values.flatMap((value) => [playButton(`+${value}`, { type: 'MODIFY', value, plus: true }), playButton(`−${value}`, { type: 'MODIFY', value, plus: false })]), playButton(T.letItBe, { type: 'PASS' }, 'primary')));
  } else nodes.push(hintLine(T.waitModify));
  return nodes;
}

function heroNews({ kind, seat, card, other, dice, otherDice, total, need, success, value }) {
  const name = (i) => (i >= 0 ? shortName(state.seats[i]) : '');
  const what = kind === 'ATTACK' ? `${HERO_MONSTERS[card]} ${T.heroMonsters[card]}` : card && heroCardText(card).join(' ');
  return T.heroNews[kind]({ who: name(seat), what, other: name(other), dice: sixes(dice), otherDice: sixes(otherDice), total, need, success, value });
}
