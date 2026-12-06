// HTTP load test for the WordsCombo API. CI runs it against the image it builds, before publishing.
// Mostly random number lookups (any 6 digits, so most return few or no words), some word lookups and
// some invalid input. An unexpected status, a failed check, a slow percentile or the server falling
// behind the request rate fails the run: k6 exits with code 99.
//
//   k6 run k6/load-test.js                                     (against http://localhost:8080)
//   k6 run -e BASE_URL=http://localhost:8081 k6/load-test.js
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const LETTERS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ';

export const options = {
  scenarios: {
    // Arrival rate, not a fixed number of users: requests keep coming at this rate however slowly
    // the server answers, so a slowdown shows up as latency and dropped iterations.
    lookups: {
      executor: 'ramping-arrival-rate',
      startRate: 50,
      timeUnit: '1s',
      preAllocatedVUs: 20,
      maxVUs: 100,
      stages: [
        { target: 500, duration: '10s' }, // ramp up while the JIT warms up
        { target: 500, duration: '20s' },
      ],
    },
  },
  thresholds: {
    // Only unexpected statuses count: the invalid requests below declare 400 as expected.
    http_req_failed: ['rate==0'],
    checks: ['rate==1'],
    'http_req_duration{name:numbers}': ['p(95)<50', 'p(99)<200'],
    'http_req_duration{name:words}': ['p(95)<50', 'p(99)<200'],
    // k6 had no free VU to start a request on time: the server fell behind.
    dropped_iterations: ['count==0'],
  },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

const badRequest = { responseCallback: http.expectedStatuses(400) };

function randomNumber() {
  return String(Math.floor(Math.random() * 1_000_000)).padStart(6, '0');
}

function randomWord() {
  let word = '';
  for (let i = 0; i < 6; i++) {
    word += LETTERS[Math.floor(Math.random() * LETTERS.length)];
  }
  return word;
}

// The name tag groups the random URLs into one series each, for the thresholds and the summary.
export default function () {
  const roll = Math.random();
  if (roll < 0.8) {
    const res = http.get(`${BASE_URL}/combo/numbers/${randomNumber()}`, { tags: { name: 'numbers' } });
    check(res, { 'number lookup: 200 and a JSON array': (r) => r.status === 200 && Array.isArray(r.json()) });
  } else if (roll < 0.95) {
    const res = http.get(`${BASE_URL}/combo/words/${randomWord()}`, { tags: { name: 'words' } });
    check(res, { 'word lookup: 200 and 6 digits': (r) => r.status === 200 && r.json().length === 6 });
  } else {
    const res = http.get(`${BASE_URL}/combo/numbers/12345`, { ...badRequest, tags: { name: 'invalid' } });
    check(res, {
      'invalid input: 400 problem detail': (r) =>
        r.status === 400 && r.headers['Content-Type'] === 'application/problem+json',
    });
  }
}
