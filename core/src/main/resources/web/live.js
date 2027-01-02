'use strict';

// The fast channel, for the games that cannot wait for a new state at each change.

/** What to do with the frames of each game. */
const FRAMES = {};

/** The last frame received, and the table it belongs to. */
let lastFrame = { table: null, number: 0 };
let following = false;

/** Called at each new state: follows the frames for as long as the game needs them. */
async function followFrames() {
  if (following || !state || !FRAMES[state.game]) return;
  following = true;
  while (state && FRAMES[state.game]) {
    const { game, table } = state;
    if (lastFrame.table !== table) lastFrame = { table, number: 0 };
    const abort = new AbortController();
    const timer = setTimeout(() => abort.abort(), 6000);
    try {
      const response = await fetch(`/api/live?since=${lastFrame.number}`, { headers: headers(), signal: abort.signal });
      const frame = await response.json();
      if (frame.table === table && state && state.table === table && frame.frame !== lastFrame.number) {
        lastFrame.number = frame.frame;
        FRAMES[game](frame);
      } else if (frame.table !== table) await new Promise((resolve) => setTimeout(resolve, 100));
    } catch {
      await new Promise((resolve) => setTimeout(resolve, 400));
    } finally {
      clearTimeout(timer);
    }
  }
  following = false;
}

/** Sends something on the fast channel. Losses are not reported, because the next one comes soon. */
async function sendLive(params) {
  try {
    const response = await fetch(`/api/live?${new URLSearchParams({ ...params, table: state.table })}`, { method: 'POST', headers: headers() });
    return response.ok;
  } catch {
    return false;
  }
}

// ---- Countdowns ----

let countdownEnd = 0;

/** A clock that runs by itself between two states. */
function countdown() {
  countdownEnd = performance.now() + state.secondsLeft * 1000;
  return el('span', { className: 'countdown' }, `⏱ ${state.secondsLeft}`);
}

setInterval(() => {
  for (const node of document.querySelectorAll('main:not([hidden]) .countdown')) {
    const left = Math.max(0, Math.ceil((countdownEnd - performance.now()) / 1000));
    node.textContent = `⏱ ${left}`;
    node.classList.toggle('urgent', left <= 10);
  }
}, 250);
