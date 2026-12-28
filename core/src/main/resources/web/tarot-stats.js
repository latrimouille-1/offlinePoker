'use strict';

// The statistics of the tarot games, worked out from the list of all deals.

/** One color per player, in the order of the score sheet. They stay distinct for color-blind people. */
const PLAYER_COLORS = ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'];
const BIDS = ['PETITE', 'GARDE', 'GARDE_SANS', 'GARDE_CONTRE'];

/** What the server last told, and the round it was asked for. */
let statistics = null;
let statisticsRound = null;

/** The deal looked at on the chart, or null for the last one. */
let chosenDeal = null;

const playerColor = (index) => PLAYER_COLORS[index] || '#9aa8a5';
const statName = ({ name, bot }) => (bot === null ? name : T.botNames[bot]);

function openStatistics() {
  chosenDeal = null;
  statistics = null;
  statisticsRound = null;
  $('stats-body').replaceChildren();
  $('stats').hidden = false;
  $('stats').scrollTop = 0;
  refreshStatistics();
}

/** Keeps the page up to date while it is open, once per deal. */
async function refreshStatistics() {
  const round = `${state.game} ${state.round}`;
  if ($('stats').hidden || statisticsRound === round) return;
  statisticsRound = round;
  try {
    statistics = await (await fetch('/api/tarot-statistics', { headers: headers() })).json();
  } catch {
    statisticsRound = null;
    toast(T.errors.NETWORK);
    return;
  }
  renderStatistics();
}

function renderStatistics() {
  const { players, deals } = statistics;
  if (!deals.length) {
    $('stats-body').replaceChildren(el('p', {}, T.noStatistics));
    return;
  }
  const lines = players.map((player, index) => playerStatistics(player, index, deals));
  const ranked = [...lines].sort((a, b) => b.points - a.points);
  const count = (test) => deals.filter(test).length;
  $('stats-body').replaceChildren(
    scoreChart(lines, deals.length),
    statisticsTable(T.statsBids, ranked, [...BIDS, 'taken', 'made'], T.statsBidsNote),
    statisticsTable(T.statsResults, ranked, ['played', 'positive', 'best', 'worst', 'average'], T.statsResultsNote),
    statisticsTable(T.statsExtras, ranked, ['partner', 'handfuls', 'miseres'],
      `${T.statsPetit(count((deal) => deal.petit))} · ${T.statsSlams(count((deal) => deal.slam))}`),
    el('section', {},
      el('h2', {}, T.statsDeals),
      el('ul', {}, ...deals.map((deal, i) => dealRow(deal, i + 1, players)).reverse())));
}

function playerStatistics(player, index, deals) {
  const played = deals.filter((deal) => deal.players.includes(index));
  const gain = (deal) => deal.points[deal.players.indexOf(index)];
  const gains = played.map(gain);
  const taken = played.filter((deal) => deal.taker === index);
  let total = 0;
  const line = {
    index,
    name: statName(player),
    points: player.points,
    // The score before the first deal, then after each one.
    totals: [0, ...deals.map((deal) => (total += deal.players.includes(index) ? gain(deal) : 0))],
    // The line starts just before the first deal of this player.
    since: deals.findIndex((deal) => deal.players.includes(index)),
    taken: taken.length,
    made: taken.length ? `${Math.round((100 * taken.filter((deal) => deal.made).length) / taken.length)} %` : '–',
    played: played.length,
    positive: gains.filter((points) => points > 0).length,
    best: signed(Math.max(...gains)),
    worst: signed(Math.min(...gains)),
    average: signed(Math.round(player.points / played.length)),
    partner: played.filter((deal) => deal.partner === index).length,
    handfuls: played.filter((deal) => deal.handfuls.includes(index)).length,
    miseres: played.filter((deal) => deal.miseres.includes(index)).length,
  };
  for (const bid of BIDS) line[bid] = taken.filter((deal) => deal.bid === bid).length;
  return line;
}

function statisticsTable(title, lines, columns, note) {
  const head = ['name', ...columns].map((column) => el('th', { scope: 'col' }, T.statsColumns[column]));
  return el('section', {},
    el('h2', {}, title),
    el('table', { className: 'stats-table' },
      el('thead', {}, el('tr', {}, ...head)),
      el('tbody', {}, ...lines.map((line) =>
        el('tr', {}, el('td', {}, line.name), ...columns.map((column) => el('td', {}, String(line[column]))))))),
    el('p', { className: 'hint' }, note));
}

function dealRow(deal, number, players) {
  const name = (index) => statName(players[index]);
  const partner = deal.partner === null ? '' : ` ${T.tarotWith(name(deal.partner))}`;
  return el('li', { className: 'deal-row' },
    el('div', { className: 'head' },
      el('span', { className: 'hint' }, String(number)),
      el('strong', { className: 'who' }, `${T.tarotContract(T.tarotBids[deal.bid], name(deal.taker))}${partner}`),
      el('strong', { className: deal.made ? 'gain' : 'loss' }, `${deal.made ? '✓' : '✗'} ${T.number(deal.halfPoints / 2)} / ${deal.target}`)),
    el('div', {}, deal.players.map((index, i) => `${name(index)} ${T.gain(deal.points[i])}`).join(' · ')));
}

// ---- The chart ----

function svg(tag, attributes, text) {
  const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, value);
  if (text !== undefined) node.textContent = text;
  return node;
}

/** Round values covering a range, which includes zero. */
function ticks(low, high) {
  const rough = (high - low) / 4 || 1;
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = Math.max(1, [1, 2, 5, 10].map((factor) => factor * power).find((value) => value >= rough));
  const values = [];
  for (let value = Math.floor(low / step) * step; value < high + step; value += step) values.push(value);
  return values;
}

function scoreChart(lines, count) {
  const width = 340;
  const height = 220;
  const all = lines.flatMap((line) => line.totals);
  const steps = ticks(Math.min(0, ...all), Math.max(0, ...all));
  const named = lines.length <= 5;
  const left = 8 + 6.5 * Math.max(...steps.map((value) => signed(value).length));
  const right = width - (named ? 74 : 10);
  const x = (deal) => left + ((right - left) * deal) / count;
  const y = (points) => 200 - (190 * (points - steps[0])) / (steps[steps.length - 1] - steps[0]);

  const chart = svg('svg', { viewBox: `0 0 ${width} ${height}`, tabindex: 0, role: 'img', 'aria-label': T.statsScores });
  for (const value of steps) {
    chart.append(
      svg('line', { class: value ? 'grid' : 'zero', x1: left, x2: right, y1: y(value), y2: y(value) }),
      svg('text', { x: left - 5, y: y(value) + 4, 'text-anchor': 'end' }, signed(value)));
  }
  const every = Math.ceil(count / 6);
  for (let deal = every; deal <= count; deal += every) {
    chart.append(svg('text', { x: x(deal), y: 215, 'text-anchor': 'middle' }, String(deal)));
  }
  const cross = svg('line', { class: 'cross', y1: 10, y2: 200 });
  chart.append(cross);
  for (const { index, totals, since } of lines) {
    const points = totals.map((value, deal) => `${x(deal).toFixed(1)},${y(value).toFixed(1)}`).slice(since);
    chart.append(svg('polyline', { class: 'line', stroke: playerColor(index), points: points.join(' ') }));
  }
  const dots = lines.map(({ index }) => svg('circle', { class: 'dot', r: 5, fill: playerColor(index) }));
  chart.append(...dots);
  if (named) {
    // Names at the end of the lines, pushed apart when they would overlap.
    const ends = lines.map((line) => ({ line, at: y(line.points) + 4 })).sort((a, b) => a.at - b.at);
    ends.forEach((end, i) => { if (i) end.at = Math.max(end.at, ends[i - 1].at + 13); });
    for (let i = ends.length - 1, limit = 204; i >= 0; i--, limit -= 13) ends[i].at = Math.min(ends[i].at, limit);
    for (const { line, at } of ends) {
      const name = [...line.name];
      chart.append(svg('text', { class: 'end', x: right + 9, y: at }, name.length > 8 ? `${name.slice(0, 7).join('')}…` : line.name));
    }
  }

  const title = el('p', { className: 'hint' });
  const legend = el('ul', { className: 'stats-legend' });
  const show = () => {
    const deal = chosenDeal === null ? count : Math.min(chosenDeal, count);
    title.textContent = T.statsAfter(deal);
    cross.setAttribute('x1', x(deal));
    cross.setAttribute('x2', x(deal));
    lines.forEach(({ totals, since }, i) => {
      dots[i].setAttribute('cx', x(deal));
      dots[i].setAttribute('cy', y(totals[deal]));
      dots[i].style.display = deal < since ? 'none' : '';
    });
    legend.replaceChildren(...[...lines].sort((a, b) => b.totals[deal] - a.totals[deal]).map(({ index, name, totals }) => {
      const key = el('span', { className: 'key' });
      key.style.background = playerColor(index);
      return el('li', {}, key, el('span', { className: 'who' }, name), el('strong', {}, signed(totals[deal])));
    }));
  };
  const look = (event) => {
    const box = chart.getBoundingClientRect();
    const at = ((event.clientX - box.left) * width) / box.width;
    chosenDeal = Math.max(0, Math.min(count, Math.round(((at - left) * count) / (right - left))));
    show();
  };
  chart.addEventListener('pointerdown', look);
  chart.addEventListener('pointermove', look);
  chart.addEventListener('keydown', ({ key }) => {
    const move = { ArrowLeft: -1, ArrowRight: 1 }[key];
    if (!move) return;
    chosenDeal = Math.max(0, Math.min(count, (chosenDeal === null ? count : chosenDeal) + move));
    show();
  });
  show();
  return el('section', { className: 'viz' },
    el('h2', {}, T.statsScores), title, chart, legend, el('p', { className: 'hint' }, T.statsHint));
}
