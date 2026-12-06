const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.ONSITE_WORKSPACE_FIXTURE)
for (const key of ['encounterId', 'orderId', 'invoiceId']) assert.ok(Number.isSafeInteger(f[key]))
const root = `/api/doctor/encounters/${f.encounterId}`

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  let page
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript(token => sessionStorage.setItem('suncareAccessToken', token), f.token)
    page = await context.newPage()
    page.setDefaultTimeout(20000)
    page.setDefaultNavigationTimeout(60000)
    page.on('dialog', dialog => dialog.accept())
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    async function api(suffix, method = 'GET', data, token = f.token) {
      return context.request.fetch(f.url + suffix, {
        method, headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': crypto.randomUUID() },
        ...(data ? { data } : {})
      })
    }
    async function read(suffix) {
      const response = await api(suffix)
      assert.equal(response.status(), 200)
      return response.json()
    }
    await page.goto(f.url, { waitUntil: 'domcontentloaded' })
    await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
    if (f.scenario === 'UNPAID') {
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill('R02C_NO_MATCH_' + f.encounterId)
      await expect(page.getByText('Không tìm thấy lượt khám phù hợp.', { exact: false })).toBeVisible()
    }
    await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
    await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
    await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
    const orders = page.getByRole('tabpanel', { name: 'Cận lâm sàng', exact: true })
    await expect(orders.getByText('Đang tải chỉ định', { exact: false })).toHaveCount(0)
    await expect(orders).toContainText('10 ngày')
    await expect(orders).toContainText('Hoãn không gia hạn')
    await expect(orders.getByText(/hoàn tiền|yêu cầu hoàn/i)).toHaveCount(0)
    await expect(orders.getByRole('button', { name: `Xem chi tiết ${f.orderCode}`, exact: true })).toBeVisible()
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `orders overflow ${width}`)
      await page.screenshot({ path: path.join(f.output, `r02c-${f.scenario}-orders-${width}.png`), fullPage: true })
    }

    if (f.scenario === 'UNPAID') {
      // Creation uses the real API and must create a supplement, never a second examination fee.
      const before = await read(`${root}/clinical-orders`)
      await orders.getByRole('button', { name: 'Thêm chỉ định', exact: true }).click()
      await orders.getByRole('combobox', { name: 'Dịch vụ cận lâm sàng *', exact: true }).fill(f.serviceCode)
      await orders.getByRole('listbox', { name: 'Dịch vụ CLS phù hợp', exact: true }).getByRole('option').first().click()
      await orders.getByRole('button', { name: 'Thêm dịch vụ', exact: true }).click()
      await orders.getByRole('button', { name: 'Lập chỉ định (1)', exact: true }).click()
      await expect(orders).toContainText('Đã lập 1 chỉ định')
      const created = (await read(`${root}/clinical-orders`)).find(item => !before.some(old => old.id === item.id))
      assert.ok(created)
      assert.equal(created.paymentStatus, 'NOT_DUE')
      assert.equal(created.fullyPaidAt, null)
      assert.notEqual(created.invoiceId, f.invoiceId)

      await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
      const supplement = page.getByRole('tabpanel', { name: 'Viện phí', exact: true }).getByRole('row').filter({ has: page.getByRole('button', { name: 'Phát hành hóa đơn', exact: true }) })
      await supplement.getByRole('checkbox').check()
      await supplement.getByRole('button', { name: 'Phát hành hóa đơn', exact: true }).click()
      await expect(supplement).toHaveCount(0)
      assert.equal((await read(`${root}/invoices`)).find(item => item.id === created.invoiceId).status, 'ISSUED')
      const printedInvoice = page.getByRole('dialog', { name: 'Chi tiết hóa đơn', exact: true })
      await expect(printedInvoice).toContainText(new Intl.NumberFormat('vi-VN').format(BigInt(created.amount)))
      await printedInvoice.getByRole('button', { name: 'Đóng chi tiết hóa đơn', exact: true }).click()
      await expect(printedInvoice).toHaveCount(0)
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()

      const resource = `${root}/clinical-orders/${created.id}`
      const original = await read(`${root}/invoices/${f.invoiceId}/print-detail`)
      const dialog = page.getByRole('dialog', { name: /^(Hủy chỉ định CLS|Thông tin hủy chỉ định CLS)$/ })
      let failRead = true
      await page.route(`**${resource}/cancellation`, async route => {
        if (failRead) await route.abort('failed')
        else await route.continue()
      })
      await orders.getByRole('button', { name: `Hủy chỉ định ${created.code}`, exact: true }).click()
      await expect(dialog).toContainText('Chưa xác minh lại dữ liệu hiện tại')
      await expect(dialog.getByRole('button', { name: 'Xác nhận hủy chỉ định', exact: true })).toHaveCount(0)
      failRead = false
      await dialog.getByRole('button', { name: 'Kiểm tra trạng thái', exact: true }).click()
      await expect(dialog.getByLabel('Ghi chú lý do *', { exact: true })).toBeVisible()
      for (const width of [320, 375, 768, 1280]) {
        await page.setViewportSize({ width, height: 1000 })
        assert.ok(await dialog.evaluate(element => element.scrollWidth <= element.clientWidth + 1), `dialog overflow ${width}`)
        await page.screenshot({ path: path.join(f.output, `r02c-cancellation-dialog-${width}.png`), fullPage: true })
      }
      await dialog.getByLabel('Ghi chú lý do *', { exact: true }).fill('Hủy CLS chưa thu tiền trong kiểm thử R02.c')
      await dialog.getByRole('checkbox').check()
      let first = true
      const commands = []
      // Network fault only. Both business state and success responses still come from the actual API.
      await page.route(`**${resource}/cancel`, async route => {
        commands.push({ body: route.request().postData(), key: route.request().headers()['idempotency-key'] })
        if (first) { first = false; await route.abort('failed') }
        else await route.continue()
      })
      await dialog.getByRole('button', { name: 'Xác nhận hủy chỉ định', exact: true }).click()
      await expect(dialog).toContainText('Chưa xác minh được kết quả gửi')
      await expect(dialog.getByRole('button', { name: 'Đóng', exact: true })).toBeDisabled()
      await dialog.getByRole('button', { name: 'Thử lại yêu cầu hủy', exact: true }).click()
      await expect(dialog).toContainText('Chỉ định đã được hủy trên máy chủ')
      assert.equal(commands.length, 2)
      assert.deepEqual(commands[0], commands[1])
      const cancelled = await read(`${resource}/cancellation`)
      assert.equal(cancelled.status, 'CANCELLED')
      assert.equal(Object.hasOwn(cancelled, 'refundRequests'), false)
      await dialog.getByRole('button', { name: 'Đóng', exact: true }).click()
      await expect(orders.getByRole('button', { name: `Xem thông tin hủy ${created.code}`, exact: true })).toBeEnabled()
      assert.deepEqual(await read(`${root}/invoices/${f.invoiceId}/print-detail`), original)
      await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
      const invoices = page.getByRole('tabpanel', { name: 'Viện phí', exact: true })
      const documents = await read(`${root}/invoices`)
      assert.equal(documents.flatMap(item => item.lines).filter(line => line.lineType === 'EXAMINATION' && line.status === 'ACTIVE').length, 1)
      await expect(invoices.getByRole('button', { name: 'Lập hóa đơn phí khám', exact: true })).toHaveCount(0)
    } else {
      await expect(orders.getByRole('button', { name: `Hủy chỉ định ${f.orderCode}`, exact: true })).toHaveCount(0)
      const detail = await read(`${root}/clinical-orders/${f.orderId}/cancellation`)
      assert.equal(Object.hasOwn(detail, 'refundRequests'), false)
      if (f.scenario !== 'EXPIRED') {
        const row = orders.getByRole('row').filter({ has: page.getByRole('button', { name: `Xem chi tiết ${f.orderCode}`, exact: true }) })
        await expect(row).toContainText(f.scenario === 'PARTIAL' ? 'Thanh toán một phần' : 'Đã thanh toán')
        const response = await api(`${root}/clinical-orders/${f.orderId}/cancel`, 'POST', { version: detail.version, reason: 'CLINICAL_DECISION', note: 'Forbidden cancellation test' })
        assert.equal(response.status(), 409)
        assert.equal((await response.json()).code, 'CLINICAL_ORDER_ALREADY_PAID')
        const foreign = await api(`${root}/clinical-orders/${f.orderId}/cancellation`, 'GET', undefined, f.otherToken)
        assert.ok([403, 404].includes(foreign.status()))
      } else {
        await expect(orders.getByText('Đã hủy do hết hạn', { exact: true })).toHaveCount(2)
        await orders.getByRole('button', { name: `Xem thông tin hủy ${f.orderCode}`, exact: true }).click()
        const dialog = page.getByRole('dialog', { name: 'Thông tin hủy chỉ định CLS', exact: true })
        await expect(dialog).toContainText('Dòng hóa đơn và lịch sử thanh toán được giữ nguyên')
        await expect(dialog.getByText(/hoàn tiền|yêu cầu hoàn/i)).toHaveCount(0)
        await dialog.getByRole('button', { name: 'Đóng', exact: true }).click()
        await expect(orders).toContainText('450.000')
      }
      await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
      const invoices = page.getByRole('tabpanel', { name: 'Viện phí', exact: true })
      await expect(invoices.getByRole('region', { name: 'Danh sách hóa đơn viện phí', exact: true })).toBeVisible()
      await expect(invoices).toContainText('450.000')
      if (f.scenario === 'EXPIRED') {
        const documents = await read(`${root}/invoices`)
        assert.equal(documents.find(item => item.id === f.invoiceId).lines.every(line => line.status === 'ACTIVE'), true)
        await page.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
        const dialog = page.getByRole('dialog', { name: 'Hoàn tất lượt khám', exact: true })
        await expect(dialog.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })).toBeEnabled()
        await expect(dialog.getByText(/hoàn tiền|yêu cầu hoàn/i)).toHaveCount(0)
        await dialog.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
        await expect(dialog).toHaveCount(0)
        assert.equal((await read(root)).encounter.status, 'COMPLETED')
      }
    }
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `overflow ${width}`)
      await page.screenshot({ path: path.join(f.output, `r02c-${f.scenario}-${width}.png`), fullPage: true })
    }
    assert.deepEqual(errors, [])
    console.log(`PASS R02.c ${f.scenario}: real API, SQL fixture, responsive 320/375/768/1280, no page errors`)
  } catch (error) {
    if (page) await page.screenshot({ path: path.join(f.output, `r02c-${f.scenario}-failure.png`), fullPage: true }).catch(() => {})
    console.error(error)
    process.exitCode = 1
  } finally { await browser.close() }
})()
