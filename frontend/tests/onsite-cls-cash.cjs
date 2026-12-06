const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 20000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.CLS_CASH_FIXTURE)
const root = `/api/doctor/encounters/${f.encounterId}`

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const errors = []
    async function session(token) {
      const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
      await context.addInitScript(value => sessionStorage.setItem('suncareAccessToken', value), token)
      const page = await context.newPage()
      page.setDefaultTimeout(20000)
      page.setDefaultNavigationTimeout(60000)
      page.on('pageerror', error => errors.push(error.message))
      await page.goto(f.url, { waitUntil: 'domcontentloaded' })
      return { context, page }
    }
    const doctor = await session(f.doctorToken)
    const page = doctor.page
    async function request(url, token = f.doctorToken, method = 'GET', data, key) {
      return doctor.context.request.fetch(f.url + url, { method, headers: { Authorization: `Bearer ${token}`, ...(key ? { 'Idempotency-Key': key } : {}) }, ...(data ? { data } : {}) })
    }
    async function read(url, token) { const response = await request(url, token); assert.equal(response.status(), 200); return response.json() }
    const original = (await read(root + `/invoices/${f.feeInvoice}/print-detail`)).invoice
    await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
    await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
    await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
    await page.getByRole('button', { name: '+ Thêm chỉ định CLS', exact: true }).click()
    const orders = page.getByRole('tabpanel', { name: 'Cận lâm sàng', exact: true })
    await orders.getByRole('button', { name: 'Thêm chỉ định', exact: true }).click()
    await orders.getByRole('combobox', { name: 'Dịch vụ cận lâm sàng *', exact: true }).fill(f.serviceCode)
    await orders.getByRole('listbox', { name: 'Dịch vụ CLS phù hợp', exact: true }).getByRole('option').first().click()
    await orders.getByRole('button', { name: 'Thêm dịch vụ', exact: true }).click()
    await orders.getByRole('button', { name: 'Lập chỉ định (1)', exact: true }).click()
    await expect(orders).toContainText('Đã lập 1 chỉ định')
    const createdOrders = await read(root + '/clinical-orders')
    assert.equal(createdOrders.length, 1)
    const order = createdOrders[0]
    assert.equal(order.status, 'PENDING_PAYMENT')
    assert.equal(order.paymentStatus, 'NOT_DUE')
    assert.equal(order.fullyPaidAt, null)
    assert.equal(order.expiresAt, null)
    assert.equal(order.validityDays, null)
    assert.equal(order.amount, '150000')
    assert.notEqual(order.invoiceId, f.feeInvoice)
    await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
    const supplement = page.getByRole('tabpanel', { name: 'Viện phí', exact: true }).getByRole('row').filter({ has: page.getByRole('button', { name: 'Phát hành hóa đơn', exact: true }) })
    await supplement.getByRole('checkbox').check()
    const issuedResponse = page.waitForResponse(response => response.url().endsWith(`/invoices/${order.invoiceId}/issue`) && response.request().method() === 'POST')
    await supplement.getByRole('button', { name: 'Phát hành hóa đơn', exact: true }).click()
    assert.equal((await issuedResponse).status(), 200)
    const printDialog = page.getByRole('dialog', { name: 'Chi tiết hóa đơn', exact: true })
    await expect(printDialog).toContainText('150.000')
    await printDialog.getByRole('button', { name: 'Đóng', exact: true }).click()
    const invoice = (await read(root + `/invoices/${order.invoiceId}/print-detail`)).invoice
    assert.equal(invoice.lines.length, 1)
    assert.equal(invoice.lines[0].lineType, 'CLS')
    assert.equal(invoice.totalAmount, 150000)
    const unpaid = (await read(root + '/clinical-orders'))[0]
    assert.equal(unpaid.paymentStatus, 'UNPAID')
    assert.equal(unpaid.fullyPaidAt, null)
    assert.equal(unpaid.expiresAt, null)
    const cancellation = await read(root + `/clinical-orders/${order.id}/cancellation`)
    const accept = await request(`/api/lab/orders/${order.id}/accept`, f.cashierToken, 'POST', { roomId: f.roomId, version: cancellation.version, patientPresent: true }, crypto.randomUUID())
    assert.equal(accept.status(), 409)
    assert.equal((await accept.json()).code, 'LAB_PAYMENT_REQUIRED')
    const cashier = await session(f.cashierToken)
    await cashier.page.getByRole('button', { name: 'Thu phí', exact: true }).click()
    await cashier.page.getByLabel('Tìm hóa đơn hoặc người bệnh', { exact: true }).fill(invoice.code)
    await cashier.page.getByRole('button', { name: 'Tìm', exact: true }).click()
    await cashier.page.getByRole('button', { name: `Thu tiền ${invoice.code}`, exact: true }).click()
    await cashier.page.getByRole('button', { name: 'Xác nhận đã thu tiền', exact: true }).click()
    const paidResponse = cashier.page.waitForResponse(response => response.url().endsWith(`/invoices/${order.invoiceId}/cash-payments`) && response.request().method() === 'POST')
    await cashier.page.getByRole('dialog', { name: 'Xác nhận đã nhận tiền mặt', exact: true }).getByRole('button', { name: 'Xác nhận', exact: true }).click()
    const paidHttp = await paidResponse
    assert.equal(paidHttp.status(), 200)
    const payment = await paidHttp.json()
    assert.equal(payment.amount, 150000)
    assert.equal(payment.allocations.length, 1)
    assert.equal(payment.allocations[0].invoiceLineId, order.invoiceLineId || invoice.lines[0].id)
    const ready = (await read(root + '/clinical-orders'))[0]
    assert.equal(ready.status, 'READY')
    assert.equal(ready.paymentStatus, 'PAID')
    assert.equal(ready.paidAmount, '150000')
    assert.equal(ready.outstandingAmount, '0')
    assert.equal(ready.validityDays, 10)
    assert.equal(Date.parse(ready.expiresAt) - Date.parse(ready.fullyPaidAt), 10 * 24 * 60 * 60 * 1000)
    assert.deepEqual((await read(root + `/invoices/${f.feeInvoice}/print-detail`)).invoice, original)
    assert.deepEqual((await read(root + `/invoices/${order.invoiceId}/print-detail`)).invoice, invoice)
    await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
    // Reload from the actual endpoint rather than synthesizing READY in the browser.
    await page.reload()
    await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
    await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
    await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
    await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
    await expect(orders).toContainText('10 ngày')
    await expect(orders).toContainText('Hoãn không gia hạn')
    await expect(orders.getByRole('button', { name: `Hủy chỉ định ${order.code}`, exact: true })).toHaveCount(0)
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `overflow ${width}`)
      await page.screenshot({ path: path.join(f.output, `r08webc-ready-${width}.png`), fullPage: true })
    }
    assert.deepEqual(errors, [])
    console.log('PASS real Web/API/SQL CLS supplement -> CASH -> READY/10 days; unpaid LAB blocked; original fee/invoices unchanged; no provider')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
