import http from 'k6/http';
import { check } from 'k6';

export const options = {
  scenarios: {
    pricing_calculations: {
      executor: 'ramping-arrival-rate',
      startRate: 10,
      timeUnit: '1s',
      preAllocatedVUs: 20,
      maxVUs: 80,
      stages: [
        { target: 50, duration: '20s' },
        { target: 100, duration: '40s' },
        { target: 0, duration: '10s' },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<200'],
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TOKEN = __ENV.AUTH_TOKEN;
const ORG_ID = __ENV.ORGANIZATION_ID;
const CUSTOMER_ID = __ENV.CUSTOMER_ID;
const PLAN_VERSION_ID = __ENV.PLAN_VERSION_ID;
const WINDOW_START = __ENV.WINDOW_START || '2026-12-01T00:00:00Z';
const WINDOW_END = __ENV.WINDOW_END || '2027-01-01T00:00:00Z';

export default function () {
  if (!TOKEN || !CUSTOMER_ID || !PLAN_VERSION_ID) {
    throw new Error('AUTH_TOKEN, CUSTOMER_ID, and PLAN_VERSION_ID are required environment variables.');
  }

  const headers = {
    Authorization: `Bearer ${TOKEN}`,
    'Content-Type': 'application/json',
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const calcPayload = JSON.stringify({
    customerId: CUSTOMER_ID,
    pricingPlanVersionId: PLAN_VERSION_ID,
    granularity: 'MONTHLY',
    windowStart: WINDOW_START,
    windowEnd: WINDOW_END,
  });

  const calcRes = http.post(`${BASE_URL}/api/v1/pricing/calculations`, calcPayload, { headers });
  check(calcRes, {
    'calculation created 201': (r) => r.status === 201,
  });

  if (calcRes.status === 201) {
    const body = calcRes.json();
    const traceRes = http.get(`${BASE_URL}/api/v1/pricing/calculations/${body.calculationId}/trace`, { headers });
    check(traceRes, {
      'trace retrieved 200': (r) => r.status === 200,
    });
  }
}
