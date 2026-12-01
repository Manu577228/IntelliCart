import { expect, test, type APIRequestContext } from '@playwright/test';

async function csrf(request: APIRequestContext) {
  const response = await request.get('/api/demo/dashboard');
  expect(response.ok()).toBeTruthy();
  const cookie = (await request.storageState()).cookies.find(entry => entry.name === 'XSRF-TOKEN');
  expect(cookie).toBeDefined();
  return { 'X-XSRF-TOKEN': decodeURIComponent(cookie!.value) };
}

test('pantry writes require CSRF and are isolated between browser sessions', async ({ request, playwright, baseURL }) => {
  const headers = await csrf(request);
  const data = { name: 'Session A oats', quantity: 200, unit: 'G', expiresOn: null, lowStockThreshold: 40 };
  const missingToken = await request.post('/api/demo/pantry', { data });
  expect(missingToken.status()).toBe(403);
  const added = await request.post('/api/demo/pantry', { headers, data });
  expect(added.ok()).toBeTruthy();
  expect(await added.json()).toEqual(expect.arrayContaining([expect.objectContaining({ name: data.name })]));

  const isolated = await playwright.request.newContext({ baseURL });
  try {
    const response = await isolated.get('/api/demo/pantry');
    expect(response.ok()).toBeTruthy();
    expect(await response.json()).not.toEqual(expect.arrayContaining([expect.objectContaining({ name: data.name })]));
  } finally {
    await isolated.dispose();
  }
});

test('approval binds a quote version and repeated simulation returns one receipt', async ({ request }) => {
  const headers = await csrf(request);
  const catalogResponse = await request.get('/api/demo/catalog');
  expect(catalogResponse.ok()).toBeTruthy();
  const [first, second] = await catalogResponse.json();
  const submit = (path: string, data: object) => request.post('/api/demo/' + path, { headers, data });
  const review = async (productId: string) => {
    const response = await submit('cart/review', { budgetPaise: 100_000, selections: [{ productId, quantity: 1 }] });
    expect(response.ok()).toBeTruthy();
    return response.json();
  };

  const old = await review(first.id);
  const current = await review(second.id);
  expect(current.version).toBeGreaterThan(old.version);
  expect((await submit('cart/approve', { version: old.version, accepted: true })).status()).toBe(409);
  expect((await submit('cart/simulate', { version: current.version, idempotencyKey: 'not-approved' })).status()).toBe(409);

  const approval = await submit('cart/approve', { version: current.version, accepted: true });
  expect(approval.ok()).toBeTruthy();
  const approved = await approval.json();
  expect(approved.state).toBe('APPROVED');
  const payload = { version: approved.version, idempotencyKey: 'same-cart' };
  const [a, b] = await Promise.all([submit('cart/simulate', payload), submit('cart/simulate', payload)]);
  expect(a.ok()).toBeTruthy();
  expect(b.ok()).toBeTruthy();
  const [one, two] = await Promise.all([a.json(), b.json()]);
  expect(one.state).toBe('CONFIRMED');
  expect(one.confirmationId).toBeTruthy();
  expect(two.confirmationId).toBe(one.confirmationId);
});
