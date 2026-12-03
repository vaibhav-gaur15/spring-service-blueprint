// k6 load test: a read-heavy mix (80% reads / 20% writes) against a single app container.
// Run:  docker run --rm -i --network host -e BASE_URL=http://localhost:8080 grafana/k6 run - < loadtest/items.js
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET_RPS = Number(__ENV.TARGET_RPS || 300);
const errors = new Counter('unexpected_status');

export const options = {
  scenarios: {
    // Arrival-rate (open model): requests keep coming at the target rate even if the server slows down,
    // which is how real traffic behaves. A closed model (fixed VUs) would hide latency by sending less.
    steady: {
      executor: 'ramping-arrival-rate',
      startRate: 20,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: 400,
      stages: [
        { target: TARGET_RPS, duration: '30s' }, // ramp up
        { target: TARGET_RPS, duration: '1m' },  // hold
        { target: 0, duration: '10s' },          // ramp down
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{kind:read}': ['p(95)<100'],
    'http_req_duration{kind:write}': ['p(95)<200'],
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

const JSON_HEADERS = { headers: { 'Content-Type': 'application/json' } };

export function setup() {
  const ids = [];
  for (let i = 0; i < 200; i++) {
    const res = http.post(`${BASE}/api/v1/items`,
      JSON.stringify({ name: `seed-${i}`, description: 'seeded by k6', priceCents: 100 + i }), JSON_HEADERS);
    if (res.status === 201) ids.push(res.json('id'));
  }
  if (ids.length === 0) throw new Error(`Seeding failed; is the app up at ${BASE}?`);
  return { ids };
}

export default function ({ ids }) {
  const roll = Math.random();
  if (roll < 0.7) {
    const id = ids[Math.floor(Math.random() * ids.length)];
    const res = http.get(`${BASE}/api/v1/items/${id}`, { tags: { kind: 'read', name: 'GET /items/{id}' } });
    if (!check(res, { 'get 200': (r) => r.status === 200 })) errors.add(1);
  } else if (roll < 0.8) {
    const res = http.get(`${BASE}/api/v1/items?size=20`, { tags: { kind: 'read', name: 'GET /items' } });
    if (!check(res, { 'list 200': (r) => r.status === 200 })) errors.add(1);
  } else {
    const res = http.post(`${BASE}/api/v1/items`,
      JSON.stringify({ name: `k6-${__VU}-${__ITER}`, priceCents: 999 }),
      { ...JSON_HEADERS, tags: { kind: 'write', name: 'POST /items' } });
    if (!check(res, { 'create 201': (r) => r.status === 201 })) errors.add(1);
  }
}
