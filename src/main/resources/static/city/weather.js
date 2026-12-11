// Simulated load-test weather: random six-digit lookups fall on the city like rain, and a lookup that finds
// three or more words strikes its building with lightning. Thunder follows if it's turned on.
import * as THREE from 'three';
import { Line2 } from 'three/addons/lines/Line2.js';
import { LineMaterial } from 'three/addons/lines/LineMaterial.js';
import { LineGeometry } from 'three/addons/lines/LineGeometry.js';
import { createFlashLimiter } from './flashes.js';
import { positionOf } from './rules.js';

/** Lookups a second, like the k6 load test. */
const RATE = 400;
/** Drops on screen at once, and how long one falls and splashes, in seconds. */
const POOL = 900, FALL = 0.45, SPLASH = 0.8;
/** 676 numbers have 3 or more words: at 400 random lookups a second, a strike every 4 s or so, in clumps. */
const STRIKE_WORDS = 3;
/** The sky lights up to a quarter of the way to this. */
const FLASH_SKY = new THREE.Color(0.32, 0.36, 0.55);
/** A flash fades with this time constant, in seconds. */
const FLASH_FADE = 0.06;
/** With reduced motion a bolt fades in and out over this long instead of flickering. */
const GENTLE_BOLT = 0.6;
/** A grid unit is about 10 m; sound covers 343 m a second, and thunder from further than 12 s away is silent. */
const METRES_PER_UNIT = 10, SPEED_OF_SOUND = 343, MAX_THUNDER_DELAY = 12;

/**
 * Midpoint displacement: split every segment, nudge the new point sideways, repeat.
 * @param {THREE.Vector3} a The start, kept as the first point.
 * @param {THREE.Vector3} b The end, kept as the last point.
 * @param {number} levels Rounds of splitting: 2^levels + 1 points.
 * @param {number} spread How far a midpoint moves sideways, as a share of its segment's length.
 * @param {() => number} random
 * @returns {THREE.Vector3[]}
 */
export function jagged(a, b, levels, spread, random = Math.random) {
  let points = [a, b];
  for (let level = 0; level < levels; level++) {
    const next = [points[0]];
    for (let k = 1; k < points.length; k++) {
      const p = points[k - 1], q = points[k], length = p.distanceTo(q);
      const mid = p.clone().lerp(q, 0.4 + random() * 0.2);
      mid.x += (random() - 0.5) * length * spread;
      mid.z += (random() - 0.5) * length * spread;
      next.push(mid, q);
    }
    points = next;
  }
  return points;
}

/**
 * @typedef {object} Stats
 * @property {number} lookups
 * @property {number} found Lookups that found words.
 * @property {number} strikes
 * @property {{number: string, word: string, rest: number}|null} last The building struck last: its number,
 *           its most common word and how many more it has.
 */

/**
 * @param {object} options
 * @param {THREE.Scene} options.scene
 * @param {import('./data.js').City} options.city
 * @param {import('./buildings.js').Buildings} options.buildings
 * @param {object} options.uniforms The scene's shared uniforms; lightning sets uFlash and uFlashPos.
 * @param {THREE.Color} options.sky Lit up by lightning.
 * @param {THREE.Color} options.fog The sky at rest.
 * @param {THREE.PerspectiveCamera} options.camera
 * @param {THREE.WebGLRenderer} options.renderer For sizing the drops.
 * @param {boolean} options.reducedMotion No sky or city flash, and bolts fade instead of flickering.
 * @param {() => number} [options.random]
 * @param {(stats: Stats) => void} options.onStats Called when the numbers change.
 */
export function createWeather({ scene, city, buildings, uniforms, sky, fog, camera, renderer, reducedMotion,
                                random = Math.random, onStats }) {
  const limiter = createFlashLimiter();
  const stats = { lookups: 0, found: 0, strikes: 0, last: null };
  const strikes = [], pendingStrikes = [], pendingHits = [];
  let raining = false, owed = 0, nextDrop = 0, now = 0, flashLevel = 0, flashes = 0;
  let audio = null, thunderOn = false;
  /** Whether a hit or a strike still lights a building, so its glow needs fading and sending to the GPU. */
  let glowing = false;
  /** Thunder playing or still on its way, so turning thunder off can silence it. */
  const sounding = new Set();

  // ---- rain: one point per lookup, falling for FALL seconds then splashing (blue for a miss, amber for a hit)
  const dropPosition = new Float32Array(POOL * 3), dropAge = new Float32Array(POOL).fill(-1);
  const dropTop = new Float32Array(POOL), dropHit = new Float32Array(POOL);
  const drops = new THREE.BufferGeometry();
  drops.setAttribute('position', new THREE.BufferAttribute(dropPosition, 3).setUsage(THREE.DynamicDrawUsage));
  drops.setAttribute('aAge', new THREE.BufferAttribute(dropAge, 1).setUsage(THREE.DynamicDrawUsage));
  drops.setAttribute('aTop', new THREE.BufferAttribute(dropTop, 1).setUsage(THREE.DynamicDrawUsage));
  drops.setAttribute('aHit', new THREE.BufferAttribute(dropHit, 1).setUsage(THREE.DynamicDrawUsage));
  const dropMaterial = new THREE.ShaderMaterial({
    uniforms: { uFogDensity: uniforms.uFogDensity, uScale: { value: 1 } },
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    vertexShader: /* glsl */`
      attribute float aAge;
      attribute float aTop;
      attribute float aHit;
      uniform float uScale;
      uniform float uFogDensity;
      varying float vAlpha;
      varying float vSplash;
      varying float vHit;
      void main() {
        float t = clamp(aAge / ${FALL}, 0.0, 1.0);
        float y = mix(60.0, aTop, t * t);
        vSplash = step(${FALL}, aAge);
        float s = clamp((aAge - ${FALL}) / ${SPLASH}, 0.0, 1.0);
        vAlpha = aAge < 0.0 ? 0.0 : vSplash > 0.5 ? 1.0 - s : 0.8;
        vHit = aHit;
        vec4 mv = modelViewMatrix * vec4(position.x, y + 0.03, position.z, 1.0);
        vAlpha *= exp(-pow(uFogDensity * length(mv.xyz), 2.0));   // splashes fade with the fog
        float size = vSplash > 0.5 ? mix(0.5, aHit > 0.5 ? 5.0 : 2.6, s) : 0.22;
        gl_PointSize = max(size * uScale / -mv.z, vSplash > 0.5 ? 3.0 : 1.5);
        gl_Position = projectionMatrix * mv;
      }`,
    fragmentShader: /* glsl */`
      varying float vAlpha;
      varying float vSplash;
      varying float vHit;
      void main() {
        float r = length(gl_PointCoord - 0.5) * 2.0;
        if (r > 1.0) discard;
        float shape = vSplash > 0.5 ? smoothstep(0.55, 0.8, r) * (1.0 - smoothstep(0.8, 1.0, r)) + 0.15 * (1.0 - r) : 1.0 - r;
        vec3 c = vHit > 0.5 ? vec3(1.0, 0.5, 0.15) * 2.0 : vec3(0.5, 0.65, 1.0);
        gl_FragColor = vec4(c * shape * vAlpha, 1.0);
      }`,
  });
  const dropPoints = new THREE.Points(drops, dropMaterial);
  dropPoints.frustumCulled = false;
  scene.add(dropPoints);

  function rain(dt) {
    owed += dt * RATE;
    while (owed >= 1) {
      owed--;
      const number = String(Math.floor(random() * 1e6)).padStart(6, '0');
      const index = city.indexOf.get(number), { x, z } = positionOf(number), k = nextDrop++ % POOL;
      dropPosition[k * 3] = x;
      dropPosition[k * 3 + 2] = z;
      dropAge[k] = 0;
      dropTop[k] = index === undefined ? 0 : buildings.heightOf(index);
      dropHit[k] = index === undefined ? 0 : 1;
      stats.lookups++;
      if (index !== undefined) {
        stats.found++;
        pendingHits.push([now + FALL, index]);
        if (city.words[index].length >= STRIKE_WORDS) pendingStrikes.push([now + FALL, index]);
      }
    }
  }

  // ---- lightning
  function boltLine(points, width, rgb) {
    const geometry = new LineGeometry();
    geometry.setPositions(points.flatMap(p => [p.x, p.y, p.z]));
    const material = new LineMaterial({ linewidth: width, transparent: true, depthWrite: false,
                                        blending: THREE.AdditiveBlending, opacity: 0 });
    material.color.setRGB(...rgb);   // above 1, so bloom gives it a halo
    material.resolution.set(innerWidth, innerHeight);
    const line = new Line2(geometry, material);
    line.computeLineDistances();
    line.frustumCulled = false;
    return line;
  }

  function strike(index) {
    const number = city.numbers[index], words = city.words[index];
    const { x, z } = positionOf(number), height = buildings.heightOf(index);
    const top = new THREE.Vector3(x + (random() - 0.5) * 50, 170, z + (random() - 0.5) * 50);
    const main = jagged(top, new THREE.Vector3(x, height, z), 7, 0.42, random);
    const group = new THREE.Group();
    group.add(boltLine(main, 3.2, [3.0, 3.3, 4.6]));
    for (let branch = 2 + Math.floor(random() * 3); branch > 0; branch--) {
      // Of the 129 points, top to bottom: branching from the middle keeps branches in view.
      const start = main[35 + Math.floor(random() * 70)];
      const end = start.clone().add(new THREE.Vector3((random() - 0.5) * 60, -(15 + random() * 45), (random() - 0.5) * 60));
      end.y = Math.max(end.y, height + 6);
      group.add(boltLine(jagged(start, end, 5, 0.5, random), 1.3, [1.4, 1.6, 2.6]));
    }
    scene.add(group);
    // A stroke, then one to three return strokes. Each is a flash only if the limiter allows it.
    const pulses = [{ at: 0, strength: 1, started: null }];
    for (let p = 1 + Math.floor(random() * 3), t = 0; p > 0; p--) {
      pulses.push({ at: t += 0.05 + random() * 0.13, strength: 0.45 + random() * 0.55, started: null });
    }
    const life = reducedMotion ? GENTLE_BOLT : pulses.at(-1).at + 0.5;
    // How strongly the bolt shows between flashes, fixed for its life: turning on reduced motion stops its flashes
    // but never brightens it.
    const fade = reducedMotion ? 1 : 0.35;
    strikes.push({ group, born: now, pulses, life, fade, index, position: new THREE.Vector3(x, 30, z) });
    stats.strikes++;
    stats.last = { number, word: words[0], rest: words.length - 1 };
    onStats({ ...stats });
    thunder(camera.position.distanceTo(new THREE.Vector3(x, height, z)));
  }

  function stepStrikes() {
    let total = 0, strongest = 0;
    for (let s = strikes.length - 1; s >= 0; s--) {
      const st = strikes[s], t = now - st.born;
      // How strongly this strike flashes now: its pulses that the limiter allowed, each fading from its start.
      let f = 0;
      if (!reducedMotion) {
        for (const pulse of st.pulses) {
          if (pulse.started === null && t >= pulse.at) {
            pulse.started = limiter.tryFlash(now) ? now : false;
            if (pulse.started !== false) {
              flashes++;
              if (pulse === st.pulses[0]) {   // the struck building blazes
                buildings.flash[st.index] = 2.5;
                glowing = true;
              }
            }
          }
          if (pulse.started !== null && pulse.started !== false) {
            f = Math.max(f, pulse.strength * Math.exp(-(now - pulse.started) / FLASH_FADE));
          }
        }
      }
      // The bolt flickers with its flashes; it also fades in and out gently, so a strike whose flashes were
      // refused (or any strike, with reduced motion) still shows.
      const gentle = Math.sin(Math.PI * THREE.MathUtils.clamp(t / st.life, 0, 1));
      const opacity = Math.max(Math.min(1, f * 1.5), st.fade * gentle);
      for (const line of st.group.children) line.material.opacity = opacity;
      // A far strike still lights the sky a little.
      const near = 1 / (1 + (camera.position.distanceTo(st.position) / 250) ** 2);
      const weight = f * (0.25 + 0.75 * near);
      total += weight;
      if (weight > strongest) {
        strongest = weight;
        uniforms.uFlashPos.value.copy(st.position);
      }
      if (t > st.life) {
        scene.remove(st.group);
        for (const line of st.group.children) {
          line.geometry.dispose();
          line.material.dispose();
        }
        strikes.splice(s, 1);
      }
    }
    flashLevel = Math.min(total, 1.5);
    uniforms.uFlash.value = flashLevel;
    sky.copy(fog).lerp(FLASH_SKY, Math.min(total, 1) * 0.25);
  }

  // ---- thunder: brown noise through a low-pass filter, arriving 1 s per 343 m after the flash
  function thunder(distance) {
    if (!thunderOn || !audio) return;
    const metres = distance * METRES_PER_UNIT, delay = metres / SPEED_OF_SOUND;
    if (delay > MAX_THUNDER_DELAY) return;
    const near = 1 / (1 + (metres / 1200) ** 2), rate = audio.sampleRate, length = 2.5 + 2.5 * (1 - near);
    const buffer = audio.createBuffer(1, Math.floor(rate * length), rate), data = buffer.getChannelData(0);
    const rolls = [0, 0.3 + random() * 0.6, 0.9 + random() * 1.2].map(t => [t, 0.5 + random() * 0.5]);
    let brown = 0;
    for (let k = 0; k < data.length; k++) {
      const t = k / rate;
      brown = (brown + 0.02 * (random() * 2 - 1)) / 1.02;
      let envelope = 0;
      for (const [t0, a] of rolls) {
        if (t >= t0) envelope = Math.max(envelope, a * Math.min(1, (t - t0) / 0.02) * Math.exp(-(t - t0) / (0.4 + length * 0.25)));
      }
      const crack = t < 0.12 ? (random() * 2 - 1) * near * near * (1 - t / 0.12) * 0.25 : 0;   // only close strikes crack
      data[k] = brown * 3.5 * envelope + crack;
    }
    const source = audio.createBufferSource(), lowPass = audio.createBiquadFilter(), gain = audio.createGain();
    source.buffer = buffer;
    lowPass.type = 'lowpass';
    lowPass.frequency.value = 140 + 1200 * near;
    gain.gain.value = 0.15 + 0.85 * near;
    source.connect(lowPass).connect(gain).connect(audio.destination);
    source.onended = () => sounding.delete(source);
    sounding.add(source);
    source.start(audio.currentTime + delay);
  }

  return {
    setRain(on) {
      raining = on;
    },
    /** Call from a click or tap: browsers only start audio from one. */
    setThunder(on) {
      thunderOn = on;
      if (on && !audio) audio = new AudioContext();
      if (on) audio.resume();
      else {
        for (const source of sounding) source.stop();
        sounding.clear();
      }
    },
    strike,
    /** People can ask for reduced motion with the page open: flashes stop at once. */
    setReducedMotion(on) {
      reducedMotion = on;
    },
    /** Call every frame. Returns whether anything it draws changed, so the frame needs drawing. */
    step(dt) {
      now += dt;
      if (raining) {
        rain(dt);
        onStats({ ...stats });
      }
      while (pendingStrikes.length && pendingStrikes[0][0] <= now) strike(pendingStrikes.shift()[1]);
      const striking = strikes.length > 0;   // bolts, flashes and the sky change, up to the frame a strike ends
      stepStrikes();

      // Drops go to the GPU only while some are falling or splashing (including the frame the last one ends).
      let falling = false;
      for (let k = 0; k < POOL; k++) {
        if (dropAge[k] >= 0) {
          falling = true;
          dropAge[k] += dt;
          if (dropAge[k] > FALL + SPLASH) dropAge[k] = -1;
        }
      }
      if (falling) for (const name of ['position', 'aAge', 'aTop', 'aHit']) drops.attributes[name].needsUpdate = true;
      dropMaterial.uniforms.uScale.value =
          innerHeight * renderer.getPixelRatio() / (2 * Math.tan(THREE.MathUtils.degToRad(camera.fov / 2)));

      // A hit flares its building warm, then it fades. Nothing to do while no building glows.
      while (pendingHits.length && pendingHits[0][0] <= now) {
        const index = pendingHits.shift()[1];
        buildings.flash[index] = Math.max(buildings.flash[index], 1);   // a strike's blaze outshines its own hit
        glowing = true;
      }
      const glowed = glowing;
      if (glowing) {
        glowing = false;
        const decay = Math.exp(-dt * 2.2);
        for (let i = 0; i < buildings.flash.length; i++) {
          if (buildings.flash[i] === 0) continue;
          buildings.flash[i] = buildings.flash[i] > 0.002 ? buildings.flash[i] * decay : 0;
          if (buildings.flash[i] > 0) glowing = true;
        }
        buildings.flashChanged();   // also on the frame the last glow goes out
      }
      return striking || falling || glowed;
    },
    /** How strongly lightning lights the sky and the city right now: 0 at rest, and always 0 with reduced motion. */
    skyFlash: () => flashLevel,
    /** The weather's clock: seconds of frames stepped so far (a slow frame counts as at most 0.1 s). */
    time: () => now,
    /** How many lightning flashes have been shown: the pulses the flash limiter allowed. */
    flashes: () => flashes,
  };
}
