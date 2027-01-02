'use strict';

const starScreen = newScreen('STARS');
const CLANS = { NONE: ['', '#66757a'], CONDOR: ['🦅', '#2f6fb5'], PUMA: ['🐆', '#b5382c'], SERPENT: ['🐍', '#2c8449'], LLAMA: ['🦙', '#b98712'] };
const STAR_ICONS = {
  PORTER: '🧺', SLINGER: '🪨', MESSENGER: '🏃', HEALER: '🌿', WEAVER: '🧶', FEATHER: '🪶', GUARDIAN: '🛡️', EMPEROR: '👑', NEST: '🪺', SUN_TEMPLE: '🌞',
  CUB: '🐾', PROWLER: '🌑', SMITH: '⚒️', HUNTRESS: '🏹', THUNDER: '⚡', FORGE: '🔥', ARENA: '🏟️', VIPER: '🐍', POISONER: '🧪', WHISPERER: '🤫', ORACLE: '🔮',
  AMARU: '🐉', MARSH: '🌾', PYRAMID: '🔺', TRADER: '💰', SPY: '🕵️', CARAVAN: '🐪', QUEEN: '👸', MARKET: '🏪', OBSERVATORY: '🔭',
};
const GIFT_ICONS = ['🪙', '⚔️', '❤️', '🂠', '🔥', '🚫'];

/** What the player is looking at: a card of the market or in play, and the rival shown. */
let starPick = { table: null, turn: null, zone: null, index: null, rival: null };

const giftText = (gift) => gift.map((value, i) => (value ? `${GIFT_ICONS[i]}${value}` : '')).filter(Boolean).join(' ');

function starCard(name, { onclick, chosen, disabled, small } = {}) {
  const { clan, cost, gift, ally, offering, defense, guard } = state.catalog[name];
  const node = el(onclick ? 'button' : 'div', { className: `star-card${chosen ? ' chosen' : ''}${small ? ' small-card' : ''}${guard ? ' guard' : ''}`, ...(onclick ? { onclick, disabled: Boolean(disabled) } : {}) },
    el('span', { className: 'star-title' }, el('span', {}, `${STAR_ICONS[name]}${small ? '' : ` ${T.starCards[name]}`}`), cost > 0 && !small && el('strong', {}, String(cost))),
    el('span', { className: 'star-gift' }, giftText(gift), defense ? ` ${guard ? '🛡️' : '🧱'}${defense}` : ''),
    !small && ally && el('span', { className: 'star-more' }, `${CLANS[clan][0]}+ ${giftText(ally)}`),
    !small && offering && el('span', { className: 'star-more' }, `🗑️ ${giftText(offering)}`));
  node.style.setProperty('--clan', CLANS[clan][1]);
  return node;
}

GAMES.STARS = () => {
  const { info, body, controls } = starScreen;
  const { seats, lives, handSizes, cardCounts, inPlay, market, gold, force, trash, hand, actions, actor, phase, news } = state;
  const mine = seats.indexOf(state.you);
  const current = seats.indexOf(actor);
  if (starPick.table !== state.table || starPick.turn !== state.turn) {
    starPick = { table: state.table, turn: state.turn, zone: null, index: null, rival: starPick.table === state.table ? starPick.rival : null };
  }
  const rivals = seats.map((_, seat) => seat).filter((seat) => seat !== mine && lives[seat] > 0);
  if (!rivals.includes(starPick.rival)) starPick.rival = current >= 0 && current !== mine ? current : rivals[0] ?? null;
  const { rival } = starPick;
  const pick = (zone, index) => () => { Object.assign(starPick, starPick.zone === zone && starPick.index === index ? { zone: null, index: null } : { zone, index }); GAMES.STARS(); };
  const chosen = (zone, index) => starPick.zone === zone && starPick.index === index;
  info.textContent = T.games.STARS;
  const strip = seatStrip(seats, (_, seat) => [el('strong', {}, `❤️ ${lives[seat]}`), el('br'), `🂠 ${handSizes[seat]}/${cardCounts[seat]}`], {
    out: (_, seat) => lives[seat] <= 0, onclick: (seat) => { if (rivals.includes(seat)) { starPick.rival = seat; starPick.zone = null; GAMES.STARS(); } },
  });
  const row = (title, cards) => el('section', { className: 'star-row' }, title && el('h2', {}, title), el('div', { className: 'star-cards' }, ...cards));
  const table = [];
  if (rival !== null && inPlay[rival].length) table.push(row(T.cardsOf(shortName(seats[rival])), inPlay[rival].map((name, i) => starCard(name, { small: true, chosen: chosen('RIVAL', i), onclick: pick('RIVAL', i) }))));
  table.push(row(T.starMarket, [...market.map((name, i) => (name ? starCard(name, { chosen: chosen('MARKET', i), onclick: pick('MARKET', i) }) : el('div'))),
    starCard('MESSENGER', { chosen: chosen('MARKET', market.length), onclick: pick('MARKET', market.length) })]));
  if (mine >= 0 && inPlay[mine].length) table.push(row(T.myCardsInPlay, inPlay[mine].map((name, i) => starCard(name, { small: true, chosen: chosen('MINE', i), onclick: pick('MINE', i) }))));
  if (hand.length) table.push(row(T.myHand, hand.map((name, i) => starCard(name, { chosen: chosen('HAND', i), onclick: pick('HAND', i) }))));
  const scroll = body.scrollTop;
  body.replaceChildren(strip, ...table);
  body.scrollTop = scroll;

  const nodes = [];
  if (phase === 'RESULT') nodes.push(messageLine(T.champion(nameOf(state.winner))), endButtons());
  else {
    for (const { kind, seat, other, value, card } of news.slice(-2)) nodes.push(hintLine(T.starNews[kind](shortName(seats[seat]), other >= 0 ? shortName(seats[other]) : '', value, card && T.starCards[card])));
    const { zone, index } = starPick;
    if (zone) {
      const name = { HAND: hand, MINE: inPlay[mine] || [], RIVAL: inPlay[rival] || [], MARKET: [...market, 'MESSENGER'] }[zone][index];
      const { cost, gift, ally, offering, clan, defense, guard } = state.catalog[name];
      const words = (values) => values.map((count, i) => (count ? T.starGifts[i](count) : '')).filter(Boolean).join(', ');
      nodes.push(el('p', { className: 'star-detail' }, el('strong', {}, `${STAR_ICONS[name]} ${T.starCards[name]}`), ` : ${words(gift)}.`,
        ally && ` ${T.withAlly(CLANS[clan][0])} ${words(ally)}.`, offering && ` ${T.ifGivenUp} ${words(offering)}.`, defense ? ` ${T.isBase(defense, guard)}` : ''));
      const act = [];
      if (actions && zone === 'MARKET') act.push(playButton(T.buyFor(cost), { type: 'BUY', card: index }, 'primary', cost > gold));
      if (actions && zone === 'HAND') act.push(playButton(T.playCard, { type: 'PLAY', card: index }, 'primary'), trash > 0 && playButton(T.trashCard, { type: 'TRASH', from: 'hand', card: index }));
      if (actions && zone === 'MINE' && offering) act.push(playButton(T.giveUpCard, { type: 'OFFER', card: index }, 'primary'));
      if (actions && zone === 'RIVAL') act.push(playButton(T.destroyBase(defense), { type: 'ATTACK', target: rival, base: index }, 'primary', force < defense || (!guard && inPlay[rival].some((other) => state.catalog[other].guard))));
      if (act.length) nodes.push(buttonRow(...act));
    }
    if (actions) {
      const guarded = rival !== null && inPlay[rival].some((name) => state.catalog[name].guard);
      nodes.push(messageLine(`🪙 ${gold}   ⚔️ ${force}${trash ? `   🔥 ${trash}` : ''}`));
      if (trash > 0 && !hand.length && state.discard.length) nodes.push(el('button', { className: 'small', textContent: T.trashFromDiscard, onclick: openStarDiscard }));
      if (force > 0 && guarded) nodes.push(hintLine(T.guardFirst));
      nodes.push(buttonRow(
        hand.length ? playButton(T.playAll, { type: 'PLAY_ALL' }, 'primary') : force > 0 && rival !== null && playButton(T.attackWith(force, shortName(seats[rival])), { type: 'ATTACK', target: rival, base: -1 }, 'primary', guarded),
        el('button', { textContent: T.endTurn, onclick: () => { if ((!hand.length && !force && gold < 2) || confirm(T.confirmStarEnd)) play({ type: 'END' }); } })));
    } else nodes.push(messageLine(turnMessage()));
  }
  controls.replaceChildren(...nodes.filter(Boolean));
};

/** Cards already played or bought, one of which may be removed. */
function openStarDiscard() {
  const { controls } = starScreen;
  controls.replaceChildren(messageLine(T.trashWhich),
    el('div', { className: 'star-cards' }, ...state.discard.map((name, i) => starCard(name, { small: true, onclick: () => play({ type: 'TRASH', from: 'discard', card: i }) }))),
    el('button', { textContent: T.close, onclick: () => GAMES.STARS() }));
}
