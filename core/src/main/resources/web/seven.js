'use strict';

const sevenOptions = () => [['target', 'pointsToWin', [100, 200, 300].map((count) => [count, String(count)]), 200]];

{
  /** The first card picked for a swap, as [seat, card]. */
  let picked = { key: null, card: null };
  const RANKS = { FREEZE: '❄️', THREE: '3', SECOND: '❤️', FOUR: '4', MORE: '1', SWAP: '🔁', STEAL: '🧲', DISCARD: '🗑️' };

  const face = (code, onclick, chosen) => {
    const action = code in RANKS;
    const kind = action ? 'action' : /^[+×]/.test(code) ? 'good' : /^[−÷]/.test(code) ? 'bad' : 'number';
    const node = el(onclick ? 'button' : 'span', { className: `sv-card ${kind}${chosen ? ' chosen' : ''}`, ...(onclick ? { onclick } : {}) },
      action ? (/^\d$/.test(RANKS[code]) ? `${RANKS[code]}↓` : RANKS[code]) : code);
    if (kind === 'number') node.style.setProperty('--hue', (parseInt(code, 10) * 137) % 360);
    if (action) node.setAttribute('aria-label', T.sevenCards[code]);
    return node;
  };

  const news = () => {
    const { last, seats } = state;
    if (!last) return '';
    const who = shortName(seats[last.seat]);
    const card = T.sevenCards[last.card] || last.card;
    if (last.effect === 'USED') {
      const [seat, , other] = last.option;
      return other >= 0 ? T.sevenSwapped(who, shortName(seats[seat]), shortName(seats[other])) : T.sevenUsed(who, card, shortName(seats[seat]));
    }
    return T.sevenNews[last.effect](who, card);
  };

  const render = () => {
    const { info, body, controls } = screens[state.game];
    const { seats, hands, status, points, totals, actions, toUse, last, phase } = state;
    const key = `${state.turn}`;
    if (picked.key !== key) picked = { key, card: null };
    info.textContent = T.sevenInfo(state.round, state.target);
    const options = actions && actions.options;
    const swap = options === 'SWAP';
    const use = (seat, card = -1, otherSeat = -1, otherCard = -1) => play({ type: 'USE', seat, card, otherSeat, otherCard });
    const tapCard = (seat, card) => {
      if (!swap) return use(seat, card);
      if (!picked.card || picked.card[0] === seat) picked.card = picked.card && picked.card[1] === card ? null : [seat, card];
      else return use(...picked.card, seat, card);
      return GAMES[state.game]();
    };
    const open = (seat, card) => (swap ? status[seat] !== 'BUSTED' : Array.isArray(options) && options.some(([s, c]) => s === seat && c === card));
    body.classList.toggle('many', seats.length > 5);
    body.replaceChildren(...seats.map((id, seat) => {
      const whole = open(seat, -1) && !swap;
      const note = status[seat] === 'BUSTED' ? T.sevenBusted : `${state.champion === seat ? '🎉 ' : status[seat] === 'STAYED' ? '✋ ' : ''}${points[seat]}`;
      const row = el(whole ? 'button' : 'div', {
        className: `sv-row ${status[seat].toLowerCase()}${seats[seat] === state.actor ? ' acting' : ''}${whole ? ' open' : ''}`, ...(whole ? { onclick: () => use(seat) } : {}),
      },
      el('span', { className: 'name' }, seatToken(seat, id), ` ${shortName(id)}`),
      el('span', { className: 'sv-points' }, el('strong', {}, note), ` · ${T.number(totals[seat])}`),
      el('span', { className: 'sv-hand' }, ...hands[seat].map((code, card) =>
        face(code, open(seat, card) ? () => tapCard(seat, card) : null, picked.card && picked.card[0] === seat && picked.card[1] === card))));
      if (last && last.seat === seat && ['DRAWN', 'BUST', 'SEVEN'].includes(last.effect) && row.lastChild.lastChild && hands[seat][hands[seat].length - 1] === last.card) row.lastChild.lastChild.classList.add('fresh');
      return row;
    }));

    const nodes = [el('p', { className: 'hint' }, news() || '\u00a0')];
    if (phase === 'RESULT') nodes.push(messageLine(T.champion(nameOf(seats[totals.indexOf(Math.max(...totals))]))), endButtons());
    else if (phase === 'ROUND') nodes.push(messageLine(state.champion === null ? T.sevenRoundOver : T.sevenFlipped(nameOf(seats[state.champion]))), endButtons(T.sevenNextRound));
    else if (toUse) nodes.push(el('div', { className: 'sv-use' }, face(toUse), messageLine(actions ? T.sevenChoose[toUse] || T.sevenChoose.OTHER : turnMessage())));
    else nodes.push(messageLine(turnMessage()));
    if (phase === 'PLAYING' && !toUse) nodes.push(buttonRow(playButton(T.sevenStay, { type: 'STAY' }, '', !actions), playButton(T.sevenHit, { type: 'HIT' }, 'primary', !actions)));
    controls.replaceChildren(...nodes);
  };

  const screens = { SEVEN: newScreen('SEVEN'), SEVEN_REVENGE: newScreen('SEVEN_REVENGE') };
  for (const game of Object.keys(screens)) {
    screens[game].body.classList.add('sv-stage');
    GAMES[game] = render;
  }
}
