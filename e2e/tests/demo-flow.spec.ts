import { expect, test, type Page } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';

const ADMIN_URL = process.env.E2E_ADMIN_URL ?? 'http://localhost:5173';
const ARTIFACT_DIR = path.resolve('e2e/artifacts');

async function shot(page: Page, name: string): Promise<void> {
  fs.mkdirSync(ARTIFACT_DIR, { recursive: true });
  await page.screenshot({ path: path.join(ARTIFACT_DIR, name) });
}

async function loginSaas(page: Page, email: string, password: string): Promise<void> {
  await page.goto('/login');
  await page.locator('#email').fill(email);
  await page.locator('#password').fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page).toHaveURL(/\/workspace/);
  await expect(page.getByRole('heading', { name: /欢迎回来/ })).toBeVisible();
}

async function selectLoadedOption(page: Page, selector: string, value: string): Promise<void> {
  await expect(page.locator(`${selector} option[value="${value}"]`)).toBeAttached();
  await page.locator(selector).selectOption(value);
}

// Acceptance flow from docs/functional-design.md §8 items 1–5, run against the real memory-profile backend.
test.describe.serial('demo acceptance flow', () => {

  const suffix = Date.now().toString(36).slice(-6);
  const tenantCode = `e2e-${suffix}`;
  const tenantName = `E2E 航空 ${suffix}`;
  const tenantAdminEmail = `admin-${suffix}@e2e.aero`;
  const dispatcherEmail = `dispatcher-${suffix}@e2e.aero`;
  const registration = `B-${suffix.toUpperCase()}`;
  let tenantAdminPassword = '';
  let dispatcherPassword = '';

  test('1. platform admin creates a tenant and receives one-time initial password', async ({
    page,
  }) => {
    await page.goto(`${ADMIN_URL}/login`);
    await page.locator('#admin-email').fill('admin@aerotally.dev');
    await page.locator('#admin-password').fill('Admin@1234');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page).toHaveURL(/\/dashboard/);
    await expect(page.getByRole('heading', { name: '运营概览' })).toBeVisible();
    await shot(page, '01-admin-dashboard.png');

    await page
      .getByRole('navigation', { name: '后台导航' })
      .getByRole('button', { name: '租户管理' })
      .click();
    await expect(page).toHaveURL(/\/tenants/);
    await page.getByRole('button', { name: '新建租户' }).click();
    await page.locator('#create-tenant-code').fill(tenantCode);
    await page.locator('#create-tenant-name').fill(tenantName);
    await page.locator('#create-tenant-plan').click();
    await page.locator('.semi-select-option').first().click();
    // Semi Design Select commits the value as the dropdown closes; let it settle before submitting.
    await page.waitForTimeout(300);
    await page.locator('#create-tenant-admin-email').fill(tenantAdminEmail);
    await page.locator('#create-tenant-admin-name').fill('E2E 管理员');
    await page.getByRole('dialog', { name: '新建租户' }).getByRole('button', { name: 'confirm' }).click();

    await expect(page.getByText('初始管理员密码（仅显示一次）')).toBeVisible();
    tenantAdminPassword = (await page.locator('.secret-value').innerText()).trim();
    expect(tenantAdminPassword.length).toBeGreaterThan(0);
    await shot(page, '02-admin-tenant-created.png');
    await page.getByRole('button', { name: '我已记录' }).click();
    await expect(page.getByText(tenantCode, { exact: true }).first()).toBeVisible();
  });

  test('2. tenant admin signs in, adds a dispatcher and a fleet aircraft', async ({ page }) => {
    await loginSaas(page, tenantAdminEmail, tenantAdminPassword);
    await shot(page, '03-saas-workspace.png');

    await page.locator('aside').getByRole('link', { name: '团队与权限', exact: true }).click();
    await expect(page).toHaveURL(/\/team/);
    await page.getByRole('button', { name: '添加成员' }).first().click();
    const memberDialog = page.getByRole('dialog');
    await memberDialog.locator('#team-email').fill(dispatcherEmail);
    await memberDialog.locator('#team-display-name').fill('E2E 签派员');
    await memberDialog.locator('#team-role').selectOption('DISPATCHER');
    await memberDialog.getByRole('button', { name: '添加成员' }).click();

    await expect(page.getByText('成员已添加 · 初始密码仅显示一次')).toBeVisible();
    dispatcherPassword = (await page.locator('[data-testid="initial-password"]').innerText()).trim();
    expect(dispatcherPassword.length).toBeGreaterThan(0);
    await shot(page, '04-saas-team-member-created.png');
    await page.getByRole('button', { name: '我已保存，关闭' }).click();
    await expect(page.getByText(dispatcherEmail, { exact: true }).first()).toBeVisible();

    await page.locator('aside').getByRole('link', { name: '机队与性能', exact: true }).click();
    await expect(page).toHaveURL(/\/fleet/);
    await page.getByRole('button', { name: '新增机号' }).click();
    const fleetDialog = page.getByRole('dialog');
    await fleetDialog.locator('#fleet-registration').fill(registration);
    await selectLoadedOption(page, '#fleet-aircraft-type', 'A320');
    await fleetDialog.getByRole('button', { name: '添加机号' }).click();
    await expect(fleetDialog).toBeHidden();
    await expect(page.locator('tbody').getByText(registration, { exact: true })).toBeVisible();
    await shot(page, '05-saas-fleet.png');

    await page.getByRole('button', { name: '退出登录' }).click();
    await expect(page).toHaveURL(/\/login/);
  });

  test('3-5. dispatcher creates, previews, saves, recalculates and exports a plan', async ({
    page,
  }) => {
    await loginSaas(page, dispatcherEmail, dispatcherPassword);
    await page.locator('aside').getByRole('link', { name: '新建飞行计划', exact: true }).click();
    await expect(page).toHaveURL(/\/plans\/new/);

    // Step 1: route basics.
    await page.locator('#plan-origin').fill('ZSPD');
    await page.getByRole('option', { name: /ZSPD/ }).click();
    await page.locator('#plan-destination').fill('ZBAA');
    await page.getByRole('option', { name: /ZBAA/ }).click();
    await page.getByRole('button', { name: '整点' }).click();
    await page.locator('#plan-route-text').fill('ZSPD A593 PUD ZBAA');
    await page.getByRole('button', { name: '下一步' }).click();

    // Step 2: aircraft and load.
    await selectLoadedOption(page, '#plan-aircraft-type', 'A320');
    await selectLoadedOption(page, '#plan-registration', registration);
    await page.locator('#plan-payload').fill('12000');
    await page.getByRole('button', { name: '下一步' }).click();

    // Step 3: fuel policy.
    await selectLoadedOption(page, '#plan-fuel-policy', 'standard-jet');
    await page.getByRole('button', { name: '下一步' }).click();

    // Step 4: alternates use defaults; continue to review.
    await page.getByRole('button', { name: '下一步' }).click();
    await expect(page.getByRole('heading', { name: /检查并计算/ })).toBeVisible();

    // Step 5: preview calculation, then persist as a calculated plan.
    await page.getByRole('button', { name: '预览计算' }).click();
    await expect(page.getByRole('heading', { name: '预览结果' })).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText('DEMO_DATA_NOT_FOR_DISPATCH').first()).toBeVisible();
    await shot(page, '06-saas-plan-preview.png');

    await page.getByRole('button', { name: '保存并生成' }).click();
    await expect(page).toHaveURL(/\/plans\/(?!new$)[^/]+$/, { timeout: 30_000 });
    await expect(page.getByText('已计算', { exact: true })).toBeVisible();
    await expect(page.getByText('v1', { exact: true }).first()).toBeVisible();
    await shot(page, '07-saas-plan-detail.png');

    // Recalculate to v2 and inspect version history.
    await page.getByRole('button', { name: '重算', exact: true }).click();
    await page.getByRole('button', { name: '确认重算' }).click();
    await expect(page.getByText('计划已重新计算（v2）')).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText('v2', { exact: true }).first()).toBeVisible();

    await page.getByRole('tab', { name: /版本历史/ }).click();
    await expect(page.getByRole('button', { name: /^v1\b/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /^v2\b/ })).toBeVisible();
    await shot(page, '08-saas-plan-versions.png');

    // Export OFP PDF and verify the browser receives a non-empty download.
    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: 'OFP PDF' }).click();
    const download = await downloadPromise;
    expect(download.suggestedFilename()).toMatch(/^OFP-.*\.pdf$/);
    const downloadedPath = await download.path();
    expect(downloadedPath).not.toBeNull();
    expect(fs.statSync(downloadedPath as string).size).toBeGreaterThan(0);
    await expect(page.getByText(/已生成 .* 的 PDF OFP/)).toBeVisible();
    await shot(page, '09-saas-ofp-exported.png');
  });
});
