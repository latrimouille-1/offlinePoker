'use strict';

// Pictures for the trumps. Like on French tarot cards, each one has its number in two corners and a scene
// between them. The scenes are our own small drawings, on the traditional themes: the ages of life, the
// times of the day, the elements, leisure and the seasons.

const TREE = (x, y, color) => `<path d="M${x - 0.8} ${y}h1.6v6h-1.6z" fill="#6b4a2b"/><circle cx="${x}" cy="${y - 2}" r="4.4" fill="${color}"/>`;
const RAYS = (x, y, r, color) => Array.from({ length: 12 }, (_, i) => {
  const [c, s] = [Math.cos((i * Math.PI) / 6), Math.sin((i * Math.PI) / 6)];
  return `<path d="M${x + c * (r + 1.3)} ${y + s * (r + 1.3)}L${x + c * (r + 3.4)} ${y + s * (r + 3.4)}" stroke="${color}" stroke-width="1"/>`;
}).join('');
const STARS = (points, color) => points.map(([x, y]) => `<circle cx="${x}" cy="${y}" r=".9" fill="${color}"/>`).join('');

/** Each scene is a background color and shapes, 28 wide and 20 high. */
const SCENES = {
  // Folly: a jester's hat.
  1: ['#f8e3b4', '<path d="M6 15Q3 4 9.5 8Q14 0 18.5 8Q25 4 22 15z" fill="#c22f35"/><path d="M14 2.5Q18 4 18.5 8Q25 4 22 15H14z" fill="#2c5aa0"/><path d="M5.5 14.5h17v3h-17z" fill="#e0a526"/><circle cx="5.5" cy="5.8" r="1.6" fill="#e0a526"/><circle cx="14" cy="2.8" r="1.6" fill="#e0a526"/><circle cx="22.5" cy="5.8" r="1.6" fill="#e0a526"/>'],
  // Childhood: a kite.
  2: ['#cfe8f5', '<path d="M0 17Q8 13 28 16V20H0z" fill="#6fa84f"/><path d="M16 1.5L22 7L15 13L11 6z" fill="#e0632f"/><path d="M16 1.5L15 13L11 6z" fill="#f3b63f"/><path d="M15 13Q10 13 10 16T4 18" stroke="#333" stroke-width=".7" fill="none"/>'],
  // Youth: two hearts.
  3: ['#fbe0e4', '<path d="M11 16L4.5 9.5A3.6 3.6 0 0 1 11 5.5A3.6 3.6 0 0 1 17.5 9.5z" fill="#d43d56"/><path d="M19 12L14.8 7.8A2.4 2.4 0 0 1 19 5A2.4 2.4 0 0 1 23.2 7.8z" fill="#f08a9b"/>'],
  // Maturity: a house.
  4: ['#dcebd3', '<path d="M0 17H28V20H0z" fill="#6fa84f"/><path d="M8 9H20V17.5H8z" fill="#fff6e0"/><path d="M6 9.5L14 3L22 9.5z" fill="#b5442e"/><path d="M12.5 12H15.5V17.5H12.5z" fill="#6b4a2b"/><path d="M17 11h2v2h-2zM9 11h2v2H9z" fill="#4a90c2"/>'],
  // Old age: a book and glasses.
  5: ['#e9dcc8', '<path d="M4 9Q9 7 14 9.5Q19 7 24 9V18Q19 16 14 18Q9 16 4 18z" fill="#fffdf6" stroke="#6b4a2b" stroke-width=".8"/><path d="M14 9.5V18" stroke="#6b4a2b" stroke-width=".8"/><g fill="none" stroke="#333" stroke-width="1"><circle cx="10" cy="5" r="2.7"/><circle cx="18" cy="5" r="2.7"/><path d="M12.7 5h2.6"/></g>'],
  // Morning: the sun rises.
  6: ['#fde2c4', `${RAYS(14, 14, 5, '#f0a030')}<circle cx="14" cy="14" r="5" fill="#f6b93b"/><path d="M0 14H28V20H0z" fill="#7fb069"/>`],
  // Midday.
  7: ['#9fd3f2', `${RAYS(14, 9, 4.6, '#f5b400')}<circle cx="14" cy="9" r="4.6" fill="#ffd447"/><path d="M0 18Q14 15 28 18V20H0z" fill="#e2c26b"/>`],
  // Evening: the sun sets over the sea.
  8: ['#f39a5b', '<circle cx="14" cy="12" r="5" fill="#ffe08a"/><path d="M0 12H28V20H0z" fill="#31507d"/><path d="M10 14h8M11.5 16h5M12.5 18h3" stroke="#ffe08a" stroke-width=".9"/>'],
  // Night.
  9: ['#1d2a56', `<path d="M17 3.5A6.5 6.5 0 1 0 20 14A5.5 5.5 0 0 1 17 3.5z" fill="#f7e7a6"/>${STARS([[5, 4], [23, 5], [6, 13], [24, 16], [20, 8]], '#fff')}`],
  // Earth and air: a balloon over the mountains.
  10: ['#d3ecf7', '<path d="M0 20L8 9L13 15L18 8L28 20z" fill="#8a7a63"/><path d="M8 9L10 12L6 12zM18 8L20.3 11H15.6z" fill="#fff"/><circle cx="12" cy="4.5" r="3.5" fill="#d43d3d"/><path d="M12 1V8" stroke="#ffd447" stroke-width="1.4"/><path d="M11 9h2v1.6h-2z" fill="#6b4a2b"/>'],
  // Water and fire.
  11: ['#fdebd0', '<path d="M14 1Q20 6 18.5 10.5Q17 14 14 14T9.5 10.5Q9 7 12 6Q14 4.5 14 1z" fill="#e4572e"/><path d="M14 7Q17 10 15.5 12.5H12.5Q11 10 14 7z" fill="#ffd447"/><path d="M0 14Q3.5 11.5 7 14T14 14T21 14T28 14V20H0z" fill="#2f7fb8"/>'],
  // Dance and music.
  12: ['#eadcf5', '<path d="M9 15V5L20 3V13" fill="none" stroke="#5b3a8c" stroke-width="1.6"/><path d="M9 7.5L20 5.5" stroke="#5b3a8c" stroke-width="1.6"/><ellipse cx="7.2" cy="15.3" rx="2.7" ry="2" fill="#5b3a8c"/><ellipse cx="18.2" cy="13.3" rx="2.7" ry="2" fill="#5b3a8c"/>'],
  // The market: a basket of fruit.
  13: ['#f6ecc9', '<path d="M8 10Q14 -3 20 10" fill="none" stroke="#8a5a2b" stroke-width="1.4"/><circle cx="10.5" cy="9" r="2.6" fill="#d43d3d"/><circle cx="15" cy="8.3" r="2.6" fill="#f0a030"/><circle cx="18.8" cy="9.3" r="2.2" fill="#6fa84f"/><path d="M5.5 10H22.5L20.5 18H7.5z" fill="#b5803f"/><path d="M6 12.5H22M7 15.2H21" stroke="#8a5a2b" stroke-width=".8"/>'],
  // The countryside.
  14: ['#d6eef8', `<path d="M0 15Q14 11 28 15V20H0z" fill="#8cc06a"/>${TREE(7, 10, '#3f8f4f')}${TREE(21, 11, '#57a85f')}<path d="M13 20Q12 17 14.5 15.5T14 12.5" stroke="#f1dfae" stroke-width="1.8" fill="none"/>`],
  // Painting.
  15: ['#f3efe6', '<path d="M14 2.5C21 2.5 25 6.5 24 11C23 15 18.5 12.5 17 14.5S17 18 13 18C7 18 3.5 14.5 4 10S8.5 2.5 14 2.5z" fill="#c99a5b"/><circle cx="9" cy="8" r="1.7" fill="#d43d3d"/><circle cx="14" cy="5.8" r="1.7" fill="#ffd447"/><circle cx="19" cy="8" r="1.7" fill="#2f7fb8"/><circle cx="8.5" cy="13" r="1.7" fill="#4f9f55"/>'],
  // Spring: a flower.
  16: ['#e3f4d7', '<path d="M14 9V20" stroke="#4f9f55" stroke-width="1.4"/><path d="M14 17Q8 17 7 12.5Q13 12.5 14 17zM14 18Q20 18 21 14Q15 14 14 18z" fill="#4f9f55"/><g fill="#e77fa6"><circle cx="14" cy="3.8" r="2.5"/><circle cx="17.4" cy="6.3" r="2.5"/><circle cx="16.1" cy="10.2" r="2.5"/><circle cx="11.9" cy="10.2" r="2.5"/><circle cx="10.6" cy="6.3" r="2.5"/></g><circle cx="14" cy="7.3" r="2" fill="#ffd447"/>'],
  // Summer: a beach umbrella.
  17: ['#a9dcf0', '<path d="M0 15H28V20H0z" fill="#f0d58c"/><path d="M14 4L16 18" stroke="#6b4a2b" stroke-width="1.1"/><path d="M4 11Q6 2.5 14 2.5T24 9.5z" fill="#d43d3d"/><path d="M10.5 10.5Q11 4 14 2.5Q17 4.5 18 10z" fill="#fffdf6"/>'],
  // Autumn: grapes.
  18: ['#f7dfb8', '<path d="M14 2V5" stroke="#6b4a2b" stroke-width="1.3"/><path d="M14 4.5Q19 0 23.5 4Q20.5 8 14 5z" fill="#c9762b"/><g fill="#6a3d8f"><circle cx="10" cy="7.5" r="2.3"/><circle cx="14" cy="7.5" r="2.3"/><circle cx="18" cy="8.5" r="2.3"/><circle cx="12" cy="11.3" r="2.3"/><circle cx="16" cy="11.8" r="2.3"/><circle cx="14" cy="15.3" r="2.3"/></g>'],
  // Winter: a snowman.
  19: ['#b9cfe4', `<path d="M0 16Q14 13.5 28 16V20H0z" fill="#fff"/><circle cx="14" cy="13.5" r="4.3" fill="#fff"/><circle cx="14" cy="7.2" r="3" fill="#fff"/><path d="M11 5H17M12 5V1.8H16V5z" stroke="#333" stroke-width="1" fill="#333"/><path d="M14 7.5L17.5 8.2L14 8.7z" fill="#e4772e"/><circle cx="13" cy="6.6" r=".5" fill="#333"/>${STARS([[4, 4], [23, 3], [6, 10], [22, 10], [25, 13]], '#fff')}`],
  // The game: a fan of cards.
  20: ['#2f6b4f', '<g stroke="#333" stroke-width=".5"><path d="M4.5 7L11 4L15.5 14.5L9 17.5z" fill="#fffdf6"/><path d="M10.5 3H17.5V15H10.5z" fill="#fffdf6"/><path d="M17 4L23.5 7L19 17.5L12.5 14.5z" fill="#fffdf6"/></g><path d="M18.3 13L15.8 10.4A1.5 1.5 0 0 1 18.3 8.7A1.5 1.5 0 0 1 20.8 10.4z" fill="#d43d3d"/><path d="M8 7.5L10 10.5L8.7 12.8L6.9 9.8z" fill="#1c2526"/>'],
  // Carnival: a mask and confetti.
  21: ['#4b2a6b', '<path d="M4 8Q9 4 14 8Q19 4 24 8Q24 15 18.5 15Q15.5 15 14 11.5Q12.5 15 9.5 15Q4 15 4 8z" fill="#f3c969"/><ellipse cx="9.5" cy="10" rx="2.6" ry="1.7" fill="#4b2a6b"/><ellipse cx="18.5" cy="10" rx="2.6" ry="1.7" fill="#4b2a6b"/><path d="M14 7Q12 3 14 .8Q16 3 14 7z" fill="#d43d3d"/><g><circle cx="4" cy="3" r="1" fill="#6fd0e8"/><circle cx="23" cy="3.5" r="1" fill="#f08a9b"/><circle cx="8" cy="18" r="1" fill="#8cc06a"/><circle cx="20" cy="17.8" r="1" fill="#6fd0e8"/><circle cx="14" cy="17.5" r="1" fill="#f08a9b"/></g>'],
  // The Excuse: a wandering musician's mandolin.
  x: ['#f8e3b4', '<path d="M17 8L24 1.5L25.8 3.3L19 10z" fill="#6b4a2b"/><ellipse cx="12" cy="12.5" rx="7.6" ry="5.6" transform="rotate(-42 12 12.5)" fill="#c9762b"/><circle cx="13.5" cy="11" r="2" fill="#4a2f18"/><path d="M8.5 16L23.5 2.5" stroke="#fffdf6" stroke-width=".7"/><circle cx="4.5" cy="4" r="1.2" fill="#c22f35"/><circle cx="8.5" cy="2.8" r="1" fill="#2c5aa0"/><circle cx="23.5" cy="15" r="1.2" fill="#c22f35"/>'],
};

/** The whole face of a trump, or of the Excuse, which carries a star. */
function trumpPicture(code) {
  const key = code === 'x' ? 'x' : code.slice(1);
  const [background, shapes] = SCENES[key];
  const index = `<text x="2.5" y="14.5">${key === 'x' ? '★' : key}</text>`;
  const node = el('span', { className: 'trump-picture' });
  node.innerHTML = `<svg viewBox="0 0 36 50" aria-hidden="true">${index}<g transform="rotate(180 18 25)">${index}</g>
    <svg x="4" y="17" width="28" height="16" viewBox="0 0 28 20" preserveAspectRatio="none"><rect width="28" height="20" fill="${background}"/>${shapes}</svg>
    <rect x="4" y="17" width="28" height="16" class="frame"/></svg>`;
  return node;
}
