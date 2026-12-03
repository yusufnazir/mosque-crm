import { test, expect } from '@playwright/test';

test('member search applies draft fields and filters only on submission', async ({ page, context }) => {
  await context.addCookies([{ name: 'session_token', value: 'test-session', url: 'http://admin.lvh.me:3002' }]);
  const searches: URLSearchParams[] = [];

  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    let body: unknown = [];
    if (url.pathname === '/api/me') {
      body = { id: 1, username: 'test', superAdmin: true, permissions: [], roles: [] };
    } else if (url.pathname === '/api/persons/page') {
      searches.push(url.searchParams);
      body = { content: [{ id: 1, firstName: 'Amina', lastName: 'Rahman', status: 'ACTIVE', gender: 'FEMALE', dateOfBirth: '1990-05-15' }], totalElements: 35, totalPages: 2 };
    } else if (url.pathname.includes('subscription')) {
      body = {};
    }
    await route.fulfill({ json: body });
  });

  await page.goto('/members', { waitUntil: 'domcontentloaded' });
  const main = page.locator('main');
  await expect(main.getByRole('heading', { name: /all members/i })).toBeVisible();
  // Every filter control must share one height, otherwise the native selects render shorter than the inputs.
  const filterControls = [
    main.getByLabel('First Name'),
    main.getByLabel('Last Name'),
    main.getByLabel('Email', { exact: true }),
    main.getByLabel('Phone', { exact: true }),
    main.getByLabel('Gender'),
    main.getByLabel('Age operator'),
    main.getByLabel('Age value'),
  ];
  const heights: number[] = [];
  for (const control of filterControls) {
    const box = await control.boundingBox();
    expect(box).not.toBeNull();
    heights.push(box!.height);
  }
  expect(Math.max(...heights) - Math.min(...heights)).toBeLessThanOrEqual(1);
  expect(heights[0]).toBeGreaterThanOrEqual(38);
  const age = (() => {
    const today = new Date();
    let years = today.getFullYear() - 1990;
    const monthDiff = today.getMonth() + 1 - 5;
    if (monthDiff < 0 || (monthDiff === 0 && today.getDate() < 15)) years -= 1;
    return years;
  })();
  await expect(main.getByRole('columnheader', { name: 'Age', exact: true })).toBeVisible();
  await expect(main.getByRole('columnheader', { name: 'Gender', exact: true })).toBeVisible();
  await expect(main.getByRole('cell', { name: 'Female', exact: true })).toBeVisible();
  await expect(main.getByRole('cell', { name: String(age), exact: true })).toBeVisible();
  await page.waitForTimeout(600);
  const initialCount = searches.length;

  await main.getByLabel('Search members...').fill('amina');
  await main.getByLabel('First Name').fill('Ami');
  await main.getByLabel('Last Name').fill('Rah');
  await main.getByLabel('Email', { exact: true }).fill('example.com');
  await main.getByLabel('Phone', { exact: true }).fill('123');
  await main.getByLabel('Gender').selectOption('female');
  await main.getByLabel('Age operator').selectOption('between');
  await main.getByLabel('Age value').fill('20');
  await main.getByLabel('Maximum age').fill('35');
  await main.getByRole('button', { name: 'Filters', exact: true }).click();
  await main.getByLabel('Active', { exact: true }).check();
  await page.waitForTimeout(600);
  expect(searches).toHaveLength(initialCount);

  await main.getByRole('button', { name: 'Search', exact: true }).click();
  await expect.poll(() => searches.length).toBeGreaterThan(initialCount);
  const submitted = searches[searches.length - 1];
  expect(Object.fromEntries(submitted)).toMatchObject({
    search: 'amina', firstName: 'Ami', lastName: 'Rah', email: 'example.com', phone: '123',
    statuses: 'ACTIVE', gender: 'female', minAge: '20', maxAge: '35', page: '0',
  });

  await main.getByLabel('First Name').fill('Other');
  const afterSubmit = searches.length;
  await main.getByRole('button', { name: '2', exact: true }).click();
  await expect.poll(() => searches.length).toBeGreaterThan(afterSubmit);
  expect(searches[searches.length - 1].get('firstName')).toBe('Ami');
  expect(searches[searches.length - 1].get('page')).toBe('1');

  await main.getByLabel('First Name').press('Enter');
  await expect.poll(() => searches[searches.length - 1].get('firstName')).toBe('Other');
  expect(searches[searches.length - 1].get('page')).toBe('0');

  for (const [operator, minAge, maxAge] of [
    ['eq', '30', '30'], ['gt', '31', null], ['gte', '30', null],
    ['lt', null, '29'], ['lte', null, '30'],
  ]) {
    await main.getByLabel('Age operator').selectOption(operator!);
    await main.getByLabel('Age value').fill('30');
    const beforeSearch = searches.length;
    await main.getByRole('button', { name: 'Search', exact: true }).click();
    await expect.poll(() => searches.length).toBeGreaterThan(beforeSearch);
    expect(searches[searches.length - 1].get('minAge')).toBe(minAge);
    expect(searches[searches.length - 1].get('maxAge')).toBe(maxAge);
  }
});