// 前端联调：真实浏览器 + 真实后端。
// 这些断言检查的是「用户看到的页面」，而不是静态文件是否存在。
import { expect, test } from '@playwright/test';

const TOKEN = process.env.UI_TOKEN || 'ui-token';

test.beforeEach(async ({ page }) => {
  await page.goto('/');
});

test('页面加载并渲染提问表单', async ({ page }) => {
  await expect(page.locator('h1')).toContainText('数据分析工作台');
  await expect(page.locator('#question')).toBeVisible();
  await expect(page.locator('#metric')).toBeVisible();
  await expect(page.locator('#dimension')).toBeVisible();
  await expect(page.locator('#token')).toBeVisible();
  await expect(page.locator('#ask-form button[type="submit"]')).toBeVisible();
});

test('指标下拉包含语义底座里的指标', async ({ page }) => {
  const options = await page.locator('#metric option').allTextContents();
  expect(options).toContain('有效点击率');
  expect(options).toContain('不良率');
});

test('未填令牌时给出未授权提示，而不是静默失败', async ({ page }) => {
  await page.fill('#question', '有效点击率为什么下降');
  await page.click('#ask-form button[type="submit"]');
  // 用户必须看到明确的拒绝原因。
  await expect(page.locator('body')).toContainText('未授权', { timeout: 30_000 });
  await expect(page.locator('body')).toContainText('可信报告');
});

test('填令牌后能完成一次分析并渲染结果', async ({ page }) => {
  await page.fill('#question', '有效点击率为什么下降');
  await page.fill('#token', TOKEN);
  await page.click('#ask-form button[type="submit"]');

  // 等待结果区出现真实内容：SQL、口径、图表。
  // SQL 关键字大小写不固定，断言用不区分大小写的正则。
  await expect(page.locator('#sql-panel')).toContainText(/select/i, { timeout: 120_000 });
  await expect(page.locator('#chart-panel')).toContainText('结果分布', { timeout: 120_000 });
  await expect(page.locator('#required-filters')).toContainText('is_test_account', { timeout: 120_000 });
});

test('图表真的画出了条形，而不只是一个空容器', async ({ page }) => {
  await page.fill('#question', '有效点击率为什么下降');
  await page.fill('#token', TOKEN);
  await page.click('#ask-form button[type="submit"]');

  const chart = page.locator('#chart-panel');
  // 真实模型的响应可能接近一分钟，等待必须显式放宽，不能用默认 5 秒。
  await expect(chart).toContainText('结果分布', { timeout: 120_000 });
  // 有子元素才说明画了条形。
  await expect.poll(async () => chart.locator('*').count(), { timeout: 120_000 })
    .toBeGreaterThan(3);
});

test('复核判定与原因会展示给用户', async ({ page }) => {
  await page.fill('#question', '有效点击率为什么下降');
  await page.fill('#token', TOKEN);
  await page.click('#ask-form button[type="submit"]');

  const verdict = page.locator('#verdict-panel');
  await expect(verdict).not.toBeEmpty({ timeout: 120_000 });
  await expect(verdict).toContainText(/通过|部分通过|失败/, { timeout: 120_000 });
});

test('请求 ID 与意图来源会展示，便于排查', async ({ page }) => {
  await page.fill('#question', '有效点击率为什么下降');
  await page.fill('#token', TOKEN);
  await page.click('#ask-form button[type="submit"]');

  // 请求 ID 来自响应头，必须真的显示出来，而不是占位符。
  // 真实模型可能接近一分钟，两条断言都必须显式放宽超时。
  const requestId = page.locator('#request-id');
  await expect(requestId).not.toHaveText('（未返回）', { timeout: 120_000 });
  await expect(requestId).not.toHaveText('—', { timeout: 120_000 });
  // 离线或在线都应能说明意图来自哪里。
  await expect(page.locator('#intent-source')).toContainText(/模型解析|显式参数/, { timeout: 120_000 });
});
