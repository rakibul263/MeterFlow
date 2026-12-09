import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
const METRIC_CODES = (__ENV.METRIC_CODES || 'API_REQUESTS,AI_TOKENS').split(',');
const CUSTOMER_ID = __ENV.CUSTOMER_ID || '019446a0-1000-7000-8000-000000000001';
const BATCH_SIZE = parseInt(__ENV.BATCH_SIZE || '500', 10);

export const options = {
  scenarios: {
    ingest_stream: {
      executor: 'ramping-vus',
      startVUs: 2,
      stages: [
        { duration: '15s', target: 10 },
        { duration: '30s', target: 10 },
        { duration: '10s', target: 0 },
      ],
      exec: 'ingestStream',
    },
    read_aggregations: {
      executor: 'constant-vus',
      vus: 4,
      duration: '55s',
      exec: 'pollAggregations',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
  },
};

export function ingestStream() {
  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${AUTH_TOKEN}`,
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const nowMs = Date.now();
  const events = new Array(BATCH_SIZE);
  for (let i = 0; i < BATCH_SIZE; i++) {
    const isDup = __ITER > 0 && i % 40 === 0;
    const isLate = !isDup && i % 50 === 1;
    const metricCode = METRIC_CODES[i % METRIC_CODES.length];
    const tsMs = isLate ? nowMs - 24 * 3600 * 1000 : nowMs;
    const iterRef = isDup ? __ITER - 1 : __ITER;

    events[i] = {
      customerId: CUSTOMER_ID,
      metricCode,
      quantity: 10.25,
      timestamp: new Date(Math.floor(tsMs / 60000) * 60000).toISOString(),
      idempotencyKey: `aggload-${__VU}-${iterRef}-${i}`,
      properties: {
        region: i % 2 === 0 ? 'asia' : 'eu',
        actor: `user-${i % 100}`,
      },
    };
  }

  const res = http.post(
    `${BASE_URL}/api/v1/usage/events/batch`,
    JSON.stringify({ events }),
    { headers }
  );
  check(res, {
    'ingest batch succeeded': (r) => r.status === 202,
  });
}

export function pollAggregations() {
  const headers = { Authorization: `Bearer ${AUTH_TOKEN}` };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const res = http.get(
    `${BASE_URL}/api/v1/usage/aggregations?customerId=${CUSTOMER_ID}&granularity=DAILY&size=20`,
    { headers }
  );
  check(res, {
    'aggregation read ok': (r) => r.status === 200,
  });
}
