// 前端联调测试配置。
// 复用系统已装的 Chrome（channel: 'chrome'），避免下载浏览器二进制。
const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: './tests',
  // 真实模型单次响应可达约 60 秒且波动，整条用例要留出多次等待的余量。
  // 必须大于断言里的显式超时（120 秒），否则断言还没等到就被用例超时掐断。
  timeout: 240_000,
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

