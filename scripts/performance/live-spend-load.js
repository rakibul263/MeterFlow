import http from 'k6/http';
import { check } from 'k6';

export const options = {
  scenarios: {
    spend_current_reads: {
      executor: 'ramping-arrival-rate',
      startRate: 20,
      timeUnit: '1s',
      preAllocatedVUs: 20,
      maxVUs: 100,
      stages: [
        { target: 80, duration: '20s' },
        { target: 150, duration: '40s' },
        { target: 0, duration: '10s' },
      ],
    },
    spend_breakdown_and_budgets: {
      executor: 'constant-arrival-rate',
      rate: 40,
      timeUnit: '1s',
      duration: '1m',
      preAllocatedVUs: 15,
      maxVUs: 50,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{endpoint:current}': ['p(95)<50', 'p(99)<120'],
    'http_req_duration{endpoint:breakdown}': ['p(95)<100'],
    'http_req_duration{endpoint:budgets}': ['p(95)<100'],
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TOKEN = __ENV.AUTH_TOKEN;
const ORG_ID = __ENV.ORGANIZATION_ID;
const CUSTOMER_ID = __ENV.CUSTOMER_ID;
const SUBSCRIPTION_ID = __ENV.SUBSCRIPTION_ID;

export default function () {
  if (!TOKEN) {
    throw new Error('AUTH_TOKEN environment variable is required.');
  }

  const headers = {
    Authorization: `Bearer ${TOKEN}`,
    'Content-Type': 'application/json',
  };
  if (ORG_ID) {
    headers['X-Organization-Id'] = ORG_ID;
  }

  const qsParts = [];
  if (CUSTOMER_ID) qsParts.push(`customerId=${CUSTOMER_ID}`);
  if (SUBSCRIPTION_ID) qsParts.push(`subscriptionId=${SUBSCRIPTION_ID}`);
  const qs = qsParts.length > 0 ? `?${qsParts.join('&')}` : '';

  const currentRes = http.get(`${BASE_URL}/api/v1/customer/spend/current${qs}`, {
    headers,
    tags: { endpoint: 'current' },
  });
  check(currentRes, {
    'current spend 200': (r) => r.status === 200,
    'marked estimate': (r) => r.json('estimate') === true,
  });

  const breakdownRes = http.get(`${BASE_URL}/api/v1/customer/spend/breakdown${qs}`, {
    headers,
    tags: { endpoint: 'breakdown' },
  });
  check(breakdownRes, {
    'breakdown 200': (r) => r.status === 200,
  });

  const budgetsRes = http.get(`${BASE_URL}/api/v1/customer/budgets?page=0&size=20`, {
    headers,
    tags: { endpoint: 'budgets' },
  });
  check(budgetsRes, {
    'budgets 200': (r) => r.status === 200,
  });
}
