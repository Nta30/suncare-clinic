// Existing DB Test data only. No fixture seed, intercepted API response or state override.
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const settings = JSON.parse(fs.readFileSync(process.env.SUNCARE_TASK01_SETTINGS, 'utf8'))
expect.configure({ timeout: 20000 })

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  const errors = []
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    const page = await context.newPage()
    page.on('pageerror', error => errors.push(error.message))
    await page.goto(settings.url)
    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).first().click()
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(settings.accounts.doctor.loginName)
    await page.getByLabel('Mật khẩu', { exact: true }).fill(settings.accounts.doctor.password)
    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).last().click()
    await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await page.getByLabel('Ngày khám', { exact: true }).fill(settings.pendingDate)
    await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(settings.pendingEncounterCode)
    await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${settings.pendingEncounterCode} của `) }).click()
    await expect(page.getByRole('tab', { name: 'Cận lâm sàng', exact: true })).toBeVisible()
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Xem / in phiếu chẩn đoán', exact: true })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Xem / in đơn thuốc', exact: true })).toHaveCount(0)
    const token = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
    const root = `${settings.url}/api/doctor/encounters/${settings.pendingEncounterId}`
    const headers = { Authorization: `Bearer ${token}` }
    const denied = await context.request.get(`${root}/clinical/print-detail`, { headers })
    assert.equal(denied.status(), 409)
    assert.equal((await denied.json()).code, 'FINAL_DIAGNOSIS_REQUIRED')
    const ordersResponse = await context.request.get(`${root}/clinical-orders`, { headers })
    assert.equal(ordersResponse.status(), 200)
    const orders = await ordersResponse.json()
    assert(orders.length > 0)
    for (const order of orders.filter(order => order.status === 'READY')) {
      assert.equal(order.paymentStatus, 'PAID')
      assert.equal(BigInt(order.outstandingAmount), 0n)
      assert(order.fullyPaidAt && order.expiresAt)
    }
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `overflow ${width}`)
      await page.screenshot({ path: path.join(settings.output, `task01-existing-${width}.png`), fullPage: true })
    }
    await page.reload()
    await expect(page.getByRole('button', { name: 'Khám trực tiếp', exact: true })).toBeVisible()
    assert.equal((await context.request.post(`${settings.url}/api/auth/logout`, { headers })).status(), 204)
    assert.deepEqual(errors, [])
    console.log('PASS existing Test account login, pending CLS treatment gate, print eligibility denial, READY paid balances, reload and 4 responsive widths; no mock data')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
