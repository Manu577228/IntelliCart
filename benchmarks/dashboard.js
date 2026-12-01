import http from 'k6/http';
import { check } from 'k6';

const origin = __ENV.INTELLICART_BENCH_URL || 'http://127.0.0.1:8080';
if (!/^http:\/\/(localhost|127\.0\.0\.1):[0-9]{1,5}$/.test(origin)) {
  throw new Error('The benchmark accepts only an IntelliCart loopback origin.');
}

export const options = {
  noCookiesReset: true,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  scenarios: {
    dashboard: {
      executor: 'constant-arrival-rate',
      rate: 20,
      timeUnit: '1s',
      duration: '15s',
      preAllocatedVUs: 8,
      maxVUs: 16
    }
  },
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
    dropped_iterations: ['count==0']
  }
};

export default function () {
  const response = http.get(origin + '/api/demo/dashboard', { redirects: 0 });
  check(response, {
    'IntelliCart dashboard responds': r => r.status === 200 && typeof r.json('pantryCount') === 'number'
  });
}
