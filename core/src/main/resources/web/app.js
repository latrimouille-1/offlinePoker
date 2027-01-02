'use strict';

const $ = (id) => document.getElementById(id);
const hostKey = new URLSearchParams(location.hash.slice(1)).get('host');
const TOKEN_KEY = 'poker-token';
const NAME_KEY = 'poker-name';
const LANGUAGE_KEY = 'casino-language';
const LANGUAGE_NAMES = { fr: 'Français', en: 'English' };
const MAX_PLAYERS = 8;

/** The texts in the current language. */
let T;

let token = localStorage.getItem(TOKEN_KEY);
let state = null;
let pollAbort = null;
let notifiedTurn = null;
let inviteUrls = [];
let inviteIndex = 0;
let inviteSignature = null;
let hotspot = null;

/** Creates an element. Children are nodes or strings, which are never parsed as HTML. */
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter((child) => child !== null && child !== undefined && child !== false));
  return node;
}

// ---- Server ----

function headers() {
  const result = {};
  if (token) result['X-Token'] = token;
  if (hostKey) result['X-Host'] = hostKey;
  return result;
}

/** Sends a command. Shows the error and returns null if it is refused. */
async function send(path, params = {}) {
  let response;
  let body;
  const abort = new AbortController();
  const timer = setTimeout(() => abort.abort(), 6000);
  try {
    response = await fetch(`/api/${path}?${new URLSearchParams(params)}`, {
      method: 'POST', headers: headers(), signal: abort.signal,
    });
    body = await response.json();
  } catch {
    toast(T.errors.NETWORK);
    return null;
  } finally {
    clearTimeout(timer);
  }
  if (response.ok) return body;
  // Other refusals come from a tap on an outdated screen, which the next state corrects.
  if (T.errors[body.error]) toast(T.errors[body.error]);
  return null;
}

/** Follows the game forever: each request returns when something changes, or after ten seconds. */
async function poll() {
  let failures = 0;
  for (;;) {
    const abort = new AbortController();
    pollAbort = abort;
    const timer = setTimeout(() => abort.abort(), 15000);
    try {
      const response = await fetch(`/api/state?since=${state ? state.version : 0}`, {
        headers: headers(), signal: abort.signal,
      });
      const next = await response.json();
      if (abort.signal.aborted) continue;
      failures = 0;
      $('offline').hidden = true;
      if (!state || next.version !== state.version) {
        nameBots(next);
        state = next;
        render();
      }
    } catch {
      if (abort.restart) continue;
      failures++;
      if (failures > 1) $('offline').hidden = false;
      await new Promise((resolve) => setTimeout(resolve, 1000));
    } finally {
      clearTimeout(timer);
    }
  }
}

function nameBots({ players }) {
  for (const player of players) if (player.bot !== null) player.name = T.botNames[player.bot];
}

function restartPoll() {
  if (!pollAbort) return;
  pollAbort.restart = true;
  pollAbort.abort();
}

function setToken(value) {
  token = value;
  if (value) localStorage.setItem(TOKEN_KEY, value);
  else localStorage.removeItem(TOKEN_KEY);
}

// ---- Rendering ----

const me = () => state.players.find((player) => player.id === state.you);
const displayName = (player) => (player.id === state.you ? `${player.name} (${T.you})` : player.name);

/** What each game draws, filled by its own file. */
const GAMES = {};
const CATEGORIES = {
  CASINO: ['POKER', 'BLACKJACK', 'ROULETTE', 'BACCARAT', 'SIC_BO', 'HORSES'],
  CARDS: ['TAROT', 'SEVEN', 'SEVEN_REVENGE', 'STARS', 'HEROES', 'PERUDO', 'YAMS'],
  QUESTS: ['RUINS', 'HORDE'],
  BOARDS: ['SETTLERS', 'ESTATES', 'VALLEY', 'TOYS', 'LUDO', 'CHESS', 'CHECKERS', 'REVERSI', 'CONNECT_FOUR', 'BATTLESHIP'],
  PARTY: ['DRAWING', 'WEREWOLF', 'CATEGORIES'],
  ACTION: ['LLAMAS', 'CRITTERS', 'BOMBS', 'SNAKES', 'BLOCKS'],
};
const CATEGORY_KEY = 'casino-category';

/** The games played on the shared betting screen of betting.js. */
const SPOT_GAMES = {};

function render() {
  if (!state.you && token) setToken(null);
  $('tr-popup').hidden = true;
  if (state.game !== 'ESTATES') closeEstatesPanel();
  const screen = !state.you ? 'join' : state.game ? (SPOT_GAMES[state.game] ? 'spot' : state.game.toLowerCase()) : state.phase.toLowerCase();
  for (const node of document.querySelectorAll('main')) node.hidden = node.id !== `${screen}-screen`;
  if (!state.you || state.phase === 'LOBBY') $('menu').hidden = true;
  // The game sheet closes when its game starts, or when everyone moves elsewhere.
  if (sheetPlace !== screen) closeSheet();
  if (!state.you) return;
  if (state.phase === 'LOBBY') renderLobby();
  else if (state.phase === 'HALL') renderHall();
  else {
    (GAMES[state.game] || renderSpotGame)();
    notifyTurn();
    followFrames();
  }
  renderMenu();
}

/** Vibrates when it becomes this player's turn. */
function notifyTurn() {
  if (!(state.actions || state.insuranceOffer) || notifiedTurn === state.turn) return;
  notifiedTurn = state.turn;
  if (navigator.vibrate) navigator.vibrate(150);
}

/** The other players, in playing order from the one on your left. */
function opponents() {
  const seat = state.players.findIndex((player) => player.id === state.you);
  return [...state.players.slice(seat + 1), ...state.players.slice(0, seat)];
}

const rebuyButton = () => el('button', { className: 'primary', textContent: T.rebuy, onclick: () => send('rebuy') });
const hallButton = () => el('button', { textContent: T.backToHall, onclick: () => send('host/hall') });

function renderHall() {
  $('hall-wait').hidden = state.isHost;
  const saved = localStorage.getItem(CATEGORY_KEY);
  const category = CATEGORIES[saved] ? saved : 'CASINO';
  $('hall-categories').replaceChildren(...Object.keys(CATEGORIES).map((name) => {
    const button = el('button', {
      textContent: T.categories[name],
      onclick: () => { localStorage.setItem(CATEGORY_KEY, name); renderHall(); },
    });
    button.setAttribute('aria-pressed', name === category);
    return button;
  }));
  $('hall-games').replaceChildren(...CATEGORIES[category].map((game) =>
    el('div', { className: 'game-row' },
      el('button', { className: 'game', onclick: () => chooseGame(game) },
        el('span', { className: 'game-icon' }, T.gameIcons[game]),
        el('span', {},
          el('strong', {}, T.games[game]),
          el('span', { className: 'hint' }, T.gameHints[game]))),
      helpButton(game))));
  const gain = (player) => player.stack - state.startingStack * (1 + player.rebuys);
  const ranking = [...state.players].sort((a, b) => gain(b) - gain(a));
  $('hall-players').replaceChildren(...ranking.map((player) =>
    el('li', { className: player.connected ? '' : 'away' },
      el('span', {}, displayName(player), player.rebuys > 0 && el('span', { className: 'hint' }, ` · ${T.rebuys(player.rebuys)}`)),
      el('span', {}, `${T.number(player.stack)} `, gainNode(gain(player))))));
  $('hall-stats').hidden = !state.tarotStarted;
  $('hall-log').hidden = !state.logStarted;
  $('hall-rebuy').replaceChildren(...(state.canRebuy ? [rebuyButton()] : []));
}

// ---- Help and options of a game ----

/** Options that only concern one game, asked for when the host picks it. */
const GAME_OPTIONS = { POKER: 'poker-options', PERUDO: 'perudo-options', TAROT: 'tarot-options', ESTATES: 'estates-options' };

/** The games where the host picks two players. */
const PAIR_GAMES = ['CHESS', 'CHECKERS', 'REVERSI', 'CONNECT_FOUR', 'BATTLESHIP', 'TOYS'];

/** Simple choices, as [parameter, name of its text, values with their texts, default value]. */
const MORE_OPTIONS = {
  SEVEN: () => sevenOptions(),
  SEVEN_REVENGE: () => sevenOptions(),
  LUDO: () => [['horses', 'horsesEach', [1, 2, 3, 4].map((count) => [count, String(count)]), 2]],
  DRAWING: () => [['turnsEach', 'turnsEach', [1, 2, 3].map((count) => [count, String(count)]), 2]],
  WEREWOLF: () => [['villagers', 'villageSize', [8, 7, 6, 5].map((count) => [count, String(count)]), 8]],
  CATEGORIES: () => [
    ['letters', 'letterCount', [3, 5, 8].map((count) => [count, String(count)]), 5],
    ['seconds', 'secondsPerLetter', [60, 90, 120].map((count) => [count, T.seconds(count)]), 90],
  ],
};
const questOptions = (sizes) => () => [
  ['team', 'teamSize', sizes.map((count) => [count, String(count)]), 4],
  ['difficulty', 'difficulty', ['EASY', 'NORMAL', 'HARD'].map((level, i) => [i, T.botLevels[level]]), 1],
];
MORE_OPTIONS.RUINS = questOptions([1, 2, 3, 4, 5]);
MORE_OPTIONS.HORDE = questOptions([1, 2, 3, 4, 5, 6]);
const optionsId = (game) => GAME_OPTIONS[game] || (PAIR_GAMES.includes(game) ? 'chess-options' : MORE_OPTIONS[game] ? 'more-options' : null);
/** Without bets to give back, leaving loses the game in progress. */
const LONG_GAMES = [...CATEGORIES.BOARDS, ...CATEGORIES.QUESTS, ...CATEGORIES.PARTY, 'YAMS', 'SEVEN', 'SEVEN_REVENGE', 'STARS', 'HEROES', 'CRITTERS'];
let sheetGame = null;
let sheetPlace = null;

function helpButton(game) {
  const button = el('button', { className: 'help', textContent: '?', onclick: () => openSheet(game, false) });
  button.setAttribute('aria-label', T.helpFor(T.games[game]));
  return button;
}

function chooseGame(game) {
  if (state.isHost && !optionsId(game)) send('host/table', { game });
  else openSheet(game, state.isHost);
}

function openSheet(game, withOptions) {
  sheetGame = game;
  sheetPlace = [...document.querySelectorAll('main')].find((node) => !node.hidden).id.replace('-screen', '');
  $('game-options').hidden = !withOptions;
  // As many seats as there are people, whenever possible.
  const people = state.players.filter((player) => player.bot === null).length;
  if (withOptions) $('tarot-players').value = people < 3 ? 4 : Math.min(people, 5);
  if (withOptions) fillOptions(game);
  // By default, the score sheet goes on.
  $('tarot-reset').value = '0';
  $('tarot-reset-field').hidden = !state.tarotStarted;
  for (const id of [...Object.values(GAME_OPTIONS), 'chess-options', 'more-options']) $(id).hidden = id !== optionsId(game);
  renderSheet();
  $('game-sheet').hidden = false;
  $('game-sheet').scrollTop = 0;
}

function fillOptions(game) {
  $('more-options').replaceChildren(...(MORE_OPTIONS[game] ? MORE_OPTIONS[game]() : []).map(([name, label, values, fallback]) => {
    const select = el('select', { id: `option-${name}`, name }, ...values.map(([value, text]) => el('option', { value }, text)));
    select.value = fallback;
    return el('div', { className: 'field' }, el('label', { htmlFor: select.id }, T[label]), select);
  }));
  if (!PAIR_GAMES.includes(game)) return;
  const chess = game === 'CHESS';
  $('first-label').textContent = chess ? T.whiteSide : T.firstSide;
  $('second-label').textContent = chess ? T.blackSide : T.secondSide;
  $('pair-note').textContent = chess ? T.chessSeatsNote : T.pairNote;
  fillPair();
}

/** Proposes two people if possible, or else a bot. */
function fillPair() {
  const people = state.players.filter((player) => player.bot === null);
  const mine = people.find((player) => player.id === state.you);
  const rival = people.find((player) => player !== mine);
  const options = [...people.map((player) => [player.id, player.name]), ['BOT', T.aBot]];
  const fill = (id, value) => {
    $(id).replaceChildren(...options.map(([key, text]) => el('option', { value: key }, text)));
    $(id).value = value;
  };
  fill('chess-white', mine ? mine.id : 'BOT');
  fill('chess-black', rival ? rival.id : 'BOT');
}

function closeSheet() {
  sheetGame = null;
  $('game-sheet').hidden = true;
}

function renderSheet() {
  if (!sheetGame) return;
  $('sheet-title').textContent = T.games[sheetGame];
  $('blinds-note').textContent = T.blindsNote(state.minimumBet);
  $('help-text').replaceChildren(...T.help[sheetGame].map(([title, ...lines]) =>
    el('section', {},
      el('h2', {}, title),
      el('ul', {}, ...lines.map((line) => (Array.isArray(line)
        ? el('li', { className: 'payout' }, el('span', {}, line[0]), el('strong', {}, line[1]))
        : el('li', {}, line)))))));
}

const gainNode = (gain) => el('span', { className: gain > 0 ? 'gain' : gain < 0 ? 'loss' : 'hint' }, T.gain(gain));

function renderLobby() {
  $('lobby-count').textContent = T.playerCount(state.players.length);
  $('lobby-players').replaceChildren(...state.players.map(playerRow));
  $('lobby-wait').hidden = state.isHost;
  $('start-form').hidden = !state.isHost;
  $('lobby-bots').replaceChildren(...botButtons());
}

function botButtons() {
  const free = MAX_PLAYERS - state.players.length;
  if (!state.isHost || !free) return [];
  const button = (textContent, count) => el('button', { textContent, onclick: () => send('host/bots', { count }) });
  return [el('div', { className: 'buttons' }, button(T.addBot, 1), free > 1 && button(T.fillWithBots, free))];
}

function playerRow(player) {
  const canRemove = state.isHost && player.id !== state.you;
  return el('li', { className: player.connected ? '' : 'away' },
    el('span', {}, displayName(player), player.connected ? null : ` · ${T.disconnected}`),
    canRemove && el('button', {
      className: 'small',
      textContent: T.remove,
      onclick: () => {
        // In the lobby, a bot has nothing to lose.
        const harmless = player.bot !== null && state.phase === 'LOBBY';
        if (harmless || confirm(T.confirmRemove(player.name))) send('host/kick', { id: player.id });
      },
    }));
}

function renderMenu() {
  $('menu-players').replaceChildren(...state.players.map(playerRow));
  const actor = state.players.find((player) => player.id === state.actor);
  $('menu-host').replaceChildren(...(state.isHost ? [
    ...botButtons(),
    ...(actor && actor.id !== state.you && actor.bot === null ? [skipButton(actor)] : []),
    state.game && el('button', {
      textContent: T.backToHall,
      onclick: () => {
        const idle = ['BETTING', 'HAND_OVER', 'GAME_OVER', 'RESULT'].includes(state.phase);
        if (idle || confirm(LONG_GAMES.includes(state.game) ? T.confirmLeaveGame : T.confirmHall)) send('host/hall').then((ok) => { if (ok) $('menu').hidden = true; });
      },
    }),
    el('button', {
      textContent: T.endGame,
      onclick: () => confirm(T.confirmEndGame) && send('host/lobby'),
    }),
  ].filter(Boolean) : []));
}

const skipButton = (actor) => el('button', {
  textContent: T.skipTurn(actor.name),
  onclick: () => send('host/skip', { turn: state.turn }),
});

function cardFace(code) {
  const suit = code[1];
  return {
    rank: T.cardRank[code[0]] || code[0],
    // The variation selector keeps phones from drawing the suits as emoji.
    symbol: { c: '♣', d: '♦', h: '♥', s: '♠' }[suit] + '\uFE0E',
    red: 'dh'.includes(suit),
    label: T.cardName('23456789TJQKA'.indexOf(code[0]) + 2, suit),
  };
}

function card(code) {
  const { rank, symbol, red, label } = cardFace(code);
  const node = el('span', { className: `card${red ? ' red' : ''}` }, el('span', {}, rank), el('span', {}, symbol));
  node.setAttribute('role', 'img');
  node.setAttribute('aria-label', label);
  return node;
}

/** A die, or a hidden one if there is no face. */
function die(face, className = '') {
  const pips = { 1: [4], 2: [2, 6], 3: [2, 4, 6], 4: [0, 2, 6, 8], 5: [0, 2, 4, 6, 8], 6: [0, 2, 3, 5, 6, 8] }[face] || [];
  const node = el('span', { className: `die ${face ? '' : 'unknown'} ${className}` });
  // Only built from the constants above, so writing it as markup is safe.
  node.innerHTML = `<svg viewBox="0 0 30 30">${pips.map((i) =>
    `<circle cx="${7 + (i % 3) * 8}" cy="${7 + Math.floor(i / 3) * 8}" r="${face === 1 ? 4.5 : 3}"/>`).join('')}</svg>`;
  if (face) {
    node.setAttribute('role', 'img');
    node.setAttribute('aria-label', String(face));
  }
  return node;
}

// ---- Invitation, on the host's phone only ----

async function refreshInvite() {
  if (!hostKey || document.hidden || ($('lobby-screen').hidden && $('menu').hidden)) return;
  try {
    const { urls } = await (await fetch('/api/addresses', { headers: headers() })).json();
    // Only the Android app can create a hotspot: there is none when the server runs on a computer.
    const nextHotspot = window.AndroidHost ? JSON.parse(window.AndroidHost.hotspot()) : null;
    const signature = JSON.stringify([urls, nextHotspot]);
    if (signature === inviteSignature) return;
    inviteSignature = signature;
    inviteUrls = urls;
    inviteIndex = 0;
    hotspot = nextHotspot;
    renderInvite();
  } catch { /* Retried on the next tick. */ }
}

function qrNode(text) {
  const code = qrcode(0, 'M');
  code.addData(text);
  code.make();
  return el('div', { className: 'qr', innerHTML: code.createSvgTag({ scalable: true, margin: 0 }) });
}

/** The format that phone cameras recognise as an invitation to join a Wi-Fi network. */
function wifiCode({ name, password }) {
  const escape = (text) => text.replace(/[\\;,:"]/g, '\\$&');
  return `WIFI:T:${password ? 'WPA' : 'nopass'};S:${escape(name)};P:${escape(password || '')};;`;
}

function hotspotNodes() {
  if (!hotspot || hotspot.status === 'UNSUPPORTED') return [el('p', {}, T.inviteSystemHotspot)];
  if (hotspot.status === 'STARTING') return [el('p', {}, T.hotspotStarting)];
  if (hotspot.status === 'ON') {
    return hotspot.name
      ? [
        el('p', {}, T.inviteWifi),
        qrNode(wifiCode(hotspot)),
        el('p', { className: 'address' }, T.wifiCredentials(hotspot.name, hotspot.password)),
      ]
      : [el('p', {}, T.hotspotNameless)];
  }
  const button = (textContent, onclick, className = '') => el('button', { textContent, onclick, className });
  return [
    hotspot.error && el('p', { className: 'problem' }, T.hotspotErrors[hotspot.error]),
    el('p', {}, T.hotspotIntro),
    button(T.createHotspot, () => window.AndroidHost.startHotspot(), 'primary'),
    hotspot.error === 'LOCATION_OFF' && button(T.locationSettings, () => window.AndroidHost.openLocationSettings()),
    button(T.hotspotSettings, () => window.AndroidHost.openNetworkSettings(), 'small'),
  ].filter(Boolean);
}

function renderInvite() {
  for (const container of [$('lobby-invite'), $('menu-invite')]) {
    const url = inviteUrls[inviteIndex];
    const nodes = [el('h2', {}, T.inviteTitle), ...hotspotNodes()];
    if (url) {
      nodes.push(el('p', {}, T.invitePage), qrNode(url), el('p', { className: 'address' }, url));
    } else if (!hotspot || hotspot.status === 'ON') {
      nodes.push(el('p', {}, T.noNetwork));
    }
    if (inviteUrls.length > 1) {
      nodes.push(el('button', {
        className: 'small',
        textContent: T.otherAddress,
        onclick: () => { inviteIndex = (inviteIndex + 1) % inviteUrls.length; renderInvite(); },
      }));
    }
    container.replaceChildren(...nodes);
  }
}

// ---- Page set-up ----

let toastTimer;
function toast(text) {
  $('toast').textContent = text;
  $('toast').hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { $('toast').hidden = true; }, 4000);
}

function fillSelect(id, options, fallback) {
  const selected = $(id).value || fallback;
  $(id).replaceChildren(...options.map(([value, text]) => el('option', { value }, text)));
  $(id).value = selected;
}

/** Shows everything in another language, on this phone only. */
function setLanguage(code) {
  T = LANGUAGES[code];
  document.documentElement.lang = code;
  document.title = T.title;
  for (const node of document.querySelectorAll('[data-text]')) node.textContent = T[node.dataset.text];
  for (const node of document.querySelectorAll('[data-label]')) node.setAttribute('aria-label', T[node.dataset.label]);
  for (const node of document.querySelectorAll('.open-help')) node.setAttribute('aria-label', T.helpLabel);
  $('offline').textContent = T.connectionLost;
  fillSelect('double-every', [0, 5, 10, 20].map((hands) => [hands, T.doubleOption(hands)]), 0);
  fillSelect('bot-level', Object.entries(T.botLevels), 'NORMAL');
  fillSelect('tarot-players', [3, 4, 5].map((count) => [count, String(count)]), 4);
  fillSelect('tarot-reset', [[0, T.tarotContinue], [1, T.tarotRestart]], 0);
  fillSelect('estates-rounds', [20, 30, 50, 0].map((rounds) => [rounds, T.estatesLength(rounds)]), 30);
  fillSelect('perudo-dice', [1, 2, 3, 4, 5, 6].map((count) => [count, String(count)]), 5);
  for (const box of document.querySelectorAll('.languages')) {
    box.setAttribute('role', 'group');
    box.setAttribute('aria-label', T.language);
    box.replaceChildren(...Object.entries(LANGUAGE_NAMES).map(([other, name]) => {
      const button = el('button', {
        textContent: name,
        type: 'button',
        lang: other,
        onclick: () => {
          localStorage.setItem(LANGUAGE_KEY, other);
          setLanguage(other);
        },
      });
      button.setAttribute('aria-pressed', other === code);
      return button;
    }));
  }
  inviteSignature = null;
  if (state) {
    nameBots(state);
    render();
    renderSheet();
  }
}

$('name').value = localStorage.getItem(NAME_KEY) || '';

$('join-form').onsubmit = async (event) => {
  event.preventDefault();
  const name = $('name').value.trim();
  const result = await send('join', { name });
  if (!result) return;
  localStorage.setItem(NAME_KEY, name);
  setToken(result.token);
  state = null;
  restartPoll();
};

$('start-form').onsubmit = (event) => {
  event.preventDefault();
  send('host/open', {
    startingStack: $('starting-stack').value,
    smallBlind: $('small-blind').value,
    rebuysAllowed: $('rebuys').checked,
    botLevel: $('bot-level').value,
  });
};

function openMenu() {
  $('menu').hidden = false;
  refreshInvite();
}
for (const node of document.querySelectorAll('.open-menu')) node.onclick = openMenu;
for (const node of document.querySelectorAll('.open-help')) {
  node.textContent = '?';
  node.onclick = () => openSheet(state.game, false);
}
$('close-sheet').onclick = closeSheet;
for (const node of document.querySelectorAll('.open-stats')) node.onclick = () => openStatistics();
$('hall-log').onclick = () => openLog();
$('close-log').onclick = () => { $('log').hidden = true; };
$('close-stats').onclick = () => { $('stats').hidden = true; };
$('game-options').onsubmit = (event) => {
  event.preventDefault();
  const selects = $(optionsId(sheetGame)).querySelectorAll('select');
  const options = Object.fromEntries([...selects].map((select) => [select.name, select.value]));
  send('host/table', { game: sheetGame, ...options });
};
$('close-menu').onclick = () => { $('menu').hidden = true; };

// A phone that wakes up holds a dead request: replace it at once.
document.addEventListener('visibilitychange', () => { if (!document.hidden) restartPoll(); });

// Keeps guests' screens on. Browsers only allow it after a tap; the Android app does it natively.
if (!hostKey) {
  const noSleep = new NoSleep();
  document.addEventListener('click', () => {
    if (!noSleep.isEnabled) Promise.resolve(noSleep.enable()).catch(() => {});
  });
}

setInterval(refreshInvite, 1500);

/** Called once every game's file is loaded. */
function startApp() {
  // Phones set to English start in English, and all others in French.
  const preferred = navigator.language.startsWith('en') ? 'en' : 'fr';
  const saved = localStorage.getItem(LANGUAGE_KEY);
  setLanguage(LANGUAGES[saved] ? saved : preferred);
  poll();
}
