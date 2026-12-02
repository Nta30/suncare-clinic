// Run through LabResultBrowserIT against the isolated SQL Server test database.
const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const assert = require('node:assert/strict')
const path = require('node:path')
const fixture = JSON.parse(process.env.LAB_FIXTURE)
expect.configure({ timeout: 15000 })

async function run() {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript((token) => sessionStorage.setItem('suncareAccessToken', token), fixture.token)
    const page = await context.newPage()
    const pageErrors = []
    const puts = []
    page.on('pageerror', (error) => pageErrors.push(error.message))
    page.on('request', (request) => { if (request.method() === 'PUT' && request.url().endsWith('/result/draft')) puts.push(request) })
    await page.goto(fixture.url)
    let releaseConfiguration
    const configurationGate = new Promise((resolve) => { releaseConfiguration = resolve })
    await page.route('**/result-config?*', async (route) => {
      await configurationGate
      await route.continue()
    }, { times: 1 })
    await page.getByRole('button', { name: 'Tiếp tục thực hiện', exact: true }).click()
    await expect(page.getByRole('status').filter({ hasText: 'Đang tải cấu hình' })).toBeVisible()
    releaseConfiguration()
    await expect(page.getByRole('heading', { name: 'Thực hiện dịch vụ CLS', exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Phát hành kết quả', exact: true })).toHaveCount(0)
    const description = page.getByLabel(fixture.type === 'LAB' ? 'Nhận xét / báo cáo văn bản' : 'Mô tả', { exact: true })
    const conclusion = page.getByLabel(fixture.type === 'LAB' ? 'Kết luận (nếu có)' : 'Kết luận', { exact: true })
    if (fixture.type === 'LAB') {
      const numeric = page.getByRole('textbox', { name: 'Fixture N (N)', exact: true })
      const text = page.getByRole('textbox', { name: 'Fixture T (T)', exact: true })
      await expect(numeric).toHaveAttribute('inputmode', 'decimal')
      await expect(text).toHaveAttribute('inputmode', 'text')
      await expect(page.getByText('Fixture OFF', { exact: true })).toHaveCount(0)
      await numeric.fill('1.1234567')
      await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click()
      await expect(numeric).toHaveAttribute('aria-invalid', 'true')
      assert.equal(puts.length, 0)
      await numeric.fill('999999999999.123456')
      await text.fill('Âm tính')
      await description.fill('Báo cáo kiểm thử giả')
    } else {
      await expect(page.getByRole('region', { name: 'Chỉ số kết quả CLS' })).toHaveCount(0)
      await page.getByRole('button', { name: 'Tiếp tục', exact: true }).click()
      await expect(conclusion).toHaveAttribute('aria-invalid', 'true')
      assert.equal(puts.length, 0)
      await description.fill('Mô tả hình ảnh kiểm thử giả')
      await conclusion.fill('Kết luận kiểm thử giả')
    }
    const draftRoute = '**/api/lab/orders/*/result/draft'
    // Real server commits, but the browser loses the response. Retry must reuse the key.
    await page.route(draftRoute, async (route) => { await route.fetch(); await route.abort('failed') })
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Không nhận được phản hồi')
    await expect(description).not.toHaveValue('')
    await page.unroute(draftRoute)
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click()
    await expect(page.getByRole('status').filter({ hasText: 'Đã lưu nháp kết quả' })).toBeVisible()
    assert.equal(puts[0].headers()['idempotency-key'], puts[1].headers()['idempotency-key'])
    if (fixture.type === 'LAB') assert.equal(puts[1].postDataJSON().values[0].numericValue, '999999999999.123456')
    await page.reload()
    await page.getByRole('button', { name: 'Tiếp tục thực hiện', exact: true }).click()
    await expect(description).not.toHaveValue('')
    if (fixture.type === 'LAB') {
      await expect(page.getByRole('textbox', { name: 'Fixture N (N)', exact: true })).toHaveValue('999999999999.123456')
      await expect(page.getByRole('textbox', { name: 'Fixture T (T)', exact: true })).toHaveValue('Âm tính')
      await expect(page.getByText('Chưa cấu hình', { exact: true })).toHaveCount(2)
      await expect(page.getByText('Chưa đánh giá', { exact: true })).toHaveCount(2)
    }
    // A second real writer changes the rowversion before this screen saves.
    const api = `${fixture.url}/api/lab/orders/${fixture.orderId}`
    const headers = { Authorization: `Bearer ${fixture.token}` }
    const current = await (await context.request.get(`${api}/result?roomId=${fixture.roomId}`, { headers })).json()
    const saved = current.result
    const peer = await context.request.put(`${api}/result/draft`, {
      headers: { ...headers, 'Idempotency-Key': `browser-peer-${fixture.orderId}` },
      data: { roomId: fixture.roomId, orderVersion: current.orderVersion, version: saved.version, description: 'Bản lưu từ phiên khác', conclusion: saved.conclusion,
        values: saved.values.map((value) => ({ analyteId: value.analyteId, numericValue: value.numericValue === null ? null : '999999999999.123456', textValue: value.textValue })) }
    })
    assert.equal(peer.status(), 200)
    await description.fill('Nội dung chưa lưu cần được giữ')
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('đã thay đổi')
    await expect(description).toHaveValue('Nội dung chưa lưu cần được giữ')
    page.once('dialog', (dialog) => dialog.accept())
    await page.getByRole('button', { name: 'Tải lại kết quả', exact: true }).click()
    await expect(description).toHaveValue('Bản lưu từ phiên khác')
    // Back guards dirty data without discarding it after cancel.
    await description.fill('Bản nháp sau xung đột')
    page.once('dialog', (dialog) => dialog.dismiss())
    await page.getByRole('button', { name: 'Quay lại', exact: true }).click()
    await expect(description).toHaveValue('Bản nháp sau xung đột')
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      await page.evaluate(() => window.scrollTo(0, 0))
      assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `page overflow at ${width}`)
      await page.screenshot({ path: path.join(fixture.output, `p27d-${fixture.type}-${width}.png`), fullPage: true })
    }
    await page.getByRole('button', { name: 'Tiếp tục', exact: true }).click()
    await expect(page.getByRole('heading', { name: 'Xác nhận kết quả cận lâm sàng', exact: true })).toBeVisible()
    await expect(page.getByRole('textbox')).toHaveCount(0)
    await expect(page.locator('[aria-current=step]')).toContainText('Kiểm tra')
    await page.getByRole('button', { name: 'Quay lại bước 2', exact: true }).click()
    await expect(description).not.toHaveAttribute('readonly', '')
    // Load failures expose retry without a fake empty editor.
    await page.getByRole('button', { name: 'Hàng chờ tiếp nhận', exact: true }).click()
    await page.route('**/result-config?*', (route) => route.abort('failed'))
    await page.getByRole('button', { name: 'Tiếp tục thực hiện', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Không nhận được phản hồi')
    await page.unroute('**/result-config?*')
    await page.getByRole('button', { name: 'Thử tải lại', exact: true }).click()
    await expect(description).toHaveValue('Bản nháp sau xung đột')
    if (fixture.type === 'LAB') {
      await page.getByRole('button', { name: 'Hàng chờ tiếp nhận', exact: true }).click()
      await page.getByRole('button', { name: 'Tiếp nhận', exact: true }).click()
      await page.getByRole('checkbox').check()
      await page.getByRole('button', { name: 'Xác nhận tiếp nhận', exact: true }).click()
      await page.getByRole('button', { name: 'Bắt đầu thực hiện', exact: true }).click()
      await expect(page.getByRole('heading', { name: 'Thực hiện dịch vụ CLS', exact: true })).toBeVisible()
      await expect(page.getByRole('textbox', { name: 'Fixture N (N)', exact: true })).toHaveValue('')
    }
    assert.deepEqual(pageErrors, [])
    console.log(`PASS ${fixture.type}: real draft save/reload/decimal precision/lost response retry/rowversion conflict/guard/review/load failure; 4 responsive widths; no publish/page errors`)
  } finally { await browser.close() }
}
run().catch((error) => { console.error(error); process.exitCode = 1 })
