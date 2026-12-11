import { test, expect } from '@playwright/test';
test('single JAR smoke: assets, health, 13 workspaces and disabled actions', async ({page})=>{
  const errors=[]; const calls=[];
  page.on('pageerror', e=>errors.push(e.message));
  page.on('request', r=>{if(new URL(r.url()).pathname.includes('/api/'))calls.push([r.method(),new URL(r.url()).pathname])});
  const response=await page.goto('app/');
  expect(response?.status()).toBe(200);
  await expect(page.getByTestId('health')).toHaveText('API: UP');
  const nav=page.getByRole('navigation',{name:'Рабочие места'});
  await expect(nav.getByRole('button')).toHaveCount(13);
  for (const button of await nav.getByRole('button').all()) {
    await button.click();
    await expect(button).toHaveAttribute('aria-pressed','true');
    await expect(page.getByRole('region',{name:'Экраны'}).getByRole('button').first()).toBeVisible();
  }
  await page.getByRole('region',{name:'Экраны'}).getByRole('button').first().click();
  await expect(page.getByRole('button',{name:'Бизнес-действие заблокировано'})).toBeDisabled();
  await expect(page.getByRole('note')).toContainText('Все бизнес-команды отключены');
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
  expect(errors).toEqual([]);
  expect(calls.length).toBeGreaterThan(0);
  expect(calls.every(([method,path])=>method==='GET'&&path.endsWith('/api/v1/health'))).toBe(true);
});
test('smoke admission does not open business API or unsafe frontend methods', async ({request})=>{
  expect((await request.get('api/v1/health')).status()).toBe(200);
  expect([401,403]).toContain((await request.get('api/v1/iam/me/tenants')).status());
  expect([401,403]).toContain((await request.post('app/index.html',{data:{}})).status());
  expect([401,403]).toContain((await request.get('app/unadmitted')).status());
});
