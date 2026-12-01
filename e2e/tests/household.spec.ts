import { randomUUID } from 'node:crypto';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

import { accountMail } from './mailbox';

const password = 'fixture-passphrase-2026';
const home = '/api/household';

test.skip(process.env.INTELLICART_E2E_PERSISTENT !== '1', 'Requires the PostgreSQL profile.');

async function post(context: APIRequestContext, path: string, data: object, household?: string) {
  const csrf = (await context.storageState()).cookies.find(cookie => cookie.name === 'XSRF-TOKEN');
  expect(csrf).toBeDefined();
  const headers = { 'X-XSRF-TOKEN': decodeURIComponent(csrf!.value), ...(household && { 'X-IntelliCart-Household': household }) };
  return context.post(path, { data, headers });
}

function householdHeader(household: string) {
  return { 'X-IntelliCart-Household': household };
}

async function register(context: APIRequestContext, first: string) {
  const status = await context.get('/api/account/session');
  expect(await status.json()).toMatchObject({ enabled: true });
  const email = `${first}-${randomUUID()}@example.test`;
  const result = await post(context, '/api/account/register', { email, password, displayName: first });
  expect(result.ok(), await result.text()).toBeTruthy();
  const account = await result.json();
  if (account.emailVerificationRequired && !account.user.emailVerified) {
    const verification = await accountMail(context, email, 'verify-email');
    const verified = await post(context, '/api/account/email-verification/complete', { token: verification.token });
    expect(await verified.json()).toMatchObject({ user: { emailVerified: true } });
  }
  return email;
}

async function login(page: Page, email: string) {
  await page.goto('/start');
  await page.getByRole('textbox', { name: 'Email' }).fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Your household at a glance' })).toBeVisible();
}

test('registered household retains its pantry and plan across browser sessions', async ({ page, browser, baseURL }) => {
  const email = `test-cook-${randomUUID()}@example.test`;
  await page.setViewportSize({ width: 1440, height: 980 });
  await page.goto('/start');
  await page.getByRole('button', { name: 'Create an account' }).click();
  await page.getByRole('textbox', { name: 'Display name' }).fill('Avery');
  await page.getByRole('textbox', { name: 'Email' }).fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('heading', { name: /verify your email/i })).toBeVisible();
  const anonymousAccess = await post(page.request, '/api/households', { name: 'Before verification' });
  expect(anonymousAccess.status()).toBe(403);
  const verification = await accountMail(page.request, email, 'verify-email');
  expect(new URL(verification.url).origin).toBe(new URL(baseURL!).origin);
  await page.goto(verification.url);
  await page.getByRole('button', { name: 'Confirm email address' }).click();
  await page.getByRole('link', { name: 'Continue to household' }).click();
  await page.getByRole('textbox', { name: 'Household name' }).fill('Avery’s shared pantry');
  await page.getByRole('button', { name: 'Create household' }).click();
  await expect(page.getByRole('heading', { name: 'Your household at a glance' })).toBeVisible();

  const nav = page.getByRole('navigation', { name: 'Main navigation' });
  await nav.getByRole('link', { name: 'Pantry', exact: true }).click();
  await page.getByRole('button', { name: 'Add pantry item' }).click();
  await page.getByRole('textbox', { name: /ingredient/i }).fill('Rice');
  await page.getByRole('spinbutton', { name: 'Quantity', exact: true }).fill('900');
  await page.getByRole('button', { name: 'Save ingredient' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Rice' })).toContainText('900');

  await nav.getByRole('link', { name: 'Meal Planner' }).click();
  await page.getByRole('spinbutton', { name: 'Days' }).fill('3');
  await page.getByRole('button', { name: 'Generate meal plan' }).click();
  await expect(page.getByRole('heading', { name: 'Shopping list' })).toBeVisible();
  if (process.env.INTELLICART_CAPTURE === '1') {
    await nav.getByRole('link', { name: 'Dashboard' }).click();
    await expect(page.getByRole('heading', { name: 'Your household at a glance' })).toBeVisible();
    await page.screenshot({ path: '../docs/screenshots/private-household.png', fullPage: true, animations: 'disabled' });
  }

  const fresh = await browser.newContext({ baseURL });
  try {
    const returned = await fresh.newPage();
    await login(returned, email);
    const returnedNav = returned.getByRole('navigation', { name: 'Main navigation' });
    await returnedNav.getByRole('link', { name: 'Pantry', exact: true }).click();
    await expect(returned.getByRole('row').filter({ hasText: 'Rice' })).toContainText('900');
    await returnedNav.getByRole('link', { name: 'Meal Planner' }).click();
    await expect(returned.getByRole('heading', { name: 'Shopping list' })).toBeVisible();
  } finally {
    await fresh.close();
  }
});

test('private data respects household context, recorded spending and quote approver', async ({ playwright, baseURL }) => {
  const owner = await playwright.request.newContext({ baseURL });
  const guest = await playwright.request.newContext({ baseURL });
  try {
    await register(owner, 'owner');
    const guestEmail = await register(guest, 'invitee');
    const created = await post(owner, '/api/households', { name: 'Market household' });
    expect(created.ok(), await created.text()).toBeTruthy();
    const { activeHouseholdId: house } = await created.json();

    const added = await post(owner, home + '/pantry', { name: 'Rice', quantity: 900, unit: 'G', lowStockThreshold: 50 }, house);
    expect(added.ok(), await added.text()).toBeTruthy();
    const [rice] = await added.json();
    const changed = await post(owner, home + '/pantry/' + rice.id + '/adjust', { delta: -300 }, house);
    expect(changed.ok(), await changed.text()).toBeTruthy();
    const forecast = await owner.get(home + '/forecast', { headers: householdHeader(house) });
    const estimates = await forecast.json();
    expect(estimates).toMatchObject([{ ingredient: 'rice', samples: 1 }]);
    expect(estimates[0].daysRemaining).toBeCloseTo(14);
    expect((await guest.get(home + '/pantry', { headers: householdHeader(house) })).status()).toBe(409);

    const invitation = await post(owner, `/api/households/${house}/invitations`, { email: guestEmail });
    expect(invitation.ok(), await invitation.text()).toBeTruthy();
    const accept = await post(guest, '/api/households/invitations/accept', { token: (await invitation.json()).token });
    expect(accept.ok(), await accept.text()).toBeTruthy();
    const shared = await guest.get(home + '/pantry', { headers: householdHeader(house) });
    expect(await shared.json()).toMatchObject([{ name: 'Rice', quantity: 600 }]);

    const reviewed = await post(owner, home + '/cart/review',
      { budgetPaise: 100000, selections: [{ productId: 'rice-500', quantity: 1 }] }, house);
    expect(reviewed.ok(), await reviewed.text()).toBeTruthy();
    const { version } = await reviewed.json();
    const forbidden = await post(guest, home + '/cart/approve', { version, accepted: true }, house);
    expect(forbidden.status()).toBe(403);
    const approved = await post(owner, home + '/cart/approve', { version, accepted: true }, house);
    expect(approved.ok(), await approved.text()).toBeTruthy();
    const key = randomUUID();
    const [one, two] = await Promise.all([
      post(owner, home + '/cart/simulate', { version, idempotencyKey: key }, house),
      post(owner, home + '/cart/simulate', { version, idempotencyKey: key }, house)
    ]);
    expect(one.ok(), await one.text()).toBeTruthy();
    expect(two.ok(), await two.text()).toBeTruthy();
    expect(await one.json()).toEqual(await two.json());

    const spentOn = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Kolkata', dateStyle: 'short' }).format(new Date());
    const spending = await post(owner, home + '/spending', { label: 'Recorded grocery bill', amountPaise: 4550, spentOn }, house);
    expect(spending.ok(), await spending.text()).toBeTruthy();
    const analytics = await owner.get(home + '/analytics', { headers: householdHeader(house) });
    expect(await analytics.json()).toMatchObject({ confirmedCarts: 1, spentPaise: 4550 });

    const assistant = await post(owner, home + '/assistant', { message: 'Show spending', saveHistory: true }, house);
    expect(await assistant.json()).toMatchObject({ intent: 'BUDGET_STATUS', mode: 'rules' });
    const stream = await post(owner, home + '/assistant/stream', { message: 'What expires soon?' }, house);
    expect(stream.ok(), await stream.text()).toBeTruthy();
    expect(stream.headers()['content-type']).toContain('text/event-stream');
    expect(await stream.text()).toContain('"intent":"PANTRY_STATUS"');
    const history = home + '/assistant/history';
    expect(await (await owner.get(history, { headers: householdHeader(house) })).json()).toHaveLength(1);
    expect(await (await guest.get(history, { headers: householdHeader(house) })).json()).toHaveLength(0);
    const cleared = await post(owner, history + '/clear', {}, house);
    expect(cleared.status()).toBe(204);

    const other = await post(guest, '/api/households', { name: 'Second household' });
    expect(other.ok()).toBeTruthy();
    expect((await guest.get(home + '/pantry', { headers: householdHeader(house) })).status()).toBe(409);
    const freshHouse = (await other.json()).activeHouseholdId;
    expect(await (await guest.get(home + '/pantry', { headers: householdHeader(freshHouse) })).json()).toHaveLength(0);
  } finally {
    await Promise.all([owner.dispose(), guest.dispose()]);
  }
});

test('an invited account sees saved group meal preferences', async ({ page, browser, baseURL }) => {
  await register(page.request, 'host');
  const householdCreated = await post(page.request, '/api/households', { name: 'Weekend household' });
  expect(householdCreated.ok(), await householdCreated.text()).toBeTruthy();
  const house = (await householdCreated.json()).activeHouseholdId;
  const guest = await browser.newContext({ baseURL });
  try {
    const email = await register(guest.request, 'dinner-guest');
    await page.goto('/home/groups');
    await page.getByRole('textbox', { name: 'New group name' }).fill('Weekend table');
    await page.getByRole('button', { name: 'Create group' }).click();
    await expect(page.getByRole('heading', { name: 'Weekend table' })).toBeVisible();
    await page.getByRole('textbox', { name: 'Group allergens to exclude' }).fill('dairy');
    await page.getByRole('button', { name: 'Share my preferences' }).click();
    await expect(page.getByText(/exclude dairy/i)).toBeVisible();

    const invited = await post(page.request, `/api/households/${house}/invitations`, { email });
    expect(invited.ok(), await invited.text()).toBeTruthy();
    const invite = (await invited.json()).token;
    const guestPage = await guest.newPage();
    await guestPage.goto(`/join#token=${invite}`);
    await guestPage.getByRole('button', { name: 'Accept invitation' }).click();
    await expect(guestPage.getByRole('heading', { name: 'Your household at a glance' })).toBeVisible();
    await guestPage.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Group Orders' }).click();
    await guestPage.getByRole('button', { name: /Weekend table/ }).click();
    await expect(guestPage.getByRole('heading', { name: 'Shared meal preferences' })).toBeVisible();
    await expect(guestPage.getByText(/exclude dairy/i)).toBeVisible();
  } finally {
    await guest.close();
  }
});


test('password recovery mails a one-time link and logs out older sessions', async ({ page, playwright, baseURL }) => {
  const oldSession = await playwright.request.newContext({ baseURL });
  try {
    const email = await register(oldSession, 'recoverable');
    await page.goto('/recover-password');
    await page.getByRole('textbox', { name: 'Email', exact: true }).fill(email);
    await page.getByRole('button', { name: 'Send password reset link' }).click();
    await expect(page.getByText('If an account uses this address, a reset link will be sent.')).toBeVisible();

    const reset = await accountMail(page.request, email, 'recover-password');
    expect(new URL(reset.url).origin).toBe(new URL(baseURL!).origin);
    await page.goto(reset.url);
    const replacement = 'a-new-fixture-passphrase-2026';
    await page.getByLabel('New password', { exact: true }).fill(replacement);
    await page.getByLabel('Confirm new password', { exact: true }).fill(replacement);
    await page.getByRole('button', { name: 'Update password' }).click();
    await expect(page.getByRole('heading', { name: 'Password updated' })).toBeVisible();

    const stale = await oldSession.get('/api/account/session');
    expect(await stale.json()).toMatchObject({ user: null });
    const replay = await post(page.request, '/api/account/password-recovery/complete', { token: reset.token, password });
    expect(replay.ok()).toBe(false);
    const oldPassword = await post(page.request, '/api/account/login', { email, password });
    expect(oldPassword.status()).toBe(401);
    const login = await post(page.request, '/api/account/login', { email, password: replacement });
    expect(await login.json()).toMatchObject({ user: { email, emailVerified: true } });
  } finally {
    await oldSession.dispose();
  }
});

test('configured Ollama interprets a synthetic request without saving a model preview', async ({ request }) => {
  test.skip(process.env.INTELLICART_E2E_MODEL !== '1', 'Requires the optional local Ollama model.');
  test.setTimeout(65_000);
  await register(request, 'local-model');
  const created = await post(request, '/api/households', { name: 'Local model fixture' });
  expect(created.ok(), await created.text()).toBeTruthy();
  const household = (await created.json()).activeHouseholdId;
  expect(await (await request.get(home + '/assistant/status', { headers: householdHeader(household) })).json())
    .toEqual({ modelAvailable: true, provider: 'ollama' });
  const reply = await post(request, home + '/assistant/stream', {
    message: 'Plan 3 days of vegetarian meals for 2 people with a budget of INR 1200. Avoid dairy.', useModel: true
  }, household);
  expect(reply.ok(), await reply.text()).toBeTruthy();
  const lines = (await reply.text()).split(/\r?\n/);
  const data = lines.filter(line => line.startsWith('data:')).map(line => JSON.parse(line.slice(5).trim()));
  expect(data).toEqual(expect.arrayContaining([expect.objectContaining({
    intent: 'MEAL_PLAN', mode: 'model', planInput: expect.objectContaining({
      days: 3, servings: 2, vegetarian: true, budgetPaise: 120000,
      excludedAllergens: expect.arrayContaining(['dairy'])
    })
  })]));
  expect((await request.get(home + '/plan', { headers: householdHeader(household) })).status()).toBe(204);
});

const checkout = '/api/integrations/swiggy/checkout';

test('checkout rehearsal verifies quote, approval and a recovered timeout in the browser', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 980 });
  await register(page.request, 'checkout-rehearsal');
  const created = await post(page.request, '/api/households', { name: 'Rehearsal kitchen' });
  expect(created.ok(), await created.text()).toBeTruthy();
  await page.goto('/home/checkout-rehearsal');
  await page.getByRole('combobox', { name: 'Rehearsal scenario' }).selectOption('TIMEOUT_RECOVERABLE');
  await page.getByRole('button', { name: 'Prepare rehearsal quote' }).click();
  await expect(page.getByRole('heading', { name: 'Review the rehearsal quote' })).toBeVisible();
  await expect(page.getByText('Cash on delivery', { exact: true })).toBeVisible();
  await expect(page.getByText(/Fictional Lane/)).toBeVisible();
  const approve = page.getByRole('button', { name: 'Approve rehearsal quote' });
  await expect(approve).toBeDisabled();
  await page.getByRole('checkbox', { name: /I reviewed the items/ }).check();
  await approve.click();
  await page.getByRole('button', { name: 'Submit rehearsal order' }).click();
  await expect(page.getByText('Outcome unknown', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Reconcile rehearsal' }).click();
  await expect(page.getByText('Simulated order confirmed', { exact: true })).toBeVisible();
  await expect(page.getByText(/SIM-FOOD-/)).toBeVisible();
  if (process.env.INTELLICART_CAPTURE === '1') {
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.screenshot({ path: '../docs/screenshots/checkout-rehearsal.png', fullPage: true, animations: 'disabled' });
  }
});

test('rehearsal rejects changes and replays one recorded submission', async ({ request }) => {
  await register(request, 'checkout-contract');
  const created = await post(request, '/api/households', { name: 'Fixture spending room' });
  expect(created.ok(), await created.text()).toBeTruthy();
  const house = (await created.json()).activeHouseholdId;
  const status = await request.get(checkout + '/status', { headers: householdHeader(house) });
  expect(await status.json()).toEqual({ available: true, mode: 'rehearsal', livePlacementAvailable: false });

  for (const scenario of ['PRICE_CHANGED', 'ADDRESS_CHANGED']) {
    const response = await post(request, checkout + '/quote', { server: 'food', scenario }, house);
    expect(response.ok(), await response.text()).toBeTruthy();
    const { quoteId, version } = await response.json();
    const checked = await post(request, checkout + '/confirm', { quoteId, version, confirmed: true, idempotencyKey: randomUUID() }, house);
    expect(await checked.json()).toMatchObject({ state: 'REVIEW_REQUIRED', orders: [], simulated: true });
  }

  const response = await post(request, checkout + '/quote', { server: 'instamart', scenario: 'PARTIAL' }, house);
  expect(response.ok(), await response.text()).toBeTruthy();
  const { quoteId, version } = await response.json();
  const input = { quoteId, version, confirmed: true, idempotencyKey: randomUUID() };
  const [first, second] = await Promise.all([
    post(request, checkout + '/confirm', input, house), post(request, checkout + '/confirm', input, house)
  ]);
  expect(first.ok(), await first.text()).toBeTruthy();
  expect(second.ok(), await second.text()).toBeTruthy();
  const stored = await request.get(checkout + '/attempts/' + quoteId, { headers: householdHeader(house) });
  expect(await stored.json()).toMatchObject({ state: 'PARTIAL', orders: [{ state: 'CONFIRMED' }, { state: 'FAILED' }] });
  const repeated = await post(request, checkout + '/confirm', { ...input, idempotencyKey: randomUUID() }, house);
  expect(repeated.status()).toBe(409);
});
