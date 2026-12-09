import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
const METRIC_CODE = __ENV.METRIC_CODE || 'API_REQUESTS';
const CUSTOMER_ID = __ENV.CUSTOMER_ID || '019446a0-1000-7000-8000-000000000001';
const BATCH_SIZE = parseInt(__ENV.BATCH_SIZE || '100', 10);

export const options = {
  scenarios: {
    batch_100: {
      executor: 'per-vu-iterations',
      vus: 5,
      iterations: 20,
      exec: 'runBatch',
      env: { BATCH_SIZE: '100' },
    },
    batch_500: {
      executor: 'per-vu-iterations',
      vus: 5,
      iterations: 10,
      startTime: '10s',
      exec: 'runBatch',
      env: { BATCH_SIZE: '500' },
    },
    batch_1000: {
      executor: 'per-vu-iterations',
      vus: 5,
      iterations: 5,
      startTime: '25s',
      exec: 'runBatch',
      env: { BATCH_SIZE: '1000' },
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<250'],
  },
};

export function runBatch() {
  const size = parseInt(__ENV.BATCH_SIZE || BATCH_SIZE, 10);
  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${AUTH_TOKEN}`,
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const nowIso = new Date().toISOString();
  const events = new Array(size);
  for (let i = 0; i < size; i++) {
    events[i] = {
      customerId: CUSTOMER_ID,
      metricCode: METRIC_CODE,
      quantity: 5,
      timestamp: nowIso,
      idempotencyKey: `batch-${size}-${__VU}-${__ITER}-${i}`,
      properties: {
        region: i % 2 === 0 ? 'asia' : 'eu',
        environment: 'production',
      },
    };
  }

  const res = http.post(
    `${BASE_URL}/api/v1/usage/events/batch`,
    JSON.stringify({ events }),
    { headers }
  );

  check(res, {
    'batch accepted': (r) => r.status === 202,
    'all events accepted': (r) => r.json('accepted') === size,
  });
}

