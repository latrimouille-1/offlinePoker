'use strict';

const petitBac = newScreen('CATEGORIES');

/** The form of the current letter. It is only built once, to keep what is being written. */
let petitBacForm = { key: null, node: null, timer: null };

const petitBacAnswers = () => Object.fromEntries([...petitBacForm.node.querySelectorAll('input')].map((input, i) => [`a${i}`, input.value]));

GAMES.CATEGORIES = () => {
  const { info, body, controls } = petitBac;
  const { phase, seats, letter, number, scores } = state;
  const plays = seats.includes(state.you);
  info.textContent = T.letterInfo(number, state.count);
  const strip = seatStrip(seats, (_, seat) => T.number(scores[seat]), { acting: (_, seat) => phase === 'REVIEW' && !state.ready.includes(seat) });

  if (phase === 'WRITING') {
    const key = `${state.table}/${state.turn}`;
    if (petitBacForm.key !== key) {
      const inputs = state.categories.map((category, i) => el('label', { className: 'answer' }, T.petitBac[category],
        el('input', { maxLength: 30, autocomplete: 'off', spellcheck: false, enterKeyHint: 'next', disabled: !plays, oninput: savePetitBac, id: `answer-${i}` })));
      const node = el('form', { className: 'answers', onsubmit: (event) => {
        event.preventDefault();
        const fields = [...node.querySelectorAll('input')];
        (fields[fields.indexOf(document.activeElement) + 1] || document.activeElement).focus();
      } }, ...inputs, el('button', { hidden: true }));
      petitBacForm = { key, node, timer: null };
    }
    const head = el('div', { className: 'letter-row' }, el('strong', { className: 'letter' }, letter), countdown());
    // Moving the form would close the keyboard, so only what surrounds it changes.
    if (petitBacForm.node.parentNode === body && body.children.length === 3) {
      body.children[0].replaceWith(strip);
      body.children[1].replaceWith(head);
    } else body.replaceChildren(strip, head, petitBacForm.node);
    controls.replaceChildren(...(state.stoppedBy !== null ? [messageLine(T.stoppedBy(nameOf(seats[state.stoppedBy])))]
      : plays ? [el('button', {
        className: 'primary', textContent: T.stop,
        onclick: () => {
          const answers = petitBacAnswers();
          if (Object.values(answers).some((text) => !text.trim())) toast(T.stopEarly);
          else play({ type: 'STOP', ...answers });
        },
      })] : [hintLine(T.watching)]));
    return;
  }

  const top = body.scrollTop;
  const reviewing = phase === 'REVIEW';
  const sections = state.categories.map((category, i) => el('section', { className: 'review' },
    el('h2', {}, T.petitBac[category]),
    ...seats.map((id, author) => {
      const { text, points, refused } = state.answers[author][i];
      const refusing = refused.includes(seats.indexOf(state.you));
      const button = reviewing && plays && id !== state.you && text && el('button', {
        className: 'small', textContent: '👎', onclick: () => play({ type: 'REFUSE', author, category: i }),
      });
      if (button) {
        button.setAttribute('aria-pressed', refusing);
        button.setAttribute('aria-label', T.refuseAnswer(text));
      }
      return el('div', { className: `review-row${points ? '' : ' none'}` },
        seatToken(author, id), el('span', { className: 'text' }, text || '–', refused.length > 0 && el('span', { className: 'hint' }, ` 👎 ${refused.length}`)),
        button, el('strong', {}, String(points)));
    })));
  const ranking = seats.map((id, seat) => ({ id, seat, score: T.number(scores[seat]) })).sort((a, b) => scores[b.seat] - scores[a.seat]);
  body.replaceChildren(strip, ...(reviewing ? [el('p', { className: 'message' }, T.reviewLetter(letter))] : [rankingList(ranking)]), ...sections);
  body.scrollTop = top;
  const waiting = seats.filter((id, seat) => !state.ready.includes(seat)).map(nameOf);
  controls.replaceChildren(...(reviewing ? [
    state.actions ? buttonRow(playButton(T.agreed, { type: 'READY' }, 'primary')) : hintLine(T.waitingForBets(waiting)),
    ...(state.isHost && !state.actions ? [el('button', { className: 'small', textContent: T.goOnWithoutWaiting, onclick: () => send('host/launch') })] : []),
  ] : [messageLine(T.champion(nameOf(ranking[0].id))), endButtons()]));
};

function savePetitBac() {
  clearTimeout(petitBacForm.timer);
  petitBacForm.timer = setTimeout(() => sendLive(petitBacAnswers()), 300);
}
