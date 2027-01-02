// The city page: loads the dictionary, draws it, and wires up the controls.
import * as THREE from 'three';
import { loadCity } from './data.js';
import { createScene } from './scene.js';
import { createBuildings } from './buildings.js';
import { parseQuery } from './rules.js';
import { createCard, createFlights } from './ui.js';
import { createWeather } from './weather.js';

const body = document.body;
const status = document.getElementById('status');
// People who asked their device for less motion get cuts instead of camera flights, and no flashes. They may ask
// with the page open, even while it loads, so it's read when the city starts and followed after that.
const motion = matchMedia('(prefers-reduced-motion: reduce)');

/** The opening flight lands on MANNER's tower, or on the tallest one a dictionary without it has. */
const OPENING = '314458';
/** A press that moves further than this is a drag (pan or turn), not a click on a building. */
const CLICK_SLOP = 8;

start();

function openingOf(city) {
  if (city.indexOf.has(OPENING)) return OPENING;
  let tallest = 0;
  city.words.forEach((words, i) => { if (words.length > city.words[tallest].length) tallest = i; });
  return city.numbers[tallest];
}

function fail(reason) {
  body.dataset.state = 'error';
  status.textContent = `Couldn't load the city: ${reason}`;
}

/** Some machines have no WebGL 2 (GPU acceleration off, some VMs and remote desktops). */
function hasWebGL2() {
  const gl = document.createElement('canvas').getContext('webgl2');
  gl?.getExtension('WEBGL_lose_context')?.loseContext();   // only a probe: give the context back
  return !!gl;
}

async function start() {
  if (!hasWebGL2()) {
    fail("it needs WebGL 2, which this browser can't provide.");
    return;
  }
  let city;
  try {
    city = await loadCity(window.dictionary);
  } catch (error) {
    fail(error.message);
    return;
  }
  if (city.numbers.length === 0) {
    body.dataset.state = 'no-dictionary';
    status.textContent = 'The server has no dictionary loaded, so the city is empty.';
    return;
  }

  let view, buildings;
  try {
    view = createScene(document.getElementById('city'));
    buildings = createBuildings(city, view.uniforms, view.renderer);
  } catch (error) {
    fail(error.message);
    return;
  }
  view.scene.add(buildings.mesh);
  body.dataset.state = 'ready';

  const { camera, controls, renderer } = view;
  const cardElement = document.getElementById('card');
  const card = createCard(cardElement);
  const flights = createFlights(camera, controls, { reducedMotion: motion.matches });

  // The opening flight waits 1.4 s. If the visitor searches or picks a building first, their choice wins.
  let opening = null;
  /** Call before showing what the visitor chose. Screen readers read the card out from then on, not the opening's. */
  function visitorChose() {
    cardElement.setAttribute('aria-live', 'polite');
    if (opening === null) return;
    clearTimeout(opening);
    opening = null;
    controls.enabled = true;   // a search's flight turns them off again until it lands
  }

  /** Shows a number on the card and highlights its building; null clears both. */
  function select(number) {
    const index = number === null ? undefined : city.indexOf.get(number);
    buildings.select(index ?? -1);
    view.requestRender();
    if (number === null) card.clear();
    else card.show(number, index === undefined ? null : city.words[index]);
  }

  function goTo(number) {
    const index = city.indexOf.get(number);
    select(number);
    flights.viewNumber(number, index === undefined ? 0 : buildings.heightOf(index));
  }

  // ---- search: a 6-letter word or a 6-digit number; anything else is selected for retyping, and the page says why
  const q = document.getElementById('q'), problem = document.getElementById('problem');
  function setProblem(text) {
    problem.textContent = text;   // a new text node even for the same text, so a second try is read out too
    q.setAttribute('aria-invalid', String(text !== ''));
  }
  q.addEventListener('input', () => setProblem(''));
  q.addEventListener('keydown', event => {
    if (event.key !== 'Enter') return;
    const number = parseQuery(q.value);
    if (number === null) {
      setProblem('Search needs 6 letters (A to Z) or 6 digits.');
      q.select();
      return;
    }
    setProblem('');
    visitorChose();
    goTo(number);
    if (matchMedia('(pointer: coarse)').matches) q.blur();   // put the phone keyboard away to see the city
  });

  // ---- pointing: a click or tap picks a building; a mouse also gets a tooltip
  const ray = new THREE.Raycaster(), pointer = new THREE.Vector2(), tip = document.getElementById('tip');
  const canvas = renderer.domElement;
  // The mouse's last position, and whether the tooltip needs working out again (the mouse or the camera moved).
  // `press` is the one pointer that may turn out to be a click or tap; a second finger makes it a gesture instead.
  let press = null, mouse = null, tipStale = false;
  const down = new Set();

  function pick(clientX, clientY) {
    pointer.set(clientX / innerWidth * 2 - 1, -(clientY / innerHeight) * 2 + 1);
    ray.setFromCamera(pointer, camera);
    // Past this the fog lets through under 0.2% of a building's light, so there's nothing there to point at.
    ray.far = 2.5 / view.uniforms.uFogDensity.value;
    const hit = ray.intersectObject(buildings.mesh)[0];
    return hit ? hit.instanceId : null;
  }

  canvas.addEventListener('pointerdown', event => {
    if (event.isPrimary) down.clear();   // a new gesture: any pointer we lost track of is gone
    down.add(event.pointerId);
    press = down.size === 1 ? { id: event.pointerId, x: event.clientX, y: event.clientY } : null;
  });
  canvas.addEventListener('pointerup', event => {
    down.delete(event.pointerId);
    const tap = press && press.id === event.pointerId
                && Math.hypot(event.clientX - press.x, event.clientY - press.y) <= CLICK_SLOP;
    press = null;
    if (!tap) return;
    visitorChose();
    const index = pick(event.clientX, event.clientY);
    select(index === null ? null : city.numbers[index]);
  });
  canvas.addEventListener('pointercancel', event => {
    down.delete(event.pointerId);
    press = null;
  });
  canvas.addEventListener('pointermove', event => {
    // A press that has moved past the slop is a drag, even if it comes back to where it started.
    if (press && press.id === event.pointerId
        && Math.hypot(event.clientX - press.x, event.clientY - press.y) > CLICK_SLOP) press = null;
    if (event.pointerType === 'touch') return;   // no hover on a phone; a tap selects
    mouse = { x: event.clientX, y: event.clientY };
    tipStale = true;
  });
  canvas.addEventListener('pointerleave', () => { mouse = null; tip.style.display = 'none'; });
  controls.addEventListener('change', () => { tipStale = true; });

  function showTip({ x, y }) {
    const index = pick(x, y);
    if (index === null) {
      tip.style.display = 'none';
      return;
    }
    const words = city.words[index];
    const number = Object.assign(document.createElement('b'), { textContent: city.numbers[index] });
    const word = Object.assign(document.createElement('span'), { textContent: words[0] });
    tip.replaceChildren(number, ' ', word, words.length > 1 ? ` +${words.length - 1}` : '');
    Object.assign(tip.style, { display: 'block', left: `${x}px`, top: `${y}px` });
  }

  // ---- weather: simulated rain with lightning, and thunder; both off until asked for
  const rainStats = document.getElementById('rainStats');
  const count = n => n.toLocaleString('en');
  const weather = createWeather({
    ...view, city, buildings, reducedMotion: motion.matches,
    onStats({ lookups, found, strikes, last }) {
      const share = lookups ? (100 * found / lookups).toFixed(1) : '0.0';
      rainStats.textContent = `${count(lookups)} lookups · ${count(found)} found words (${share}%)` +
        (last ? ` · ${count(strikes)} ${strikes === 1 ? 'strike' : 'strikes'}, last ${last.number} ${last.word} +${last.rest}` : '');
    },
  });
  motion.addEventListener('change', () => {
    flights.setReducedMotion(motion.matches);
    weather.setReducedMotion(motion.matches);
  });
  toggle(document.getElementById('rain'), on => {
    weather.setRain(on);
    view.wake();
  });
  toggle(document.getElementById('thunder'), on => weather.setThunder(on));

  // For poking at from the console, and for the browser tests.
  window.city = {
    /** Strikes a building by its number; false if there's no building there. */
    strike(number) {
      const index = city.indexOf.get(number);
      if (index === undefined) return false;
      weather.strike(index);
      view.wake();
      return true;
    },
    /** The number of the building at a point on the screen, as a click there would pick it; null for none. */
    pick(x, y) {
      const index = pick(x, y);
      return index === null ? null : city.numbers[index];
    },
    skyFlash: () => weather.skyFlash(),
    /** The page's clock in seconds, which flashes are timed by. It stops while the city rests. */
    time: () => weather.time(),
    /** How many lightning flashes have been shown. */
    flashes: () => weather.flashes(),
  };

  let frames = 0;
  view.onFrame(dt => {
    const flew = flights.step(dt);
    const weatherChanged = weather.step(dt);
    if (flights.busy()) {
      tip.style.display = 'none';
      tipStale = true;
    } else if (tipStale && mouse) {
      showTip(mouse);
      tipStale = false;
    }
    // Tests wait for this: it's set once a frame with the buildings has been drawn.
    if (++frames === 2) body.dataset.buildings = String(city.numbers.length);
    return flew || weatherChanged;
  });

  // Open on the whole city from above, then drop to a tower. With reduced motion, cut straight there.
  if (motion.matches) goTo(openingOf(city));
  else {
    controls.enabled = false;
    opening = setTimeout(() => {
      opening = null;
      goTo(openingOf(city));
    }, 1400);
  }
}

/** A button that's on or off, shown with aria-pressed. */
function toggle(button, onChange) {
  button.addEventListener('click', () => {
    const on = button.getAttribute('aria-pressed') !== 'true';
    button.setAttribute('aria-pressed', String(on));
    onChange(on);
  });
}
