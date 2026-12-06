const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 20000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.CASH_COMPLETION_FIXTURE)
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
    async function read(url) {
      const response = await request(url)
      assert.equal(response.status(), 200)
      return response.json()
    }
    async function openEncounter() {
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
    }
    const completion = () => page.getByRole('dialog', { name: 'Hoàn tất lượt khám', exact: true })
    async function openCompletion() {
      await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
      await page.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
      await expect(completion().getByText('Đang kiểm tra dữ liệu mới nhất…', { exact: true })).toHaveCount(0)
    }
    await openEncounter()
    await openCompletion()
    await expect(completion()).toContainText('Chưa có chẩn đoán FINAL')
    await expect(completion().getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })).toBeDisabled()
    const missingFinal = await request(root + '/complete', f.doctorToken, 'POST', { completionConfirmed: true })
    assert.equal(missingFinal.status(), 409)
    assert.equal((await missingFinal.json()).code, 'FINAL_DIAGNOSIS_REQUIRED')
    await completion().getByRole('button', { name: 'Đóng', exact: true }).click()
    await page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true }).click()
    const diagnosis = page.getByRole('region', { name: 'Chẩn đoán xác định', exact: true })
    await diagnosis.getByLabel('Tìm mã hoặc tên bệnh', { exact: true }).fill(f.diagnosisCode)
    await diagnosis.getByRole('button').filter({ hasText: 'Chọn chẩn đoán này' }).click()
    await diagnosis.getByLabel('Chẩn đoán chính', { exact: true }).check()
    const savedResponse = page.waitForResponse(response => response.url().endsWith(root + '/clinical/diagnoses') && response.request().method() === 'POST')
    await diagnosis.getByRole('button', { name: 'Thêm chẩn đoán', exact: true }).click()
    assert.equal((await savedResponse).status(), 200)
    await expect.poll(async () => (await read(root + '/clinical')).diagnoses.some(item => item.diagnosisType === 'FINAL')).toBe(true)
    await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
    const invoices = page.getByRole('tabpanel', { name: 'Viện phí', exact: true })
    const draftResponse = page.waitForResponse(response => response.url().endsWith(root + '/invoices') && response.request().method() === 'POST')
    await invoices.getByRole('button', { name: 'Lập hóa đơn phí khám', exact: true }).click()
    const draftHttp = await draftResponse
    assert.equal(draftHttp.status(), 200)
    const draft = await draftHttp.json()
    await invoices.getByRole('checkbox').check()
    const issueResponse = page.waitForResponse(response => response.url().endsWith(`/invoices/${draft.id}/issue`) && response.request().method() === 'POST')
    await invoices.getByRole('button', { name: 'Phát hành hóa đơn', exact: true }).click()
    assert.equal((await issueResponse).status(), 200)
    const printDialog = page.getByRole('dialog', { name: 'Chi tiết hóa đơn', exact: true })
    await expect(printDialog).toContainText(draft.code)
    await printDialog.getByRole('button', { name: 'Đóng', exact: true }).click()
    const original = (await read(root + `/invoices/${draft.id}/print-detail`)).invoice
    await openCompletion()
    await expect(completion()).toContainText('chưa thanh toán đủ')
    await expect(completion().getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })).toBeDisabled()
    const outstanding = await request(root + '/complete', f.doctorToken, 'POST', { completionConfirmed: true })
    assert.equal(outstanding.status(), 409)
    assert.equal((await outstanding.json()).code, 'ENCOUNTER_OUTSTANDING')
    await completion().getByRole('button', { name: 'Đóng', exact: true }).click()
    const cashUrl = `/api/cashier/invoices/${draft.id}/cash-payments`
    assert.equal((await request(cashUrl, f.doctorToken, 'POST', { amount: 500000 }, crypto.randomUUID())).status(), 403)
    const cashier = await session(f.cashierToken)
    await cashier.page.getByRole('button', { name: 'Thu phí', exact: true }).click()
    await cashier.page.getByLabel('Tìm hóa đơn hoặc người bệnh', { exact: true }).fill(draft.code)
    await cashier.page.getByRole('button', { name: 'Tìm', exact: true }).click()
    await cashier.page.getByRole('button', { name: `Thu tiền ${draft.code}`, exact: true }).click()
    let first = true
    let committed
    const keys = []
    await cashier.page.route(`**${cashUrl}`, async route => {
      keys.push(route.request().headers()['idempotency-key'])
      if (first) {
        first = false
        const response = await route.fetch()
        assert.equal(response.status(), 200)
        committed = await response.json()
        await route.abort('failed')
      } else await route.continue()
    })
    await cashier.page.getByRole('button', { name: 'Xác nhận đã thu tiền', exact: true }).click()
    await cashier.page.getByRole('dialog', { name: 'Xác nhận đã nhận tiền mặt', exact: true }).getByRole('button', { name: 'Xác nhận', exact: true }).click()
    await expect(cashier.page.getByRole('button', { name: 'Thử lại khoản thu', exact: true })).toBeEnabled()
    const replayResponse = cashier.page.waitForResponse(response => response.url().endsWith(cashUrl) && response.request().method() === 'POST')
    await cashier.page.getByRole('button', { name: 'Thử lại khoản thu', exact: true }).click()
    const replayHttp = await replayResponse
    assert.equal(replayHttp.status(), 200)
    const replay = await replayHttp.json()
    assert.equal(replay.replayed, true)
    assert.ok(Number.isSafeInteger(committed.id))
    assert.equal(replay.id, committed.id)
    assert.equal(replay.amount, 500000)
    assert.equal(replay.allocations.length, 1)
    assert.equal(keys.length, 2)
    assert.ok(keys[0] && keys[0] === keys[1])
    await expect(cashier.page.getByText('Đã lấy lại khoản thu đã ghi nhận', { exact: false })).toBeVisible()
    await expect(cashier.page.getByRole('region', { name: 'Chi tiết thanh toán', exact: true })).toContainText('Đã thanh toán')
    assert.deepEqual((await read(root + `/invoices/${draft.id}/print-detail`)).invoice, original)
    assert.equal((await request(root + '/complete', f.patientToken, 'POST', { completionConfirmed: true })).status(), 403)
    await page.reload()
    await openEncounter()
    await openCompletion()
    await expect(completion()).toContainText('Không có chỉ định CLS.')
    await expect(completion()).toContainText('Không kê đơn thuốc.')
    const finish = completion().getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })
    await expect(finish).toBeEnabled()
    const completeResponse = page.waitForResponse(response => response.url().endsWith(root + '/complete') && response.request().method() === 'POST')
    await finish.click()
    const completedHttp = await completeResponse
    assert.equal(completedHttp.status(), 200)
    const completed = await completedHttp.json()
    assert.equal(completed.status, 'COMPLETED')
    await expect(page.getByText('Đã hoàn tất lượt khám lúc', { exact: false })).toBeVisible()
    const completeReplay = await request(root + '/complete', f.doctorToken, 'POST', { completionConfirmed: true })
    assert.equal(completeReplay.status(), 200)
    const replayedCompletion = await completeReplay.json()
    assert.equal(replayedCompletion.replayed, true)
    assert.equal(replayedCompletion.completedAt, completed.completedAt)
    assert.deepEqual((await read(root + `/invoices/${draft.id}/print-detail`)).invoice, original)
    for (const [name, screen] of [['cashier', cashier.page], ['doctor', page]]) {
      for (const width of [320, 375, 768, 1280]) {
        await screen.setViewportSize({ width, height: 1000 })
        assert.ok(await screen.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `${name} overflow ${width}`)
        await screen.screenshot({ path: path.join(f.output, `r08webb-${name}-${width}.png`), fullPage: true })
      }
    }
    assert.deepEqual(errors, [])
    console.log('PASS real Web/API/SQL FINAL -> invoice -> CASH lost-response replay -> complete; guards/permissions/immutable invoice; no CLS/provider')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
