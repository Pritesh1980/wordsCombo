// WCAG 2.3.1 (three flashes or below): every lightning flash on the page asks this first.

/**
 * @param {number} maxPerSecond
 * @returns {{tryFlash(now: number): boolean}} tryFlash allows a flash at `now` (seconds) only if fewer than
 *          maxPerSecond were allowed in the second before it, (now - 1, now]. A refused flash isn't counted.
 */
export function createFlashLimiter(maxPerSecond = 3) {
  const allowed = [];
  return {
    tryFlash(now) {
      while (allowed.length && allowed[0] <= now - 1) allowed.shift();
      if (allowed.length >= maxPerSecond) return false;
      allowed.push(now);
      return true;
    },
  };
}
