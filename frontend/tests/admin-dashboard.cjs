const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 20000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.ADMIN_DASHBOARD_FIXTURE)
const format = value => new Intl.NumberFormat('vi-VN').format(BigInt(value))

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    async function login(name) {
      await page.goto(f.url)
      await page.locator('header nav').getByRole('button', { name: 'Đăng nhập', exact: true }).click()
      await page.getByLabel('Tên đăng nhập').fill(name)
      await page.getByLabel('Mật khẩu', { exact: true }).fill(f.password)
      await page.locator('form').getByRole('button', { name: 'Đăng nhập', exact: true }).click()
      await expect(page.locator('header nav').getByRole('button', { name: 'Đăng xuất', exact: true })).toBeVisible()
    }
    await login(f.login)
    await expect(page.getByRole('heading', { name: 'Dashboard quản trị' })).toBeVisible()
    await expect(page.getByTestId('kpi-0')).toHaveText(format(f.expected.totalPatients))
    await expect(page.getByTestId('kpi-2')).toHaveText(`${format(f.expected.receivedAmount)} đ`)
    await page.reload()
    await expect(page.getByRole('heading', { name: 'Dashboard quản trị' })).toBeVisible()
    for (const range of ['today', 'month', 'quarter']) {
      await page.getByLabel('Khoảng thời gian').selectOption(range)
      await expect(page.getByTestId('kpi-0')).toBeVisible()
    }
    await page.getByLabel('Khoảng thời gian').selectOption('custom')
    await page.getByLabel('Từ ngày', { exact: true }).fill('1900-01-01')
    await page.getByLabel('Đến ngày', { exact: true }).fill('1900-01-01')
    await page.getByRole('button', { name: 'Áp dụng', exact: true }).click()
    await expect(page.getByText('Chưa có lượt khám hoặc khoản thực thu trong kỳ.')).toBeVisible()
    await expect(page.getByTestId('kpi-2')).toHaveText('0 đ')
    await page.getByLabel('Đến ngày', { exact: true }).fill('1900-12-31')
    await page.getByRole('button', { name: 'Áp dụng', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('93 ngày')
    await page.getByLabel('Khoảng thời gian').selectOption('7days')
    await expect(page.getByTestId('kpi-0')).toBeVisible()
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `Overflow ${width}`)
      await page.screenshot({ path: path.resolve(`target/admin-dashboard-${width}.png`), fullPage: true })
    }
    await page.getByRole('button', { name: 'Thực thu', exact: true }).click()
    await expect(page.getByRole('button', { name: 'Thực thu', exact: true })).toHaveAttribute('aria-pressed', 'true')
    await page.route('**/api/admin/dashboard?**', route => route.abort())
    await page.getByRole('button', { name: 'Làm mới', exact: true }).click()
    await expect(page.getByRole('alert')).toBeVisible()
    await expect(page.getByTestId('kpi-0')).toHaveCount(0)
    await page.unroute('**/api/admin/dashboard?**')
    await page.getByRole('button', { name: 'Thử lại', exact: true }).click()
    await expect(page.getByTestId('kpi-0')).toBeVisible()
    for (const [loginName, label] of [[f.patient, 'Tìm lịch khám'], [f.doctor, 'Khám trực tiếp']]) {
      await context.clearCookies()
      await page.evaluate(() => sessionStorage.clear())
      await login(loginName)
      await expect(page.locator('header nav').getByRole('button', { name: label, exact: true })).toBeVisible()
      await expect(page.getByRole('heading', { name: 'Dashboard quản trị' })).toHaveCount(0)
      await expect(page.locator('header nav').getByRole('button', { name: 'Dashboard', exact: true })).toHaveCount(0)
    }
    assert.deepEqual(errors, [])
    console.log('PASS actual Admin login/default/reload, SQL totals, time filters, empty/invalid/network/retry, chart, four widths, patient/doctor navigation')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
