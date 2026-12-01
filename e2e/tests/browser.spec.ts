import AxeBuilder from '@axe-core/playwright';
import { expect, test, devices, type Page } from '@playwright/test';

async function screenshot(page: Page, name: string) {
  if (process.env.INTELLICART_CAPTURE === '1') {
    await page.screenshot({ path: '../docs/screenshots/' + name + '.png', fullPage: true, animations: 'disabled' });
  }
}

test('demo meal plan, pack optimization and approval form a complete shopping flow', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 980 });
  await page.goto('/');
  await expect(page.getByRole('heading', { level: 1 })).toContainText('Plan Smarter');
  await page.getByRole('link', { name: 'Try the demo' }).click();
  await expect(page.getByRole('button', { name: 'Demo mode' })).toBeVisible();
  await expect(page.getByText(/meals planned/i).first()).toBeVisible();
  await screenshot(page, 'dashboard-desktop');

  const nav = page.getByRole('navigation', { name: 'Main navigation' });
  await nav.getByRole('link', { name: 'Meal Planner' }).click();
  await page.getByRole('spinbutton', { name: 'Days' }).fill('3');
  await page.getByRole('combobox', { name: 'Diet', exact: true }).selectOption('vegetarian');
  const planRequest = page.waitForResponse(response =>
    response.url().endsWith('/api/demo/plan') && response.request().method() === 'POST');
  await page.getByRole('button', { name: 'Generate meal plan' }).click();
  const plan = await (await planRequest).json();
  expect(plan.meals).toHaveLength(3);
  expect(plan.meals.every((meal: { vegetarian: boolean }) => meal.vegetarian)).toBe(true);
  await expect(page.getByRole('heading', { name: 'Shopping list' })).toBeVisible();
  await screenshot(page, 'meal-plan');
  await page.getByRole('link', { name: 'Find best prices' }).click();
  await page.getByRole('button', { name: 'Optimize shopping list' }).click();
  const review = page.getByRole('button', { name: 'Prepare cart for review' });
  await expect(review).toBeEnabled();
  await screenshot(page, 'budget-packs');
  await review.click();

  await expect(page.getByRole('heading', { name: 'Cart review' })).toBeVisible();
  const approve = page.getByRole('button', { name: 'Approve simulated cart' });
  await expect(approve).toBeDisabled();
  await screenshot(page, 'cart-review');
  await page.getByRole('checkbox', { name: 'I approve this simulated cart and total.' }).check();
  await approve.click();
  await page.getByRole('button', { name: 'Simulate checkout' }).click();
  await expect(page.getByText('Simulated checkout confirmed')).toBeVisible();
  await screenshot(page, 'checkout-confirmed');

  await nav.getByRole('link', { name: 'Analytics' }).click();
  await expect(page.getByRole('heading', { name: /analytics/i, level: 1 })).toBeVisible();
});

test('mobile navigation fits and the dashboard passes WCAG A and AA axe checks', async ({ browser, baseURL }) => {
  const context = await browser.newContext({ ...devices['iPhone 13'], baseURL });
  try {
    const page = await context.newPage();
    await page.goto('/app');
    await expect(page.getByRole('button', { name: 'Demo mode' })).toBeVisible();
    await expect(page.getByText(/meals planned/i).first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
    await screenshot(page, 'dashboard-mobile');

    const scan = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
    expect(scan.violations.map(({ id, nodes }) => ({ id, nodes: nodes.map(node => node.target) }))).toEqual([]);

    await page.getByRole('button', { name: 'Open menu' }).click();
    await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Pantry' }).click();
    await expect(page.getByRole('heading', { level: 1, name: /pantry/i })).toBeVisible();
    await page.getByRole('button', { name: 'Switch to dark theme' }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  } finally {
    await context.close();
  }
});

test('a disconnected browser shows status and recovers on reconnect', async ({ page, context }) => {
  await page.goto('/app');
  await expect(page.getByRole('button', { name: 'Demo mode' })).toBeVisible();
  await expect.poll(() => page.evaluate(async () => {
    const bundle = document.querySelector<HTMLScriptElement>('script[src*="/assets/"]');
    return Boolean(navigator.serviceWorker.controller && bundle && await caches.match(bundle.src));
  })).toBe(true);
  await context.setOffline(true);
  await expect(page.getByText(/you’re offline/i)).toBeVisible();
  await page.reload();
  await expect(page.getByText(/you’re offline/i)).toBeVisible();
  await context.setOffline(false);
  await expect(page.getByText(/you’re offline/i)).toBeHidden();
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Pantry' }).click();
  await expect(page.getByRole('heading', { level: 1, name: /pantry/i })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Add pantry item' })).toBeEnabled();
});

test('assistant, expense settlement and disabled live mode have distinct routes', async ({ page }) => {
  await page.goto('/app/assistant');
  await page.getByRole('button', { name: 'What in my pantry expires soon?' }).click();
  const conversation = page.getByRole('log', { name: 'Assistant conversation' });
  await expect(conversation.getByRole('link', { name: 'Open pantry' })).toBeVisible();
  await page.getByRole('button', { name: 'Clear conversation' }).click();
  await expect(conversation.getByRole('link', { name: 'Open pantry' })).toHaveCount(0);

  const nav = page.getByRole('navigation', { name: 'Main navigation' });
  await nav.getByRole('link', { name: 'Group Orders' }).click();
  await page.getByRole('button', { name: 'Calculate settlement' }).click();
  await expect(page.getByText(/Owes ₹300/)).toHaveCount(3);
  await expect(page.getByRole('heading', { name: 'Expense settlement' })).toBeVisible();

  await nav.getByRole('link', { name: 'Integrations' }).click();
  await expect(page.getByRole('heading', { name: 'Swiggy MCP' })).toBeVisible();
  await expect(page.getByRole('button', { name: /connect.*swiggy/i })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Demo mode' })).toBeVisible();
});
