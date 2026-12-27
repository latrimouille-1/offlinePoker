'use strict';

const $ = (id) => document.getElementById(id);
const hostKey = new URLSearchParams(location.hash.slice(1)).get('host');
const TOKEN_KEY = 'poker-token';
const NAME_KEY = 'poker-name';
const MAX_PLAYERS = 8;

let token = localStorage.getItem(TOKEN_KEY);
let state = null;
let pollAbort = null;
let cardsHidden = false;
let raiseOpenForTurn = null;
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
        for (const player of next.players) if (player.bot !== null) player.name = T.botNames[player.bot];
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

function render() {
  if (!state.you && token) setToken(null);
  const inLobby = state.phase === 'LOBBY';
  $('join-screen').hidden = Boolean(state.you);
  $('lobby-screen').hidden = !state.you || !inLobby;
  $('game-screen').hidden = !state.you || inLobby;
  if (!state.you || inLobby) $('menu').hidden = true;
  if (!state.you) return;
  if (inLobby) renderLobby();
  else renderGame();
  renderMenu();
}

function renderLobby() {
  $('lobby-count').textContent = T.playerCount(state.players.length);
  $('lobby-players').replaceChildren(...state.players.map(playerRow));
  $('lobby-wait').hidden = state.isHost;
  $('start-form').hidden = !state.isHost;
  $('lobby-bots').replaceChildren(...botButtons());
  $('start').disabled = state.players.length < 2;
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
    el('button', {
      textContent: T.endGame,
      onclick: () => confirm(T.confirmEndGame) && send('host/lobby'),
    }),
  ] : []));
}

const skipButton = (actor) => el('button', {
  textContent: T.skipTurn(actor.name),
  onclick: () => send('host/skip', { turn: state.turn }),
});

function card(code) {
  const suit = code[1];
  const rank = '23456789TJQKA'.indexOf(code[0]) + 2;
  // The variation selector keeps phones from drawing the suits as emoji.
  const symbol = { c: '♣', d: '♦', h: '♥', s: '♠' }[suit] + '\uFE0E';
  const node = el('span', { className: `card${'dh'.includes(suit) ? ' red' : ''}` },
    el('span', {}, T.cardRank[code[0]] || code[0]), el('span', {}, symbol));
  node.setAttribute('role', 'img');
  node.setAttribute('aria-label', T.cardName(rank, suit));
  return node;
}

function renderGame() {
  $('hand-info').textContent = T.handInfo(state.handNumber, state.smallBlind, state.bigBlind);
  $('pot').textContent = T.pot(state.pot);
  $('board').replaceChildren(...[0, 1, 2, 3, 4].map((i) =>
    (state.board[i] ? card(state.board[i]) : el('span', { className: 'card empty' }))));

  // Opponents are listed in playing order, starting from the player on your left.
  const seat = state.players.findIndex((player) => player.id === state.you);
  const opponents = [...state.players.slice(seat + 1), ...state.players.slice(0, seat)];
  $('opponents').replaceChildren(...opponents.map(opponentSeat));
  renderMessage();
  renderMe();
  renderControls();

  if (state.actions && notifiedTurn !== state.turn) {
    notifiedTurn = state.turn;
    if (navigator.vibrate) navigator.vibrate(150);
  }
}

const dealerButton = (player) => player.dealer && el('span', { className: 'dealer', textContent: 'D' });

function statusText(player) {
  if (!player.connected) return T.disconnected;
  if (state.phase !== 'PLAYING' && player.stack === 0) return T.outOfChips;
  if (!player.inHand) return '';
  if (player.allIn && state.phase === 'PLAYING') return T.lastAction.ALL_IN;
  return T.lastAction[player.lastAction] || '';
}

function opponentSeat(player) {
  const classes = ['seat'];
  if (player.id === state.actor) classes.push('acting');
  if (player.won) classes.push('winner');
  if (player.folded || !player.inHand) classes.push('out');
  const side = player.cards
    ? el('div', { className: 'side' }, ...player.cards.map(card))
    : el('div', { className: 'side' },
      el('div', { className: 'state' }, statusText(player)),
      player.bet > 0 && state.phase === 'PLAYING' && el('div', { className: 'bet' }, T.number(player.bet)));
  return el('li', { className: classes.join(' ') },
    el('div', {},
      el('div', { className: 'name' }, dealerButton(player), player.name),
      // The revealed cards take the place of the status, but not of this one.
      el('div', {}, player.cards && !player.connected ? T.disconnected : T.number(player.stack))),
    side);
}

function renderMessage() {
  const lines = [];
  const actor = state.players.find((player) => player.id === state.actor);
  if (state.phase === 'PLAYING') {
    if (state.actions) lines.push(T.yourTurn);
    else if (state.runout) lines.push(T.runout);
    else if (actor) lines.push(actor.connected ? T.waitingFor(actor.name) : T.waitingDisconnected(actor.name));
  } else {
    for (const player of state.players.filter((p) => p.won)) {
      const hand = state.revealed && player.value ? T.hand(player.value) : null;
      lines.push(player.id === state.you ? T.youWin(player.won, hand) : T.wins(player.name, player.won, hand));
    }
    if (state.phase === 'GAME_OVER') {
      const survivors = state.players.filter((player) => player.stack > 0);
      if (survivors.length === 1) lines.push(T.champion(survivors[0].name));
      else if (survivors.length) lines.push(T.botsWin);
    }
  }
  $('message').replaceChildren(...lines.map((line) => el('p', {}, line)));
}

function renderMe() {
  const player = me();
  $('me').className = `me${state.actions ? ' acting' : ''}`;
  const cards = player.cards && el('button', {
    className: `cards${player.folded ? ' folded' : ''}`,
    onclick: () => { cardsHidden = !cardsHidden; renderMe(); },
  }, ...player.cards.map((code) => (cardsHidden ? el('span', { className: 'card back' }) : card(code))));
  if (cards) cards.setAttribute('aria-label', cardsHidden ? T.showCards : T.hideCards);
  const hint = player.cards ? (cardsHidden ? T.showCards : T.hideCards) : '';
  $('me').replaceChildren(...[
    cards,
    el('div', { className: 'info' },
      el('div', {}, dealerButton(player), player.name),
      el('div', {},
        el('span', { className: 'stack-size' }, T.number(player.stack)),
        player.bet > 0 && state.phase === 'PLAYING' && el('span', { className: 'bet' }, ` ${T.placed(player.bet)}`)),
      player.value && !cardsHidden && !player.folded && el('div', {}, T.hand(player.value)),
      el('div', { className: 'hint' }, hint)),
  ].filter(Boolean));
}

function renderControls() {
  const { actions } = state;
  const player = me();
  const raising = Boolean(actions && actions.canRaise && raiseOpenForTurn === state.turn);
  $('raise-panel').hidden = !raising;
  $('game-screen').classList.toggle('raising', raising);
  $('action-buttons').hidden = raising;
  if (raising) return;

  const buttons = [];
  const button = (textContent, onclick, className = '') =>
    buttons.push(el('button', { textContent, onclick, className }));

  if (actions) {
    if (actions.canCheck) {
      button(T.check, () => act('CHECK'), 'primary');
    } else {
      button(T.fold, () => act('FOLD'));
      const allIn = actions.callAmount === player.stack;
      button((allIn ? T.callAllIn : T.call)(actions.callAmount), () => act('CALL'), 'primary');
    }
    if (actions.canRaise) button(state.currentBet ? T.raise : T.bet, openRaisePanel);
  } else if (state.phase === 'HAND_OVER') {
    if (player.stack === 0 && state.rebuysAllowed) button(T.rebuy, () => send('rebuy'), 'primary');
    if (state.players.filter((p) => p.stack > 0).length >= 2) {
      button(T.nextHand, () => send('next'), player.stack ? 'primary' : '');
    } else if (player.stack > 0) {
      buttons.push(el('p', {}, T.waitingPlayers));
    }
  } else if (state.phase === 'GAME_OVER') {
    if (state.isHost) button(T.newGame, () => send('host/lobby'), 'primary');
  } else if (state.phase === 'PLAYING') {
    const actor = state.players.find((p) => p.id === state.actor);
    if (state.isHost && actor && !actor.connected) buttons.push(skipButton(actor));
    else if (!player.inHand) buttons.push(el('p', {}, player.stack ? T.nextHandWait : T.busted));
    else if (player.folded) buttons.push(el('p', {}, T.foldedWait));
  }
  $('action-buttons').replaceChildren(...buttons);
}

async function act(type, raiseTo = 0) {
  const { turn } = state;
  for (const node of $('controls').querySelectorAll('button')) node.disabled = true;
  const result = await send('action', { type, raiseTo, turn });
  for (const node of $('controls').querySelectorAll('button')) node.disabled = false;
  if (result) raiseOpenForTurn = null;
  // The new state may have arrived before this answer did.
  renderControls();
}

// ---- Raise panel ----

/** The slider moves in steps of one small blind, with the all-in as its last position. */
function raiseAmount() {
  const { minRaiseTo, maxRaiseTo } = state.actions;
  return Math.min(minRaiseTo + Number($('raise-slider').value) * state.smallBlind, maxRaiseTo);
}

function setRaise(position) {
  $('raise-slider').value = position;
  const amount = raiseAmount();
  $('raise-confirm').textContent = amount === state.actions.maxRaiseTo ? T.allInAmount(amount)
    : state.currentBet ? T.raiseTo(amount) : T.betAmount(amount);
}

function openRaisePanel() {
  const { minRaiseTo, maxRaiseTo, callAmount } = state.actions;
  const positionOf = (amount) => Math.ceil((amount - minRaiseTo) / state.smallBlind);
  const potRaise = (share) => state.currentBet + (state.pot + callAmount) * share;
  raiseOpenForTurn = state.turn;
  $('raise-slider').max = positionOf(maxRaiseTo);
  $('presets').replaceChildren(...[
    [T.presetMin, 0],
    [T.presetHalf, positionOf(potRaise(0.5))],
    [T.presetPot, positionOf(potRaise(1))],
    [T.presetAllIn, positionOf(maxRaiseTo)],
  ].map(([textContent, position]) => el('button', { textContent, onclick: () => setRaise(position) })));
  setRaise(0);
  renderControls();
}

$('raise-slider').oninput = () => setRaise($('raise-slider').value);
$('raise-less').onclick = () => setRaise(Number($('raise-slider').value) - 1);
$('raise-more').onclick = () => setRaise(Number($('raise-slider').value) + 1);
$('raise-cancel').onclick = () => { raiseOpenForTurn = null; renderControls(); };
$('raise-confirm').onclick = () => act('RAISE', raiseAmount());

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

for (const node of document.querySelectorAll('[data-text]')) node.textContent = T[node.dataset.text];
$('offline').textContent = T.connectionLost;
$('double-every').append(...[0, 5, 10, 20].map((hands) => el('option', { value: hands }, T.doubleOption(hands))));
$('bot-level').append(...['EASY', 'NORMAL', 'HARD'].map((level) => el('option', { value: level }, T.botLevels[level])));
$('bot-level').value = 'NORMAL';
$('ranking').append(...T.ranking.map((name) => el('li', {}, name)));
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
  send('host/start', {
    startingStack: $('starting-stack').value,
    smallBlind: $('small-blind').value,
    doubleBlindsEvery: $('double-every').value,
    rebuysAllowed: $('rebuys').checked,
    botLevel: $('bot-level').value,
  });
};

$('open-menu').onclick = () => { $('menu').hidden = false; refreshInvite(); };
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
poll();
