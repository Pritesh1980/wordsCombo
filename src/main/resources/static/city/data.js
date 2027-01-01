// The dictionary as the page uses it, from GET /combo/numbers.

/**
 * How brightly a word's windows glow: a log scale of its English Wikipedia count, as a texel value (0-255).
 * Words the frequency list doesn't have (count 0) are barely lit.
 * @param {number} count
 * @returns {number} 14 for 0, otherwise 20 to 255.
 */
export function brightness(count) {
  if (count <= 0) return 14;
  const level = Math.round((Math.log10(count) - 0.5) / 5.5 * 255);
  return Math.min(255, Math.max(20, level));
}

/**
 * @typedef {object} City
 * @property {string[]} numbers 6-digit strings in ascending order; a building's index is its place here.
 * @property {string[][]} words Each building's words, most common (street level) first.
 * @property {number[][]} brightness Each word's brightness, from {@link brightness}.
 * @property {Map<string, number>} indexOf Number to building index.
 */

/**
 * @param {Object<string, {word: string, count: number}[]>} json The body of GET /combo/numbers.
 * @returns {City}
 */
export function parseCity(json) {
  // Sorted explicitly: JavaScript lists integer-like keys ("813358") before the rest ("012250"), so the
  // object's own key order isn't the number order.
  const numbers = Object.keys(json).sort();
  return {
    numbers,
    words: numbers.map(number => json[number].map(ranked => ranked.word)),
    brightness: numbers.map(number => json[number].map(ranked => brightness(ranked.count))),
    indexOf: new Map(numbers.map((number, index) => [number, index])),
  };
}

/**
 * @param {Promise<Response>} request The GET /combo/numbers that index.html makes, before any module has loaded.
 * @returns {Promise<City>} Rejects on a network error or a response that isn't 2xx.
 */
export async function loadCity(request) {
  const response = await request;
  if (!response.ok) throw new Error(`the server answered ${response.status}`);
  return parseCity(await response.json());
}
