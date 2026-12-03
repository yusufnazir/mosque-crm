import { test, expect } from '@playwright/test';

test('member overview loads without waiting for family data and defers finance history', async ({ page, context }) => {
  await context.addCookies([{ name: 'session_token', value: 'test-session', url: 'http://admin.lvh.me:3002' }]);

  const memberRequests: string[] = [];
  const paymentRequests: string[] = [];
  const relationshipRequests: string[] = [];
  let releaseRelationships: () => void = () => {};
  const relationshipsBlocked = new Promise<void>(resolve => { releaseRelationships = resolve; });

  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    let body: unknown = [];
    if (url.pathname === '/api/me') {
      body = { id: 1, username: 'test', superAdmin: true, permissions: [], roles: [] };
    } else if (url.pathname === '/api/admin/members/1398') {
      memberRequests.push(url.pathname);
      body = { id: 1398, firstName: 'Amina', lastName: 'Rahman', status: 'ACTIVE' };
    } else if (url.pathname === '/api/admin/members') {
      body = [{ id: 1398, firstName: 'Amina', lastName: 'Rahman' }, { id: 2, firstName: 'Omar', lastName: 'Rahman' }];
    } else if (url.pathname === '/api/genealogy/persons/1398/relationships') {
      relationshipRequests.push(url.pathname);
      await relationshipsBlocked;
      body = [{ relationshipType: 'CHILD', relatedPersonId: 2 }];
    } else if (url.pathname === '/api/contributions/payments/by-person/1398') {
      paymentRequests.push(url.search);
      if (url.search) body = { content: [], totalElements: 0, totalPages: 0 };
    } else if (url.pathname.includes('subscription')) {
      body = {};
    }
    await route.fulfill({ json: body });
  });

  try {
    await page.goto('/members/1398', { waitUntil: 'domcontentloaded' });
    const personalInformation = page.locator('main').getByText('Personal Information', { exact: true });
    await expect(personalInformation).toBeVisible();
    const main = page.locator('main');
    await expect(main.getByText('First Name', { exact: true })).toBeVisible();
    await expect(main.getByText('Last Name', { exact: true })).toBeVisible();
    await expect(main.getByText('Amina', { exact: true })).toBeVisible();
    await expect(main.getByText('Rahman', { exact: true })).toBeVisible();
    await expect.poll(() => relationshipRequests.length).toBeGreaterThan(0);
    expect(memberRequests.length).toBeLessThanOrEqual(2);
    expect(paymentRequests).not.toContain('');

    releaseRelationships();
    await main.getByRole('button', { name: 'Finance', exact: true }).click();
    await expect.poll(() => paymentRequests).toContain('');
    await main.getByRole('button', { name: 'Family', exact: true }).click();
    await expect(page.getByText('Immediate Family', { exact: true })).toBeVisible();
    await expect(main.getByRole('paragraph').filter({ hasText: 'Omar Rahman' })).toBeVisible();
  } finally {
    releaseRelationships();
  }
});