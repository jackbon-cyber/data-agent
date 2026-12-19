// 前端联调测试配置。
// 复用系统已装的 Chrome（channel: 'chrome'），避免下载浏览器二进制。
const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: './tests',
  timeout: 90_000,
  fullyParallel: false,
  workers: 1,
  reporter: [['line']],
  use: {
    channel: 'chrome',
    headless: true,
    baseURL: 'http://localhost:8080',
    trace: 'retain-on-failure',
  },
});

