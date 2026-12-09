import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
const METRIC_CODE = __ENV.METRIC_CODE || 'API_REQUESTS';
const CUSTOMER_ID = __ENV.CUSTOMER_ID || '019446a0-1000-7000-8000-000000000001';

export const options = {
  vus: 2,
  duration: '15s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<200'],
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

  const nowIso = new Date().toISOString();
  const events = [];
  for (let i = 0; i < 10; i++) {
    events.push({
      customerId: CUSTOMER_ID,
      metricCode: METRIC_CODE,
      quantity: 1,
      timestamp: nowIso,
      idempotencyKey: `smoke-${__VU}-${__ITER}-${i}`,
      properties: {
        region: 'asia',
        endpoint: '/v1/chat',
      },
    });
  }

  const res = http.post(
    `${BASE_URL}/api/v1/usage/events/batch`,
    JSON.stringify({ events }),
    { headers }
  );

  check(res, {
    'status is 202': (r) => r.status === 202,
    'accepted equals 10': (r) => r.json('accepted') === 10,
  });
  sleep(0.5);
}

