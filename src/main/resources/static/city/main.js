// The city page: loads the dictionary, draws it, and wires up the controls.
import * as THREE from 'three';
import { loadCity } from './data.js';
import { createScene } from './scene.js';
import { createBuildings } from './buildings.js';
import { positionOf } from './rules.js';

const body = document.body;
const status = document.getElementById('status');
// People who asked their device for less motion get cuts instead of camera flights, and no flashes.
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;

/** The opening flight lands on MANNER's tower. */
const OPENING = '314458';

start();

async function start() {
  let city;
  try {
    city = await loadCity();
  } catch (error) {
    body.dataset.state = 'error';
    status.textContent = `Couldn't load the city: ${error.message}`;
    return;
  }
  if (city.numbers.length === 0) {
    body.dataset.state = 'no-dictionary';
    status.textContent = 'The server has no dictionary loaded, so the city is empty.';
    return;
  }

  const view = createScene(document.getElementById('city'));
  const buildings = createBuildings(city, view.uniforms, view.renderer);
  view.scene.add(buildings.mesh);
  body.dataset.state = 'ready';

  // ---- camera flights: 2.6 s, eased, with the height moving on a log scale so the drop feels even
  const { camera, controls } = view;
  let flight = null;

  function flyTo(position, target) {
    if (reducedMotion) {
      camera.position.copy(position);
      controls.target.copy(target);
      camera.lookAt(target);
      controls.enabled = true;
      return;
    }
    flight = { t: 0, fromPosition: camera.position.clone(), fromTarget: controls.target.clone(), position, target };
    controls.enabled = false;
  }

  function stepFlight(dt) {
    if (!flight) return;
    flight.t = Math.min(1, flight.t + dt / 2.6);
    const e = flight.t * flight.t * (3 - 2 * flight.t);
    const p = flight.fromPosition.clone().lerp(flight.position, e);
    p.y = Math.exp(THREE.MathUtils.lerp(Math.log(flight.fromPosition.y), Math.log(flight.position.y), Math.pow(e, 0.7)));
    camera.position.copy(p);
    controls.target.copy(flight.fromTarget.clone().lerp(flight.target, e));
    camera.lookAt(controls.target);
    if (flight.t >= 1) {
      flight = null;
      controls.enabled = true;
    }
  }

  /** A close-up from the street, a little to one side, looking at the building's middle. */
  function viewNumber(number) {
    const index = city.indexOf.get(number), { x, z } = positionOf(number);
    const height = index === undefined ? 0 : buildings.heightOf(index);
    flyTo(new THREE.Vector3(x + 2.4, Math.max(1.4, height * 0.9), z + 4.2), new THREE.Vector3(x, height * 0.55, z));
  }

  let frames = 0;
  view.onFrame(dt => {
    stepFlight(dt);
    // Tests wait for this: it's set once a frame with the buildings has been drawn.
    if (++frames === 2) body.dataset.buildings = String(city.numbers.length);
  });

  // Open on the whole city from above, then drop to a tower. With reduced motion, cut straight there.
  if (reducedMotion) viewNumber(OPENING);
  else {
    controls.enabled = false;
    setTimeout(() => viewNumber(OPENING), 1400);
  }
}
