import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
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
    Authorization: `Bearer ${AUTH_TOKEN}`,
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const res = http.get(
    `${BASE_URL}/api/v1/usage/aggregations?customerId=${CUSTOMER_ID}&granularity=DAILY&size=20`,
    { headers }
  );

  check(res, {
    'status is 200': (r) => r.status === 200,
    'has content array': (r) => Array.isArray(r.json('content')),
  });
  sleep(0.5);
}
