'use strict';

const SEAT_COLORS = ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'];
const GROUP_COLORS = ['#8b5a3c', '#8fd0f0', '#d9489a', '#f09030', '#d83030', '#f5d93a', '#2f9e4f', '#2b4fb0', '#1c2526', '#a9c4bd'];
const SITE_ICONS = [
  '🏁', '🏄', '📜', '🛶', '💰', '🚂', '🐧', '🏃', '🌊', '🏜️', '⛓️', '🐦', '⚡', '🧱', '👑', '🚂', '🐆', '📜', '🏔️', '☁️',
  '🍹', '🦋', '🏃', '🦜', '🐒', '🚂', '🌋', '🦅', '💧', '⛵', '👮', '🧶', '🏰', '📜', '🏛️', '🚂', '🏃', '🕷️', '🛍️', '🦙',
];

/** What is open above the board: a site, the properties of a seat, or an exchange being prepared. */
let estatesPanel = null;

/** Without the robot of the bots, since space is short and the tokens show an initial. */
const seatName = (seat) => nameOf(state.seats[seat].id).replace(/^🤖\s*/u, '');
const siteLabel = (site) => `${SITE_ICONS[site]} ${T.siteNames[site]}`;

function seatToken(seat) {
  const node = el('span', { className: 'token' }, [...seatName(seat)][0]);
  node.style.background = SEAT_COLORS[seat];
  return node;
}

GAMES.ESTATES = () => {
  const { maxRounds } = state;
  $('es-info').textContent = T.estatesRound(Math.min(state.round, maxRounds || state.round), maxRounds);
  const seats = state.seats.map((_, seat) => seat);
  $('es-players').style.gridTemplateColumns = `repeat(${seats.length > 4 ? 4 : seats.length}, minmax(0, 1fr))`;
  $('es-players').replaceChildren(...seats.map(estatesSeat));
  renderEstatesBoard();
  renderEstatesControls();
  renderEstatesPanel();
};

function estatesSeat(seat) {
  const { id, cash, bankrupt, jail } = state.seats[seat];
  const classes = ['es-seat'];
  const waited = state.auction ? state.auction.bidders.includes(seat) && seat !== state.auction.leader : id === state.actor;
  if (waited) classes.push('acting');
  if (bankrupt) classes.push('out');
  return el('button', { className: classes.join(' '), onclick: () => openEstatesPanel({ seat }) },
    el('span', { className: 'name' }, seatToken(seat), ` ${seatName(seat)}`),
    el('span', {}, bankrupt ? T.ruined : `${jail ? '⛓️ ' : ''}${T.money(cash)}`));
}

/** Where a site goes around the board, as a row and a column from 1 to 11. */
function sitePlace(site) {
  if (site <= 10) return [11, 11 - site];
  if (site <= 20) return [21 - site, 1];
  if (site <= 30) return [1, site - 19];
  return [site - 29, 11];
}

function renderEstatesBoard() {
  const mover = state.seats[state.turnOf];
  const cells = state.sites.map((site, i) => {
    const tokens = state.seats.map((seat, n) => n).filter((n) => !state.seats[n].bankrupt && state.seats[n].position === i);
    const classes = ['site'];
    if (i % 10 === 0) classes.push('corner');
    if (i === mover.position && state.phase !== 'RESULT') classes.push('here');
    if (site.mortgaged) classes.push('mortgaged');
    const band = site.kind === 'STREET' && el('span', { className: 'band' },
      ...(site.houses === 5 ? [el('i', { className: 'hotel' })] : Array.from({ length: site.houses }, () => el('i'))));
    if (band) band.style.background = GROUP_COLORS[site.group];
    const node = el('button', { className: classes.join(' '), onclick: () => openEstatesPanel({ site: i }) },
      band,
      el('span', { className: 'site-icon' }, SITE_ICONS[i]),
      tokens.length > 0 && el('span', { className: `tokens${tokens.length > 2 ? ' many' : ''}` }, ...tokens.map(seatToken)));
    if (site.owner !== null) node.style.boxShadow = `inset 0 -4px 0 ${SEAT_COLORS[site.owner]}`;
    [node.style.gridRow, node.style.gridColumn] = sitePlace(i);
    node.setAttribute('aria-label', T.siteNames[i]);
    return node;
  });
  $('es-board').replaceChildren(...cells, el('div', { className: 'es-center' }, ...estatesCenter()));
}

function estatesCenter() {
  if (state.phase === 'RESULT') {
    return [el('p', { className: 'pot' }, T.champion(seatName(state.ranking[0]))),
      el('ol', { className: 'es-ranking' }, ...state.ranking.map((seat) =>
        el('li', {}, el('span', { className: 'name' }, seatToken(seat), ` ${seatName(seat)}`),
          el('strong', {}, state.seats[seat].bankrupt ? T.ruined : T.money(state.seats[seat].worth)))))];
  }
  const card = [...state.events].reverse().find((event) => event.type === 'CARD');
  // A card stays in sight until the next roll.
  const fresh = card && !state.events.slice(state.events.indexOf(card)).some((event) => event.type === 'ROLL');
  const lines = state.events.filter((event) => !(fresh && event === card)).slice(fresh ? -3 : -6);
  return [
    state.dice.length > 0 && el('div', { className: 'es-dice' }, ...state.dice.map((face) => die(face, 'es-die'))),
    fresh && el('div', { className: `es-card ${card.card[0] === 's' ? 'surprise' : 'gift'}` },
      el('strong', {}, `${card.card[0] === 's' ? '🏃' : '📜'} ${T.cardPiles[card.card[0]]}`), el('span', {}, T.estatesCards[card.card])),
    el('div', { className: 'es-events' }, ...lines.map((event) => el('p', {}, estatesEvent(event)))),
  ].filter(Boolean);
}

function estatesEvent(event) {
  const name = (seat) => (seat === null || seat === undefined ? null : seatName(seat));
  const type = event.type === 'LAND' && event.site === 10 ? 'VISIT' : event.type;
  return T.estatesEvents[type]({
    ...event,
    name: name(event.player),
    other: name(event.other),
    site: event.site === null ? null : T.siteNames[event.site],
    amount: event.amount === null ? null : T.money(event.amount),
  });
}

// ---- Controls ----

function renderEstatesControls() {
  const { phase, actions, seat } = state;
  const mine = seat === null ? null : state.seats[seat];
  const button = (textContent, params, className = '', disabled = false) =>
    el('button', { textContent, className, disabled, onclick: () => estatesAct(params) });
  const row = (...buttons) => el('div', { className: 'buttons' }, ...buttons);
  const nodes = [];
  const say = (text) => nodes.push(el('p', { className: 'message' }, text));

  if (phase === 'RESULT') {
    nodes.push(row(state.isHost && hallButton(), el('button', { className: 'primary', textContent: T.newGame, onclick: () => send('next') })));
  } else if (phase === 'AUCTION') {
    const { site, price, leader, bidders } = state.auction;
    say(`${T.auctionOf(siteLabel(site))} ${leader === null ? T.noBidYet : T.bestBid(T.money(price), seatName(leader))}`);
    if (actions) {
      nodes.push(row(...[10, 50, 100].map((step) =>
        button(T.money(price + step), { type: 'BID', amount: price + step }, 'primary', price + step > mine.cash)),
      button(T.pass, { type: 'PASS' })));
      nodes.push(el('p', { className: 'hint' }, T.auctionNote));
    } else {
      const names = bidders.filter((bidder) => bidder !== leader).map(seatName);
      if (names.length) nodes.push(el('p', { className: 'hint' }, T.waitingForBets(names)));
    }
  } else if (!actions) {
    const actor = state.players.find((player) => player.id === state.actor);
    if (phase === 'OFFER') nodes.push(offerNode(state.offer));
    if (actor) say(actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name));
    if (seat === null) nodes.push(el('p', { className: 'hint' }, T.estatesNext));
  } else if (phase === 'OFFER') {
    nodes.push(offerNode(state.offer), row(button(T.refuse, { type: 'REFUSE' }), button(T.accept, { type: 'ACCEPT' }, 'primary')));
  } else if (phase === 'DEBT') {
    const { amount, hopeless } = state.debt;
    say(hopeless ? T.hopelessDebt(T.money(amount)) : T.debtOf(T.money(amount), T.money(amount - mine.cash)));
    nodes.push(row(hopeless ? button(T.giveUp, { type: 'GIVE_UP' }, 'primary')
      : el('button', { className: 'primary', textContent: T.findMoney, onclick: () => openEstatesPanel({ seat }) })));
  } else if (phase === 'BUY') {
    const site = state.sites[state.offered];
    say(T.buyQuestion(siteLabel(state.offered)));
    nodes.push(row(button(T.toAuction, { type: 'DECLINE' }),
      button(T.buyFor(T.money(site.price)), { type: 'BUY' }, 'primary', mine.cash < site.price)));
  } else if (phase === 'ROLL') {
    say(mine.jail ? T.inJail(mine.jail) : T.yourTurn);
    nodes.push(row(
      mine.jail > 0 && button(T.bail(T.money(50)), { type: 'BAIL' }, '', mine.cash < 50),
      mine.jail > 0 && mine.passes > 0 && button(T.useCard, { type: 'PASS_CARD' }),
      button(mine.jail ? T.tryDouble : T.roll, { type: 'ROLL' }, 'primary')));
  } else {
    say(T.turnOver);
    nodes.push(row(button(T.endTurn, { type: 'END' }, 'primary')));
  }
  if (mine && !mine.bankrupt && phase !== 'RESULT' && phase !== 'AUCTION' && phase !== 'OFFER') {
    nodes.push(el('div', { className: 'buttons es-manage' },
      el('button', { textContent: T.myProperties, onclick: () => openEstatesPanel({ seat }) }),
      el('button', { textContent: T.exchange, disabled: !(actions && actions.offer), onclick: () => openEstatesPanel({ exchange: true }) })));
  }
  $('es-controls').replaceChildren(...nodes);
}

function offerNode({ from, to, give, take, giveCash, takeCash, giveCards, takeCards }) {
  const list = (sites, cash, cards) => [
    ...sites.map((site) => siteLabel(site) + (state.sites[site].mortgaged ? ` (${T.mortgaged})` : '')),
    cash > 0 && T.money(cash), cards > 0 && T.passCards(cards),
  ].filter(Boolean).join(', ');
  return el('div', { className: 'es-offer' },
    el('p', {}, el('strong', {}, T.gives(seatName(from))), ` ${list(give, giveCash, giveCards)}`),
    el('p', {}, el('strong', {}, T.gives(seatName(to))), ` ${list(take, takeCash, takeCards)}`));
}

async function estatesAct(params) {
  const { turn } = state;
  for (const node of document.querySelectorAll('#es-controls button, #es-panel-body button')) node.disabled = true;
  const done = await send('action', { ...params, turn });
  // The new state may have arrived before this answer did.
  if (state.game === 'ESTATES') GAMES.ESTATES();
  return done;
}

// ---- Panels ----

function openEstatesPanel(panel) {
  estatesPanel = panel;
  if (panel.exchange) renderExchange();
  renderEstatesPanel();
  $('es-panel').hidden = false;
  $('es-panel').scrollTop = 0;
}

function closeEstatesPanel() {
  estatesPanel = null;
  $('es-panel').hidden = true;
}

function renderEstatesPanel() {
  if (!estatesPanel) return;
  if (estatesPanel.exchange) {
    // The choices made so far stay, unless it is too late.
    if (!state.actions || !state.actions.offer) closeEstatesPanel();
    return;
  }
  if (estatesPanel.seat !== undefined) renderProperties(estatesPanel.seat);
  else renderSite(estatesPanel.site);
}

function siteHeading(i) {
  const { group, houses, mortgaged } = state.sites[i];
  const mark = el('span', { className: 'group-mark' });
  if (group >= 0) mark.style.background = GROUP_COLORS[group];
  const notes = [houses > 0 && T.buildings(houses), mortgaged && T.mortgaged].filter(Boolean).join(' · ');
  return el('span', { className: 'site-name' }, group >= 0 && mark, siteLabel(i), notes && el('span', { className: 'hint' }, ` ${notes}`));
}

function siteButtons(i) {
  const site = state.sites[i];
  const { actions } = state;
  if (!actions || site.owner !== state.seat) return null;
  const button = (type, label) => el('button', { className: 'small', textContent: label, onclick: () => estatesAct({ type, site: i }) });
  const nodes = [
    actions.build.includes(i) && button('BUILD', T.build(T.money(site.houseCost))),
    actions.sell.includes(i) && button('SELL', T.sellHouse(T.money(site.houseCost / 2))),
    actions.mortgage.includes(i) && button('MORTGAGE', T.mortgageFor(T.money(site.mortgage))),
    actions.redeem.includes(i) && button('REDEEM', T.redeemFor(T.money(site.redemption))),
  ].filter(Boolean);
  return nodes.length ? el('div', { className: 'site-buttons' }, ...nodes) : null;
}

function renderProperties(seat) {
  const { cash, worth, passes } = state.seats[seat];
  $('es-panel-title').textContent = seatName(seat);
  const mine = state.sites.map((site, i) => i).filter((i) => state.sites[i].owner === seat)
    .sort((a, b) => state.sites[a].group - state.sites[b].group || a - b);
  const debt = seat === state.seat && state.phase === 'DEBT' && state.actions;
  $('es-panel-body').replaceChildren(
    el('p', {}, T.wealth(T.money(cash), T.money(worth))),
    ...(debt ? [el('p', { className: 'problem' }, T.debtOf(T.money(state.debt.amount), T.money(Math.max(0, state.debt.amount - cash))))] : []),
    ...(passes ? [el('p', {}, T.passCards(passes))] : []),
    ...(mine.length ? [] : [el('p', { className: 'hint' }, T.noProperty)]),
    el('ul', { className: 'site-list' }, ...mine.map((i) => el('li', {}, siteHeading(i), siteButtons(i)))),
    ...(seat === state.seat ? [el('p', { className: 'hint' }, T.buildNote(state.housesLeft, state.hotelsLeft))] : []));
}

function renderSite(i) {
  const site = state.sites[i];
  $('es-panel-title').textContent = siteLabel(i);
  const line = (label, value) => el('li', { className: 'payout' }, el('span', {}, label), el('strong', {}, value));
  const rows = [];
  if (site.kind === 'STREET') {
    rows.push(line(T.rentBare, T.money(site.rents[0])), line(T.rentGroup, T.money(site.rents[0] * 2)),
      ...[1, 2, 3, 4, 5].map((houses) => line(T.buildings(houses), T.money(site.rents[houses]))),
      line(T.housePrice, T.money(site.houseCost)));
  } else if (site.kind === 'STATION') rows.push(...[1, 2, 3, 4].map((count) => line(T.stations(count), T.money(25 * 2 ** (count - 1)))));
  else if (site.kind === 'SERVICE') rows.push(line(T.services(1), T.timesDice(4)), line(T.services(2), T.timesDice(10)));
  const property = site.group >= 0;
  $('es-panel-body').replaceChildren(
    el('p', {}, T.siteNotes[i] || T.siteKinds[site.kind](T.money(site.price))),
    ...(property ? [
      el('p', {}, site.owner === null ? T.forSale(T.money(site.price)) : `${T.ownedBy(seatName(site.owner))}${site.mortgaged ? ` · ${T.mortgaged}` : ''}`),
      el('ul', {}, ...rows, line(T.mortgageValue, T.money(site.mortgage))),
      siteButtons(i) || '',
    ] : []));
}

/** The form of an exchange. It is only built once, to keep what has been chosen. */
function renderExchange(partner) {
  const others = state.seats.map((_, seat) => seat).filter((seat) => seat !== state.seat && !state.seats[seat].bankrupt);
  const other = partner === undefined ? others[0] : partner;
  $('es-panel-title').textContent = T.exchange;
  const select = el('select', { id: 'es-partner', onchange: () => renderExchange(Number(select.value)) },
    ...others.map((seat) => el('option', { value: seat, selected: seat === other }, seatName(seat))));
  const side = (seat, prefix, title) => {
    const free = state.sites.map((site, i) => i).filter((i) => state.sites[i].owner === seat && !state.sites[i].built);
    const { cash, passes } = state.seats[seat];
    return el('fieldset', { id: prefix },
      el('legend', {}, title),
      ...free.map((i) => el('label', { className: 'pick' }, el('input', { type: 'checkbox', value: i }), siteHeading(i))),
      passes > 0 && el('label', { className: 'pick' }, el('input', { type: 'checkbox', className: 'pass-card' }), T.passCards(1)),
      el('label', { className: 'field' }, T.moneyUpTo(T.money(cash)),
        el('input', { type: 'number', inputMode: 'numeric', min: 0, max: cash, value: '', placeholder: '0' })));
  };
  const read = (prefix) => {
    const box = $(prefix);
    return {
      sites: [...box.querySelectorAll('input[type=checkbox]:checked:not(.pass-card)')].map((input) => input.value).join(),
      cash: Number(box.querySelector('input[type=number]').value) || 0,
      cards: box.querySelector('.pass-card:checked') ? 1 : 0,
    };
  };
  $('es-panel-body').replaceChildren(
    el('label', { className: 'field' }, T.exchangeWith, select),
    side(state.seat, 'es-give', T.youGive), side(other, 'es-take', T.youGet(seatName(other))),
    el('p', { className: 'hint' }, T.exchangeNote),
    el('button', {
      className: 'primary',
      textContent: T.propose,
      onclick: () => {
        const give = read('es-give');
        const take = read('es-take');
        const something = ({ sites, cash, cards }) => sites || cash > 0 || cards > 0;
        if (!something(give) || !something(take)) { toast(T.exchangeEmpty); return; }
        if (give.cash > state.seats[state.seat].cash || take.cash > state.seats[other].cash) { toast(T.errors.NOT_ENOUGH_MONEY); return; }
        closeEstatesPanel();
        estatesAct({
          type: 'OFFER', to: other, give: give.sites, take: take.sites,
          giveCash: give.cash, takeCash: take.cash, giveCards: give.cards, takeCards: take.cards,
        });
      },
    }));
}

$('close-es-panel').onclick = closeEstatesPanel;
