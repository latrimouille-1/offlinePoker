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

/** Each game's screen, filled by its own file. */
const GAMES = {};

function render() {
  if (!state.you && token) setToken(null);
  const screen = !state.you ? 'join' : state.game ? state.game.toLowerCase() : state.phase.toLowerCase();
  for (const node of document.querySelectorAll('main')) node.hidden = node.id !== `${screen}-screen`;
  if (!state.you || state.phase === 'LOBBY') $('menu').hidden = true;
  if (!state.you) return;
  if (state.phase === 'LOBBY') renderLobby();
  else if (state.phase === 'HALL') renderHall();
  else {
    GAMES[state.game]();
    notifyTurn();
  }
  renderMenu();
}

/** Vibrates when it becomes this player's turn. */
function notifyTurn() {
  if (!state.actions || notifiedTurn === state.turn) return;
  notifiedTurn = state.turn;
  if (navigator.vibrate) navigator.vibrate(150);
}

/** The other players, in playing order from the one on your left. */
function opponents() {
  const seat = state.players.findIndex((player) => player.id === state.you);
  return [...state.players.slice(seat + 1), ...state.players.slice(0, seat)];
}

const isBroke = (player) => state.rebuysAllowed && (player.stack === 0 || (state.unit && !player.wager && player.stack < state.unit));
const rebuyButton = () => el('button', { className: 'primary', textContent: T.rebuy, onclick: () => send('rebuy') });
const hallButton = () => el('button', { textContent: T.backToHall, onclick: () => send('host/hall') });

function renderHall() {
  $('hall-wait').hidden = state.isHost;
  $('hall-games').replaceChildren(...['POKER', 'BLACKJACK', 'ROULETTE'].map((game) =>
    el('button', { className: 'game', disabled: !state.isHost, onclick: () => send('host/table', { game }) },
      el('span', { className: 'game-icon' }, T.gameIcons[game]),
      el('span', {},
        el('strong', {}, T.games[game]),
        el('span', { className: 'hint' }, T.gameHints[game])))));
  const gain = (player) => player.stack - state.startingStack * (1 + player.rebuys);
  const ranking = [...state.players].sort((a, b) => gain(b) - gain(a));
  $('hall-players').replaceChildren(...ranking.map((player) =>
    el('li', { className: player.connected ? '' : 'away' },
      el('span', {}, displayName(player), player.rebuys > 0 && el('span', { className: 'hint' }, ` · ${T.rebuys(player.rebuys)}`)),
      el('span', {}, `${T.number(player.stack)} `, gainNode(gain(player))))));
  $('hall-rebuy').replaceChildren(...(isBroke(me()) ? [rebuyButton()] : []));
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
        const idle = !['PLAYING'].includes(state.phase);
        if (idle || confirm(T.confirmHall)) send('host/hall').then((ok) => { if (ok) $('menu').hidden = true; });
      },
    }),
    el('button', {
      textContent: T.endGame,
      onclick: () => confirm(T.confirmEndGame) && send('host/lobby'),
    }),
  ].filter(Boolean) : []));
  $('menu-ranking').hidden = state.game !== 'POKER';
  $('menu-rules').hidden = !['BLACKJACK', 'ROULETTE'].includes(state.game);
  if (state.game) $('rules-text').replaceChildren(...(T.rules[state.game] || []).map((line) => el('li', {}, line)));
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
  $('offline').textContent = T.connectionLost;
  fillSelect('double-every', [0, 5, 10, 20].map((hands) => [hands, T.doubleOption(hands)]), 0);
  fillSelect('bot-level', Object.entries(T.botLevels), 'NORMAL');
  $('ranking').replaceChildren(...T.ranking.map((name) => el('li', {}, name)));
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
    doubleBlindsEvery: $('double-every').value,
    rebuysAllowed: $('rebuys').checked,
    botLevel: $('bot-level').value,
  });
};

for (const node of document.querySelectorAll('.open-menu')) {
  node.onclick = () => { $('menu').hidden = false; refreshInvite(); };
}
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
