// The card that names a building, and the camera's flights between buildings.
import * as THREE from 'three';
import { positionOf } from './rules.js';

/**
 * The number in large type, then its words stacked like its storeys, top storey first.
 * @param {HTMLElement} element
 */
export function createCard(element) {
  const make = (tag, className, text) => Object.assign(document.createElement(tag), { className, textContent: text });

  return {
    /**
     * @param {string} number
     * @param {string[]|null} words Most common first, or null for a number without words.
     */
    show(number, words) {
      const address = `row ${number.slice(0, 3)} · column ${number.slice(3)}`;
      const parts = [make('div', 'num cond', number)];
      if (words === null) {
        parts.push(make('div', 'addr', address), make('div', 'miss cond', 'no words: an empty lot'));
      } else {
        parts.push(make('div', 'addr', `${address} · ${words.length} ${words.length === 1 ? 'storey' : 'storeys'}`));
        const list = document.createElement('ol');
        words.forEach((word, storey) => {
          const item = make('li', 'cond', word);
          if (storey === 0) item.append(make('small', '', 'street level, most common'));
          list.prepend(item);
        });
        parts.push(list);
      }
      element.replaceChildren(...parts);
    },
    clear() {
      element.replaceChildren();
    },
  };
}

/** How long a flight takes, in seconds. */
const FLIGHT = 2.6;

/**
 * @param {THREE.PerspectiveCamera} camera
 * @param {object} controls MapControls; they're off while the camera flies.
 * @param {{reducedMotion: boolean}} options With reduced motion every flight is a cut.
 */
export function createFlights(camera, controls, options) {
  let { reducedMotion } = options, flight = null;

  /**
   * @param {THREE.Vector3} position Where the camera ends up.
   * @param {THREE.Vector3} target What it looks at.
   */
  function flyTo(position, target) {
    if (reducedMotion) {
      flight = null;
      camera.position.copy(position);
      controls.target.copy(target);
      camera.lookAt(target);
      controls.enabled = true;
      return;
    }
    flight = { t: 0, fromPosition: camera.position.clone(), fromTarget: controls.target.clone(), position, target };
    controls.enabled = false;
  }

  /** Advances the flight; call every frame. Returns whether it moved the camera. */
  function step(dt) {
    if (!flight) return false;
    flight.t = Math.min(1, flight.t + dt / FLIGHT);
    const e = flight.t * flight.t * (3 - 2 * flight.t);   // smoothstep
    const p = flight.fromPosition.clone().lerp(flight.position, e);
    // Height moves on a log scale, so the drop from 1,000 units to street level feels even.
    p.y = Math.exp(THREE.MathUtils.lerp(Math.log(flight.fromPosition.y), Math.log(flight.position.y), Math.pow(e, 0.7)));
    camera.position.copy(p);
    controls.target.copy(flight.fromTarget.clone().lerp(flight.target, e));
    camera.lookAt(controls.target);
    if (flight.t >= 1) {
      flight = null;
      controls.enabled = true;
    }
    return true;
  }

  return {
    flyTo,
    step,
    busy: () => flight !== null,
    /** Reduced motion turned on mid-flight lands it at once. */
    setReducedMotion(on) {
      reducedMotion = on;
      if (on && flight) flight.t = 1;
    },
    /**
     * A close-up from the street, a little to one side, looking at the building's middle.
     * @param {string} number
     * @param {number} height The building's height; 0 for an empty lot.
     */
    viewNumber(number, height) {
      const { x, z } = positionOf(number);
      flyTo(new THREE.Vector3(x + 2.4, Math.max(1.4, height * 0.9), z + 4.2), new THREE.Vector3(x, height * 0.55, z));
    },
  };
}
