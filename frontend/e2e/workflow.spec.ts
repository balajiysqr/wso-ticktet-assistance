import { expect, test } from '@playwright/test';

test('receives a webhook, displays verified evidence, exports the filtered ticket, and records audit', async ({ page, request }) => {
  const nonce = Date.now().toString(36);
  const sourceId = 'browser-' + nonce;
  const number = 'INC-' + nonce;
  const now = new Date().toISOString();
  const event = {
    sourceId, number, shortDescription: 'Agent access denied', description: 'Agent access denied after roster update.',
    affectedUser: 'demo-mapping', assignmentGroup: 'wso-support', environment: 'UAT',
    createdAt: now, updatedAt: now, version: 1
  };
  const sent = await request.post('/api/v1/webhooks/servicenow', {
    headers: { 'X-WSO-Webhook-Secret': 'local-webhook' }, data: event
  });
  expect(sent.status()).toBe(202);
  await page.goto('/');
  await page.getByLabel('Username').fill('operator');
  await page.getByLabel('Password').fill('local-operator');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await page.getByRole('link', { name: 'Tickets', exact: true }).click();
  await page.getByLabel('Ticket number', { exact: true }).fill(number);
  await page.getByRole('button', { name: 'Apply filters' }).click();
  const ticket = page.getByRole('row').filter({ hasText: number });
  await expect(ticket.getByText('Completed', { exact: true })).toBeVisible({ timeout: 20_000 });
  const exported = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export Excel' }).click();
  expect((await exported).suggestedFilename()).toBe('wso-tickets.xlsx');
  await ticket.getByRole('link', { name: 'Investigation' }).click();
  await expect(page.getByRole('heading', { name: 'Verified roster inconsistency' })).toBeVisible();
  await expect(page.getByRole('table', { name: 'Datastore evidence' }).getByText('AgentRosterMockModel')).toBeVisible();
  await page.getByRole('tab', { name: 'Recommendation' }).click();
  await expect(page.getByText('Actual user access requires separate verification.')).toBeVisible();
  await page.getByRole('link', { name: 'Audit history' }).click();
  await page.getByLabel('Ticket, actor, or correlation ID').fill(number);
  await page.getByRole('button', { name: 'Apply filters' }).click();
  await expect(page.getByRole('row').filter({ hasText: number }).getByText('Completed', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'Approvals' }).click();
  await expect(page.getByRole('heading', { name: 'Approvals are disabled' })).toBeVisible();
});

test('supports ticket navigation on a phone viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await page.getByLabel('Username').fill('viewer');
  await page.getByLabel('Password').fill('local-viewer');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await page.getByRole('button', { name: 'Toggle navigation' }).click();
  await page.getByRole('link', { name: 'Tickets', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Tickets' })).toBeVisible();
  const fits = await page.locator('body').evaluate(body => body.scrollWidth === window.innerWidth);
  expect(fits).toBe(true);
});
