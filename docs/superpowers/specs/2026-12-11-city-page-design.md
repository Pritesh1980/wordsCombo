# The city: a three.js front page for wordsCombo

Status: draft for approval, 2026-12-11.

## Why

The owner wants three.js in wordsCombo for something that looks cool. A throwaway spike settled what that is. The
dictionary is drawn as a night city:
- every 6-digit number with words is a building;
- every word is a storey, with its letters lit in the windows.

Since the repo exists to try out tools, the page also brings the project's first browser test.

## What it is

The million numbers are laid on a 1,000 × 1,000 grid. The row is the first three digits and the column is the last
three. The 13,947 numbers with words become buildings, one storey per word, so 1 to 9 storeys. The rest is empty
ground. The streets aren't drawn on: 474 of the 1,000 rows and 426 of the columns are empty because no word fits
them, and the busy districts are where the digits hold vowels (1: A, U; 5: E, O, Y; 9: I).

Up close, each storey's six windows spell its word on every face, and common words glow brighter. Each roof shows
the number. So from the side you read words, and from above you read numbers.

Visitors can:
- fly around with the mouse or touch;
- click or tap a building to read its words;
- type a word or number to fly there;
- turn on simulated load-test rain with lightning, and thunder if they want.

## Goals

- `/` serves the city from the app's own jar, on the API port 8080, on a laptop and on a phone.
- Building heights, letters and brightness come from the app's real dictionary and word-frequency ranking.
- It matches the spike's look and behaviour (see "The look" below). The owner tried the spike on a Mac and an
  iPhone and liked it.
- CI proves the page works in a real browser.

## Non-goals

These are later pieces or not planned:
- Real traffic as the rain, with the app streaming its lookups to the page. That's the follow-up ("B" below).
- The other ideas from brainstorming: the six coils, the combination lock and the 100×100×100 cube.
- Better rain. The owner said the current rain "will do"; falling streaks instead of dots is the known next step.
- Load-testing the new endpoint with k6.
- Full accessibility of the 3D scene. The card and controls are ordinary HTML, but the canvas itself is decorative.

## Anti-goals

Any of these would make it a failure even if it renders:
- Node, npm or a JS bundler in the Maven, Docker or CI build.
- Any runtime request to a CDN or third-party host: the page must work with only the app reachable.
- Lightning that breaks the three-flashes-per-second limit (WCAG 2.3.1), or flashes at all for someone who asked
  their device for reduced motion.
- `mvn verify` needing a browser or Docker.
- Changes to how the existing endpoints behave.

## Approaches considered

**What to build** (picked by the owner):
1. Six coils, one per digit, with the alphabet wound ten letters to a turn. Looking down collapses a word into its
   number, and it doubled as a combination lock. Clever, but it explains more than it impresses.
2. A 100×100×100 cube of numbers. English spelling shows as bright sheets (words ending -ER sit on z = 58). It's a
   cloud of points, and harder to read than the city.
3. **The city. Picked.** It came out of asking what would look coolest. The spike confirmed it, including on a phone.

**How the rain gets its data:**
- **A, picked for this piece:** rain and lightning are simulated in the browser (random 6-digit lookups at 400 a
  second, like k6). The page needs one new read-only endpoint.
- **B, a later piece:** the app streams every lookup it serves, and the rain is the real traffic. That needs a
  streaming endpoint that copes with about 400 events a second. It's a bigger change, kept separate so this one
  stays one PR.

**How three.js gets in** (my call):
- **WebJar, picked.** The runtime Maven dependency `org.webjars.npm:three` (0.187.0, the same as npm's latest)
  plus `org.webjars:webjars-locator-lite`. Spring Boot serves it at `/webjars/three/...` without a version in the
  path. Dependabot's existing Maven entry bumps it.
- A copy committed under `static/`: about 1.5 MB of vendored code, with nothing to update it.
- A CDN: breaks offline use and puts a third party in CI (anti-goal).
- An npm build: anti-goal.

## Design

### API: `GET /combo/numbers`

Returns every number that has words, with each word's English Wikipedia count. It uses the same data and order as
`/combo/numbers/{number}`: most common first, then alphabetical. A count of 0 means the word isn't in the frequency
list (4,808 of the 17,462 words).

```json
{ "813358": [ {"word": "HAMMER", "count": 30839}, {"word": "HUMMER", "count": 1094},
              {"word": "RAMMER", "count": 209},   {"word": "RUMMER", "count": 45} ], ... }
```

- It has 13,947 keys and is 651 KB raw. Turn on `server.compression.enabled=true`, which brings it to about 139 KB
  gzipped. Spring's default compression types include JSON, HTML and JavaScript.
- Without a dictionary it returns `{}` with a 200, like `/combo/numbers/{n}` returning `[]`. The page then says the
  dictionary isn't loaded. If the request fails altogether, the page says that instead of showing an empty city.
- `Combo` keeps each word's count when it loads, since today it only uses the counts to sort. It builds the
  all-numbers view once; nothing is recomputed per request beyond serialising it.
- Document it in OpenAPI like the other endpoints.

### The page

The files go in `src/main/resources/static/`: `index.html` plus ES modules (for example `city.js`). Spring Boot
serves `index.html` at `/`. An import map points `three` and `three/addons/` at the WebJar.

**The look** is taken from the spike. Its code is in this session's scratchpad until the work is done; it's
throwaway, so treat it as a reference, not a base:
- **Layout:** `x = last three digits − 500`, `z = first three digits − 500`. Footprint 0.84, storey 0.28, so one
  grid unit is about 10 m and a storey 2.8 m.
- **Buildings:** one `InstancedMesh` with a custom `ShaderMaterial`, so there's one draw call. Each instance carries
  an id, its storey count, its number and a flash level.
- **Letters:** a canvas glyph atlas (A–Z, 0–9) plus a `DataTexture` holding each building's words (9 storeys × 6
  letters, letter code plus brightness), read with `texelFetch` by instance id.
  - Each storey has six windows on every face, one letter each, reading left to right from outside.
  - The roof shows the number as two rows of three digits.
- **Brightness:** a log scale of the word's count, so common words glow and unranked words are barely lit.
- **Distance:** past about 2 px per window (measured with `fwidth`), the letters fade to an average colour so they
  don't shimmer. A roof under about 1.5 px becomes a point of light, brighter the taller the building, so the top
  view looks like a city from a plane.
- **Colour means something:** warm amber for words, cool blue for numbers (roofs, the card's number, rain misses).
  Hits flare amber; lightning is blue-white. The ground is near-black blue.
- **Depth and fog:**
  - Fog density is `1 / (40 + 8 × camera height)`.
  - The near plane is `clamp(0.02 × height, 0.03, 20)`.
  - The ground draws first without writing depth; otherwise it z-fights low roofs when seen from high up.
- **Post-processing:** bloom (UnrealBloomPass, about 0.55 strength) and ACES tone mapping.
- **Opening:** a top view of the whole city, then a flight down to MANNER's tower, 314458.
- **Controls:** MapControls. Pan, turn and zoom on a mouse; one finger, pinch and twist on touch.
- **Card:** on click or tap, the number in large condensed type, with its words listed top storey first and the
  street-level (most common) word labelled. Hovering with a mouse shows a tooltip; there's none on touch.
- **Search:** takes a 6-letter word or a 6-digit number. The page converts words with the same rule as
  `lookupWord`. A number without words lands on "an empty lot".
- **Rain** (a button, off by default, labelled simulated): 400 uniform random lookups a second. A drop falls for
  0.45 s; misses splash blue and hits flare their building. The counter shows lookups, words found and %. Splashes
  fade with the fog.
- **Lightning** (comes with the rain): a simulated lookup that finds 3 or more words strikes its building. 676
  numbers qualify, so about one strike every 4 seconds, in random clumps.
  - The bolt is a `Line2` built by 7 rounds of midpoint displacement, with 2–4 branches.
  - The sky flashes to about 25% of its strength, and walls facing the bolt light up.
  - The stats line names the last building struck.
- **Thunder** (its own button, off by default; audio has to start from a tap or click): brown noise through a
  low-pass filter. It arrives 1 s per 343 m, and strikes more than 12 s away (about 4 km) are silent.
- **Flashing safety:** across all strikes, at most 3 flashes in any second. With `prefers-reduced-motion`:
  - no sky or city flash;
  - bolts fade in and out instead of flickering;
  - the opening flight and searches cut straight to the view instead of flying.
- **Phone layout:** a smaller card, the hint text hidden, and the controls wrapping inside the safe area.

### Tests

- **`Combo` unit tests**, run under PIT as usual:
  - the all-numbers view has 13,947 numbers for the repo's `words`;
  - each number's words equal `lookupNumber` in the same order;
  - counts match `word-frequency.txt`, with 0 for unlisted words;
  - it's empty without a dictionary.
- **MockMvc:**
  - the JSON shape of `GET /combo/numbers`;
  - `GET /` serves the page;
  - `GET /webjars/three/build/three.module.js` is 200 (version-less path).
- **Browser test** `CityPageIT` (failsafe, Playwright for Java, headless Chromium):
  - It runs against the Docker image under the same gate as `DockerImageIT` (`-Dcombo.image`), so `mvn verify`
    needs neither Docker nor a browser.
  - Added while planning: Playwright's driver bundle is 220 MB. So the dependency and the test's source folder
    live in a `browser-tests` Maven profile, and default builds, the other CI jobs and the Dockerfile never
    download it.
  - It checks that:
    - the page loads with no console errors and no failed requests;
    - it reports ready with 13,947 buildings (the page exposes this, e.g. a `data-buildings` attribute set after
      the first frame);
    - a WebGL2 context exists and the canvas isn't blank;
    - searching `HAMMER` shows 813358 with HAMMER, HUMMER, RAMMER, RUMMER, proving the page's rule agrees with the
      API;
    - `000000` shows the empty lot;
    - at a phone-sized touch viewport it loads with no errors.
  - On failure it saves a screenshot under `target/`.
- **CI (`docker` job):** cache Playwright's browser download (`~/.cache/ms-playwright`, keyed by Playwright version),
  run `CityPageIT` in the existing failsafe step, and upload screenshots if it fails. Headless Chromium on a GPU-less
  runner needs software WebGL (SwiftShader, e.g. `--enable-unsafe-swiftshader`).

### Docs

- README: what's at `/`, the new endpoint, compression, and how to run the browser test locally.
- The local CLAUDE.md gets the same.

## Decided

**By the owner:**
- the city, built now;
- simulated rain and lightning first, real traffic later;
- lightning added on request;
- it's fine for the rain to stay as it is.

**My calls**, open to correction:
- the WebJar;
- the endpoint path and shape, with counts included;
- `{}` without a dictionary;
- turning on compression;
- the page at `/`;
- thunder off by default;
- the reduced-motion and flash-limit behaviour;
- the browser test on Playwright for Java, gated by `-Dcombo.image` and run in the `docker` job;
- the readiness signal for tests.

## Left to the builder

- Module layout of the page's JS.
- How `Combo` stores counts.
- Exact shader code and tuning constants, within "matches the spike".
- How the page exposes readiness.
- Chromium flags.

## Risks

- **WebGL in headless CI:** SwiftShader flags change between Chrome versions. If it can't render, the test should
  fail loudly rather than skip.
- **Font differences:** the glyph atlas uses system condensed fonts (`DIN Condensed`, then `Avenir Next Condensed`,
  `Arial Narrow`, then `sans-serif`). Other platforms will look a little different. There's no web font, to keep
  the page self-contained.
- **Phone performance:** the spike was smooth on the owner's iPhone. Bloom at 2× pixel ratio is the first thing to
  turn down if a device struggles.
