'use strict';

// The log of the evening: every game played since the casino opened, the last one first.

async function openLog() {
  let entries;
  try {
    ({ entries } = await (await fetch('/api/log', { headers: headers() })).json());
  } catch {
    toast(T.errors.NETWORK);
    return;
  }
  const time = (at) => new Date(at).toLocaleTimeString(document.documentElement.lang, { hour: '2-digit', minute: '2-digit' });
  const score = (kind, line) => {
    if (kind === 'CHIPS' || kind === 'POINTS') return gainNode(line.score);
    if (kind === 'SCORES') return T.number(line.score);
    return line.won ? '🏆' : '';
  };
  $('log-body').replaceChildren(...entries.map(({ game, at, kind, lines }) => el('section', { className: 'log-entry' },
    el('h2', {}, `${T.gameIcons[game]} ${T.games[game]}`, el('span', { className: 'hint' }, time(at))),
    el('ul', {}, ...lines.map((line) => el('li', { className: line.won ? 'won' : '' },
      el('span', {}, `${kind === 'SCORES' && line.won ? '🏆 ' : ''}${line.bot === null ? line.name : T.botNames[line.bot]}`), el('span', {}, score(kind, line))))),
    ['GAME', 'SCORES'].includes(kind) && lines.every((line) => !line.won) && el('p', { className: 'hint' }, T.noWinner))));
  $('log').hidden = false;
  $('log').scrollTop = 0;
}
