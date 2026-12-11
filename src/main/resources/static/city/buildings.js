// The buildings: one per number that has words, one storey per word, its letters lit in the windows.
// All 13,947 are one InstancedMesh with one shader, so the whole city is a single draw call.
import * as THREE from 'three';
import { positionOf } from './rules.js';

/** A grid unit is about 10 m, so a storey is about 2.8 m. */
export const STOREY = 0.28;
export const FOOTPRINT = 0.84;

/** Letters in a word: one window each. */
const LETTERS = 6;
/** Texels in a row of the words texture. WebGL 2 guarantees textures at least 2048 wide. */
const WORDS_WIDTH = 2048;
const GLYPHS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';

/**
 * @typedef {object} Buildings
 * @property {THREE.InstancedMesh} mesh Its instance ids are building indexes.
 * @property {Float32Array} flash Per building: how strongly it's lit by a hit (0 at rest). Call flashChanged after changing it.
 * @property {() => void} flashChanged
 * @property {(index: number) => number} heightOf
 * @property {(index: number) => void} select Highlights a building; -1 for none.
 */

/**
 * @param {import('./data.js').City} city
 * @param {object} uniforms The scene's shared uniforms (fog and lightning).
 * @param {THREE.WebGLRenderer} renderer
 * @returns {Buildings}
 */
export function createBuildings(city, uniforms, renderer) {
  const count = city.numbers.length;
  const layout = wordsLayout(city);
  const box = new THREE.BoxGeometry(1, 1, 1).translate(0, 0.5, 0);
  const material = new THREE.ShaderMaterial({
    uniforms: {
      ...uniforms,
      uAtlas: { value: glyphAtlas(renderer) },
      uWords: { value: wordsTexture(layout) },
      uSelected: { value: -1 },
    },
    vertexShader: VERTEX,
    fragmentShader: FRAGMENT,
  });
  const mesh = new THREE.InstancedMesh(box, material, count);

  const id = new Float32Array(count), storeys = new Float32Array(count), number = new Float32Array(count);
  const flash = new Float32Array(count);
  const matrix = new THREE.Matrix4();
  city.numbers.forEach((digits, i) => {
    const { x, z } = positionOf(digits);
    matrix.makeScale(FOOTPRINT, city.words[i].length * STOREY, FOOTPRINT).setPosition(x, 0, z);
    mesh.setMatrixAt(i, matrix);
    id[i] = i;
    storeys[i] = city.words[i].length;
    // For the roof: a float holds every 6-digit value exactly, and the shader takes its digits apart, zeros included.
    number[i] = (z + 500) * 1000 + (x + 500);
  });
  box.setAttribute('aId', new THREE.InstancedBufferAttribute(id, 1));
  box.setAttribute('aCount', new THREE.InstancedBufferAttribute(storeys, 1));
  box.setAttribute('aNum', new THREE.InstancedBufferAttribute(number, 1));
  box.setAttribute('aOffset', new THREE.InstancedBufferAttribute(layout.offsets, 1));
  const flashAttribute = new THREE.InstancedBufferAttribute(flash, 1).setUsage(THREE.DynamicDrawUsage);
  box.setAttribute('aFlash', flashAttribute);
  mesh.computeBoundingSphere();

  return {
    mesh,
    flash,
    flashChanged: () => { flashAttribute.needsUpdate = true; },
    heightOf: index => city.words[index].length * STOREY,
    select: index => { material.uniforms.uSelected.value = index; },
  };
}

/** A-Z then 0-9, white on transparent, in the condensed type the card uses. */
function glyphAtlas(renderer) {
  const width = 64, height = 96;
  const canvas = Object.assign(document.createElement('canvas'), { width: width * GLYPHS.length, height });
  const g = canvas.getContext('2d');
  g.fillStyle = '#fff';
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  g.font = 'bold 88px "DIN Condensed", "Avenir Next Condensed", "Arial Narrow", sans-serif';
  [...GLYPHS].forEach((glyph, i) => g.fillText(glyph, i * width + width / 2, height / 2 + 6));
  const atlas = new THREE.CanvasTexture(canvas);
  atlas.anisotropy = renderer.capabilities.getMaxAnisotropy();
  return atlas;
}

/**
 * Every storey's letters, one texel each, building after building, so a building can have any number of storeys:
 * storey s's letter l of building i is texel offsets[i] + s * 6 + l, counting along the rows.
 * R is the letter (1 = A ... 26 = Z) and G the storey's brightness.
 * @param {{words: string[][], brightness: number[][]}} city
 * @returns {{texels: Uint8Array, width: number, height: number, offsets: Float32Array}} Offsets are whole numbers,
 *          which a float holds exactly up to 16,777,216 texels.
 */
export function wordsLayout(city) {
  const offsets = new Float32Array(city.words.length);
  let total = 0;
  city.words.forEach((words, i) => {
    offsets[i] = total;
    total += words.length * LETTERS;
  });
  const width = WORDS_WIDTH, height = Math.max(1, Math.ceil(total / width));
  const texels = new Uint8Array(width * height * 4);
  city.words.forEach((words, i) => words.forEach((word, storey) => [...word].forEach((letter, l) => {
    const at = (offsets[i] + storey * LETTERS + l) * 4;
    texels[at] = letter.charCodeAt(0) - 64;
    texels[at + 1] = city.brightness[i][storey];
  })));
  return { texels, width, height, offsets };
}

function wordsTexture({ texels, width, height }) {
  const texture = new THREE.DataTexture(texels, width, height, THREE.RGBAFormat, THREE.UnsignedByteType);
  texture.needsUpdate = true;
  return texture;
}

const VERTEX = /* glsl */`
  attribute float aId;
  attribute float aCount;
  attribute float aNum;
  attribute float aFlash;
  attribute float aOffset;
  flat varying float vId;
  flat varying float vOffset;
  flat varying float vCount;
  flat varying float vNum;
  varying float vFlash;
  varying vec3 vLocal;
  varying vec3 vNormal;
  varying float vDist;
  varying vec3 vWorld;
  void main() {
    vId = aId;
    vCount = aCount;
    vNum = aNum;
    vOffset = aOffset;
    vFlash = aFlash;
    vLocal = position;
    vNormal = normal;
    vWorld = (modelMatrix * instanceMatrix * vec4(position, 1.0)).xyz;
    vec4 mv = modelViewMatrix * instanceMatrix * vec4(position, 1.0);
    vDist = length(mv.xyz);
    gl_Position = projectionMatrix * mv;
  }`;

const FRAGMENT = /* glsl */`
  uniform sampler2D uAtlas;
  uniform sampler2D uWords;
  uniform float uSelected;
  uniform vec3 uFogColor;
  uniform float uFogDensity;
  uniform float uFlash;
  uniform vec3 uFlashPos;
  flat varying float vId;
  flat varying float vCount;
  flat varying float vNum;
  flat varying float vOffset;
  varying float vFlash;
  varying vec3 vLocal;
  varying vec3 vNormal;
  varying float vDist;
  varying vec3 vWorld;

  // code 1..36 (A..Z, 0..9); p is 0..1 across the window.
  float glyph(float code, vec2 p) {
    p = clamp(p, 0.02, 0.98);
    return texture2D(uAtlas, vec2((code - 1.0 + p.x) / ${GLYPHS.length}.0, p.y)).a;
  }

  vec4 cell(float storey, float letter) {
    int at = int(vOffset + 0.5) + int(storey) * ${LETTERS} + int(letter);
    return texelFetch(uWords, ivec2(at % ${WORDS_WIDTH}, at / ${WORDS_WIDTH}), 0);
  }

  void main() {
    vec3 n = normalize(vNormal);
    vec3 base = vec3(0.010, 0.012, 0.018);
    vec3 warm = vec3(1.0, 0.42, 0.10);   // words
    vec3 cool = vec3(0.45, 0.62, 1.0);   // numbers

    // Walls: six windows per storey, one letter each, reading left to right from outside on every face.
    float u = n.z > 0.5 ? vLocal.x + 0.5 : n.z < -0.5 ? 0.5 - vLocal.x : n.x > 0.5 ? 0.5 - vLocal.z : vLocal.z + 0.5;
    float y = vLocal.y * vCount;
    float lu = u * 6.0;
    // Past about 2 px a window, fade the letters to their average so they don't shimmer.
    float wallBlur = clamp(max(fwidth(lu), fwidth(y)) * 1.6 - 0.25, 0.0, 1.0);
    float storey = min(floor(y), vCount - 1.0);
    vec4 d = cell(storey, min(floor(lu), 5.0));
    float bright = d.g;
    vec2 f = vec2(fract(lu), fract(y));
    float win = step(0.1, f.x) * step(f.x, 0.9) * step(0.16, f.y) * step(f.y, 0.88);
    float letter = win * glyph(floor(d.r * 255.0 + 0.5), vec2((f.x - 0.1) / 0.8, (f.y - 0.16) / 0.72));
    vec3 pane = warm * (0.025 + 0.09 * bright);
    vec3 lit = warm * (0.12 + 2.4 * bright * bright);
    vec3 wall = mix(mix(base, pane, win), lit, letter);
    vec3 wallFar = mix(mix(base, pane, 0.58), lit, 0.22);
    wall = mix(wall, wallFar, wallBlur);

    // Roof: the number, first three digits over the last three.
    vec2 r = vec2(vLocal.x + 0.5, 0.5 - vLocal.z);
    vec2 rc = vec2(r.x * 3.0, r.y * 2.0);
    float roofPx = max(fwidth(rc.x), fwidth(rc.y));   // about 3 / the roof's width in pixels
    float roofBlur = clamp(roofPx * 1.6 - 0.25, 0.0, 1.0);
    float roofPoint = smoothstep(1.5, 4.0, roofPx);   // the roof is about a pixel or less
    int k = int(min(floor(rc.x), 2.0)) + (r.y >= 0.5 ? 0 : 3);
    int num = int(vNum + 0.5);
    int p10 = k == 0 ? 100000 : k == 1 ? 10000 : k == 2 ? 1000 : k == 3 ? 100 : k == 4 ? 10 : 1;
    float digit = float((num / p10) % 10);
    vec2 rf = fract(rc);
    float rwin = step(0.14, rf.x) * step(rf.x, 0.86) * step(0.1, rf.y) * step(rf.y, 0.9);
    float rglyph = rwin * glyph(27.0 + digit, vec2((rf.x - 0.14) / 0.72, (rf.y - 0.1) / 0.8));
    vec3 roof = mix(base * 2.0 + cool * 0.03, cool * 0.9, rglyph);
    // From far off a roof is a point of light, brighter the more words the building holds.
    roof = mix(roof, base * 2.0 + cool * 0.1, roofBlur);
    roof = mix(roof, cool * (0.8 + 0.25 * vCount), roofPoint);

    vec3 col = n.y > 0.5 ? roof : n.y < -0.5 ? base : wall;
    // A hit from the rain flares the building warm.
    col += vec3(1.0, 0.55, 0.2) * vFlash * (n.y > 0.5 ? 1.2 : 0.4 + 2.5 * win);
    // Lightning: cold light, strongest on roofs and on walls facing the bolt, plus a faint wash over everything.
    vec3 toBolt = uFlashPos - vWorld;
    float boltDist = max(length(toBolt), 1e-3);
    float facing = n.y > 0.5 ? 0.9 : max(dot(n, toBolt / boltDist), 0.0);
    col += vec3(0.7, 0.78, 1.0) * uFlash * (0.03 + 1.4 * facing / (1.0 + boltDist * boltDist / 900.0));
    if (abs(vId - uSelected) < 0.5) col = col * 1.4 + cool * 0.012;
    float fog = exp(-pow(uFogDensity * vDist, 2.0));
    gl_FragColor = vec4(mix(uFogColor, col, fog), 1.0);
  }`;
