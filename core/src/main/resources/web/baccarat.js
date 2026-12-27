'use strict';

SPOT_GAMES.BACCARAT = {
  board: () => [
    el('div', { className: 'spot-row main-row' }, spotCell('player', 'blue-spot'), spotCell('tie', 'green'), spotCell('banker', 'red-spot')),
    el('div', { className: 'spot-row' }, spotCell('pp'), spotCell('bp')),
  ],
  cell: (spot) => [
    el('strong', {}, T.spotLabel(spot)),
    el('span', { className: 'odds' }, { player: '1:1', banker: `${T.number(0.95)}:1`, tie: '8:1' }[spot] || '11:1'),
  ],
  draw: () => [el('div', { id: 'bc-hands', className: 'bc-hands' })],
  renderDraw() {
    const side = (name, winner, cards, total) => el('div', { className: `bc-hand${state.winner === winner ? ' winner' : ''}` },
      el('div', { className: 'pot' }, `${name}${cards.length ? ` : ${total}` : ''}`),
      el('div', { className: 'board fan' }, ...cards.map(card)));
    $('bc-hands').replaceChildren(
      side(T.spotLabel('player'), 'PLAYER', state.playerCards, state.playerTotal),
      side(T.spotLabel('banker'), 'BANKER', state.bankerCards, state.bankerTotal));
  },
  summary: () => T.baccaratResult[state.winner],
  past(winner) {
    const [spot, color] = { PLAYER: ['player', 'blue-spot'], BANKER: ['banker', 'red-spot'], TIE: ['tie', 'green'] }[winner];
    return el('span', { className: `past ${color}` }, T.spotLabel(spot)[0]);
  },
};
