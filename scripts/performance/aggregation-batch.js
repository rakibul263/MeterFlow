import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';
const ORG_ID = __ENV.ORGANIZATION_ID || '';
const CUSTOMER_ID = __ENV.CUSTOMER_ID || '019446a0-1000-7000-8000-000000000001';
const METRIC_ID = __ENV.METRIC_ID || '';
const WINDOW_START = __ENV.WINDOW_START || '2026-12-08T00:00:00Z';
const WINDOW_END = __ENV.WINDOW_END || '2026-12-09T00:00:00Z';

export const options = {
  vus: 2,
  iterations: 6,
  thresholds: {
    http_req_failed: ['rate<0.01'],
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

  const res = http.post(
    `${BASE_URL}/api/v1/usage/aggregations/recompute`,
    JSON.stringify({
      customerId: CUSTOMER_ID,
      metricId: METRIC_ID,
      granularity: 'DAILY',
      windowStart: WINDOW_START,
      windowEnd: WINDOW_END,
      reconcileOnly: __ITER % 2 === 1,
      applyCorrectionsOnMismatch: false,
    }),
    { headers }
  );

  check(res, {
    'recompute or reconcile completed': (r) => r.status === 200,
  });
}
