import http from 'k6/http';
import { check, sleep } from 'k6';

const origin = __ENV.INTELLICART_BENCH_URL || 'http://127.0.0.1:5182';
if (!/^http:\/\/(localhost|127\.0\.0\.1):[0-9]{1,5}$/.test(origin)) {
  throw new Error('The benchmark accepts only an IntelliCart loopback origin.');
}

const mailbox = __ENV.INTELLICART_BENCH_MAIL_URL || 'http://127.0.0.1:8025';
if (!/^http:\/\/(localhost|127\.0\.0\.1):[0-9]{1,5}$/.test(mailbox)) {
  throw new Error('The fixture mailbox must be a loopback Mailpit address.');
}

export const options = {
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  scenarios: {
    signed_in_dashboard: {
      executor: 'constant-arrival-rate',
      rate: 20,
      timeUnit: '1s',
      duration: '15s',
      preAllocatedVUs: 8,
      maxVUs: 16
    }
  },
  thresholds: {
    'checks{endpoint:private-dashboard}': ['rate==1'],
    'http_req_failed{endpoint:private-dashboard}': ['rate==0'],
    'http_reqs{endpoint:private-dashboard}': ['count>0'],
    'http_req_duration{endpoint:private-dashboard}': ['p(95)>=0'],
    dropped_iterations: ['count==0']
  }
};

export function setup() {
  const jar = http.cookieJar();
  const status = http.get(origin + '/api/account/session', { redirects: 0 });
  if (status.status !== 200 || !status.json('enabled')) throw new Error('Start a disposable PostgreSQL verification stack.');
  const fixtureEmail = 'benchmark-' + Date.now() + '-' + Math.floor(Math.random() * 1e6) + '@example.test';
  const post = (path, data, household) => {
    const csrf = jar.cookiesForURL(origin)['XSRF-TOKEN']?.[0];
    const headers = { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrf };
    if (household) headers['X-IntelliCart-Household'] = household;
    const response = http.post(origin + path, JSON.stringify(data), { headers, redirects: 0 });
    if (response.status !== 200) throw new Error('Synthetic setup returned ' + response.status + ' for ' + path);
    return response.json();
  };
  const account = post('/api/account/register', {
    displayName: 'Benchmark cook', email: fixtureEmail, password: 'fixture-password-only-2026'
  });
  if (account.emailVerificationRequired) {
    post('/api/account/email-verification/complete', { token: verificationToken(fixtureEmail) });
  }
  const household = post('/api/households', { name: 'Synthetic benchmark household' }).activeHouseholdId;
  post('/api/household/pantry', { name: 'Rice', quantity: 900, unit: 'G', lowStockThreshold: 100 }, household);
  post('/api/household/plan', { days: 3, servings: 2, vegetarian: true, excludedAllergens: [],
    maxPrepMinutes: 35, budgetPaise: 200000 }, household);
  return { household, session: jar.cookiesForURL(origin).INTELLICART_SESSION[0] };
}

function verificationToken(email) {
  const search = mailbox + '/api/v1/search?query=' + encodeURIComponent('to:' + email);
  for (let poll = 0; poll < 20; poll++) {
    const found = http.get(search, { redirects: 0 });
    if (found.status === 200) {
      for (const entry of found.json('messages') || []) {
        const message = http.get(mailbox + '/api/v1/message/' + encodeURIComponent(entry.ID), { redirects: 0 });
        if (message.status !== 200) continue;
        const match = /verify-email#token=([A-Za-z0-9_-]{43})/.exec(message.json('Text') || '');
        if (match) return match[1];
      }
    }
    sleep(0.25);
  }
  throw new Error('The synthetic verification email did not arrive in Mailpit.');
}

export default function (context) {
  const tags = { endpoint: 'private-dashboard' };
  const response = http.get(origin + '/api/household/dashboard', {
    headers: { 'X-IntelliCart-Household': context.household },
    cookies: { INTELLICART_SESSION: context.session },
    redirects: 0,
    tags
  });
  check(response, {
    'Private dashboard reads the seeded pantry': result => result.status === 200 && result.json('pantryCount') === 1
  }, tags);
}
