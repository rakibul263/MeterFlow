import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
const METRIC_CODE = __ENV.METRIC_CODE || 'API_REQUESTS';
const CUSTOMER_ID = __ENV.CUSTOMER_ID || '019446a0-1000-7000-8000-000000000001';
const BATCH_SIZE = parseInt(__ENV.BATCH_SIZE || '100', 10);

const eventsIngested = new Counter('meterflow_events_submitted');

export const options = {
  stages: [
    { duration: '15s', target: 5 },
    { duration: '30s', target: 20 },
    { duration: '15s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<=100'],
  },
};

export default function () {
  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${AUTH_TOKEN}`,
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const nowMs = Date.now();
  const events = new Array(BATCH_SIZE);
  const previousIter = Math.max(0, __ITER - 1);

  for (let i = 0; i < BATCH_SIZE; i++) {
    // ~3% duplicate workload using exact key/payload deterministic formula from prior iteration
    const isDuplicate = __ITER > 0 && i % 33 === 0;
    // ~2% late-arrival workload (36h back, strictly inside 72h grace)
    const isLate = !isDuplicate && i % 50 === 1;

    const iterRef = isDuplicate ? previousIter : __ITER;
    const tsMs = isLate ? nowMs - 36 * 3600 * 1000 : nowMs;
    const stableTs = new Date(Math.floor(tsMs / 60000) * 60000).toISOString();

    events[i] = {
      customerId: CUSTOMER_ID,
      metricCode: METRIC_CODE,
      quantity: 1,
      timestamp: stableTs,
      idempotencyKey: `load-${BATCH_SIZE}-${__VU}-${iterRef}-${i}`,
      properties: {
        region: i % 2 === 0 ? 'asia' : 'us',
        endpoint: '/v1/chat',
      },
    };
  }

  const res = http.post(
    `${BASE_URL}/api/v1/usage/events/batch`,
    JSON.stringify({ events }),
    { headers }
  );

  eventsIngested.add(BATCH_SIZE);

  check(res, {
    'status is 202': (r) => r.status === 202,
    'zero rejected': (r) => r.json('rejected') === 0,
  });
}

