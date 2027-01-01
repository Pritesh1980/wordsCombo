// The night the city stands in: renderer, camera and controls, ground, fog, bloom, and the frame loop.
import * as THREE from 'three';
import { MapControls } from 'three/addons/controls/MapControls.js';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';

/**
 * How long nothing has to change before the frame loop stops, in seconds. Longer than the controls take to glide to
 * a stop: they report only movement big enough to see, so the end of a glide has quiet frames in it.
 */
const REST = 1;

/**
 * @typedef {object} Scene
 * @property {THREE.WebGLRenderer} renderer
 * @property {THREE.Scene} scene
 * @property {THREE.PerspectiveCamera} camera
 * @property {MapControls} controls
 * @property {EffectComposer} composer
 * @property {{uFogColor: {value: THREE.Color}, uFogDensity: {value: number}, uFlash: {value: number},
 *            uFlashPos: {value: THREE.Vector3}}} uniforms Shared by every shader in the city.
 * @property {THREE.Color} sky The background and fog colour. Lightning lights it up; it's uFogColor's value.
 * @property {THREE.Color} fog The sky at rest.
 * @property {(callback: (dt: number, now: number) => boolean) => void} onFrame Called every frame, before drawing,
 *           with the seconds since the last frame (at most 0.1) and of frames so far. A callback returns true when it
 *           changed something that's drawn; a frame is drawn only then, or when the camera moves. There are no frames
 *           while the city rests: after a second without a change the loop stops, until wake() or requestRender().
 * @property {() => void} resize
 * @property {() => void} requestRender Draws the next frame, for a change no callback reports (a new selection).
 * @property {() => void} wake Starts the loop again if it had stopped, for something the callbacks are about to
 *           animate. The pointer and the wheel over the city already do.
 */

/**
 * @param {HTMLElement} container Gets the canvas.
 * @returns {Scene}
 */
export function createScene(container) {
  // No antialias: it multisamples the canvas, which only ever gets the composer's finished picture.
  const renderer = new THREE.WebGLRenderer({ antialias: false });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  container.append(renderer.domElement);

  const scene = new THREE.Scene();
  const fog = new THREE.Color(0.012, 0.016, 0.03);
  const sky = fog.clone();
  scene.background = sky;

  // Start over the whole city, looking down.
  const camera = new THREE.PerspectiveCamera(50, innerWidth / innerHeight, 0.05, 4000);
  camera.position.set(0, 1150, 1);

  // Mouse: drag to pan, right-drag to turn, scroll to zoom. Touch: one finger, pinch and twist.
  const controls = new MapControls(camera, renderer.domElement);
  // Draw only when something changed, and stop the loop when nothing has for a while, so an idle city costs nothing
  // (a phone or a laptop on battery). The controls say 'change' while the camera moves, damping included.
  let dirty = true, running = false, quiet = 0, last = null, now = 0;
  function wake() {
    quiet = 0;
    if (running) return;
    running = true;
    last = null;   // the rest doesn't count as time passing
    renderer.setAnimationLoop(frame);
  }
  function requestRender() {
    dirty = true;
    wake();
  }
  controls.addEventListener('change', requestRender);
  // A small drag may not be a 'change' until the next frames add to it, and the tooltip is worked out in a frame.
  for (const type of ['pointerdown', 'pointermove', 'pointerup', 'wheel']) {
    renderer.domElement.addEventListener(type, wake, { passive: true });
  }
  // After a GPU reset three.js gets its context back, but nothing has changed to say the city needs drawing.
  renderer.domElement.addEventListener('webglcontextrestored', requestRender);
  controls.enableDamping = true;
  controls.zoomToCursor = true;
  controls.maxPolarAngle = Math.PI / 2 - 0.04;
  controls.minDistance = 0.6;
  controls.maxDistance = 1600;

  const uniforms = {
    uFogColor: { value: sky },
    uFogDensity: { value: 0 },
    uFlash: { value: 0 },
    uFlashPos: { value: new THREE.Vector3() },
  };
  scene.add(createGround(uniforms));

  // Bloom makes the lit letters bleed a little, like windows at night.
  const composer = new EffectComposer(renderer);
  composer.addPass(new RenderPass(scene, camera));
  const bloom = new UnrealBloomPass(new THREE.Vector2(innerWidth, innerHeight), 0.55, 0.5, 0.55);
  composer.addPass(bloom);
  composer.addPass(new OutputPass());

  function resize() {
    camera.aspect = innerWidth / innerHeight;
    camera.updateProjectionMatrix();
    renderer.setSize(innerWidth, innerHeight);
    composer.setSize(innerWidth, innerHeight);
    requestRender();
  }

  const callbacks = [];
  function frame(time) {
    // A long pause (a background tab) counts as 0.1 s, so nothing jumps when the page comes back.
    const dt = last === null ? 0 : Math.min((time - last) / 1000, 0.1);
    last = time;
    now += dt;
    for (const callback of callbacks) if (callback(dt, now)) dirty = true;
    if (controls.enabled) controls.update(dt);
    if (!dirty) {
      quiet += dt;
      if (quiet >= REST) {
        running = false;
        renderer.setAnimationLoop(null);
      }
      return;
    }
    dirty = false;
    quiet = 0;
    // Fog thickens near the ground so street level has depth; from high up you see the whole city.
    uniforms.uFogDensity.value = 1 / (40 + 8 * Math.max(camera.position.y, 0));
    // The near plane follows the height, so depth precision goes where the camera is looking.
    const near = THREE.MathUtils.clamp(camera.position.y * 0.02, 0.03, 20);
    if (Math.abs(near - camera.near) > 1e-3) {
      camera.near = near;
      camera.updateProjectionMatrix();
    }
    composer.render();
  }

  addEventListener('resize', resize);
  resize();   // also starts the loop

  return { renderer, scene, camera, controls, composer, uniforms, sky, fog, onFrame: cb => callbacks.push(cb), resize,
           requestRender, wake };
}

/** Plain, and wide enough to fill the view from above. The streets are the empty rows and columns. */
function createGround(uniforms) {
  const ground = new THREE.Mesh(new THREE.PlaneGeometry(8000, 8000).rotateX(-Math.PI / 2), new THREE.ShaderMaterial({
    uniforms,
    vertexShader: /* glsl */`
      varying vec3 vWorld;
      void main() {
        vec4 world = modelMatrix * vec4(position, 1.0);
        vWorld = world.xyz;
        gl_Position = projectionMatrix * viewMatrix * world;
      }`,
    fragmentShader: /* glsl */`
      uniform vec3 uFogColor;
      uniform float uFogDensity;
      uniform float uFlash;
      uniform vec3 uFlashPos;
      varying vec3 vWorld;
      void main() {
        // Per pixel: the plane's corners are kilometres away, and a distance worked out there and interpolated
        // would fog the ground at the camera's feet.
        float dist = length(vWorld - cameraPosition);
        // Lightning lights the ground around where it strikes.
        float d = length(uFlashPos.xz - vWorld.xz);
        vec3 c = vec3(0.006, 0.008, 0.015) + vec3(0.5, 0.55, 0.75) * uFlash * (0.01 + 0.25 / (1.0 + d * d / 600.0));
        gl_FragColor = vec4(mix(uFogColor, c, exp(-pow(uFogDensity * dist, 2.0))), 1.0);
      }`,
  }));
  // Nothing is below the ground, so draw it first and keep it out of the depth buffer: from high up a one-storey
  // roof is closer to the ground than the depth buffer can tell apart, and the ground would win in patches.
  ground.material.depthWrite = false;
  ground.renderOrder = -1;
  return ground;
}
