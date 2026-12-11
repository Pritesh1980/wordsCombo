// The page's word and number rules. They match the app's (Combo.lookupWord), so a search lands on the
// building the API would name. Numbers are 6-character strings everywhere: 012250 keeps its leading zero.

const SIX_LETTERS = /^[A-Za-z]{6}$/;
const SIX_DIGITS = /^[0-9]{6}$/;

/**
 * Each letter's position in the alphabet, modulo 10: A=1, B=2 ... J=0, K=1 ... T=0, U=1 ... Z=6.
 * @param {string} word 6 ASCII letters, in any case.
 * @returns {string} The 6-digit number, for example "813358" for HAMMER.
 */
export function numberOf(word) {
  let number = '';
  for (const letter of word.toUpperCase()) number += (letter.charCodeAt(0) - 64) % 10;
  return number;
}

/**
 * What the search box understands: 6 ASCII letters (a word) or 6 ASCII digits (a number).
 * @param {string} text What was typed; surrounding spaces are ignored.
 * @returns {string|null} The 6-digit number to show, or null for anything else.
 */
export function parseQuery(text) {
  const query = String(text ?? '').trim();
  if (SIX_LETTERS.test(query)) return numberOf(query);
  if (SIX_DIGITS.test(query)) return query;
  return null;
}

/**
 * Where a number stands: the first three digits are its row (z) and the last three its column (x),
 * so the million numbers make a 1,000 × 1,000 grid centred on the origin.
 * @param {string} number 6 digits.
 * @returns {{x: number, z: number}}
 */
export function positionOf(number) {
  return { x: parseInt(number.slice(3), 10) - 500, z: parseInt(number.slice(0, 3), 10) - 500 };
}
