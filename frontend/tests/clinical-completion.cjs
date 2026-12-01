const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 30000 })
const assert = require('node:assert/strict')
const { execFileSync } = require('node:child_process')
const path = require('node:path')
const f = JSON.parse(process.env.COMPLETION_FIXTURE)
for (const key of ['encounterId', 'actorId', 'orderId', 'resultId', 'otherOrderId', 'feeInvoice', 'diagnosisConceptId']) assert.ok(Number.isSafeInteger(f[key]))
const root = `/api/doctor/encounters/${f.encounterId}`
function fixtureSql(sql) {
  return execFileSync('C:/Program Files/Microsoft SQL Server/Client SDK/ODBC/170/Tools/Binn/SQLCMD.EXE', [
    '-S', '127.0.0.1', '-d', 'SuncareClinicMigrationTest', '-E', '-C', '-b', '-h', '-1', '-W', '-Q',
    `SET QUOTED_IDENTIFIER ON; SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF; SET NOCOUNT ON; SET XACT_ABORT ON; IF DB_NAME()<>'SuncareClinicMigrationTest' THROW 51000,'Wrong test database',1; ${sql}`,
  ], { encoding: 'utf8' }).trim()
}
;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  let page
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript(token => sessionStorage.setItem('suncareAccessToken', token), f.token)
    page = await context.newPage()
    page.setDefaultTimeout(30000)
    page.setDefaultNavigationTimeout(90000)
    const errors = [], starts = [], completes = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('request', request => {
      if (request.method() === 'POST' && request.url().endsWith(`${root}/start`)) starts.push(request.postData())
      if (request.method() === 'POST' && request.url().endsWith(`${root}/complete`)) completes.push(request.postData())
    })
    const api = async (suffix, method = 'GET', data, token = f.token, key) => {
      const response = await context.request.fetch(f.url + suffix, { method,
        headers: { Authorization: `Bearer ${token}`, ...(key ? { 'Idempotency-Key': key } : {}) }, ...(data ? { data } : {}) })
      assert.equal(response.status(), 200, `${method} ${suffix}`)
      return response.json()
    }
    async function openEncounter() {
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
    }
    const dialog = () => page.getByRole('dialog', { name: 'Hoàn tất lượt khám', exact: true })
    const finish = () => dialog().getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })
    async function openCompletion() {
      await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
      await page.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
      await expect(dialog().getByText('Đang kiểm tra dữ liệu mới nhất…', { exact: true })).toHaveCount(0)
    }
    await page.goto(f.url, { waitUntil: 'domcontentloaded' })
    await openEncounter()
    if (f.type !== 'NONE') {
      const resume = page.getByRole('region', { name: 'Tiếp tục lượt khám', exact: true })
      await expect(resume.getByRole('button', { name: 'Tiếp tục khám', exact: true })).toBeDisabled()
      for (const width of [320, 375, 768, 1280]) {
        await page.setViewportSize({ width, height: 1000 })
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
        await resume.scrollIntoViewIfNeeded()
        await page.screenshot({ path: path.join(f.output, `p28d-${f.type}-resume-${width}.png`), fullPage: true })
      }
      await openCompletion()
      await expect(dialog()).toContainText('Lượt khám đang chờ CLS.')
      await expect(finish()).toBeDisabled()
      assert.equal(starts.length, 0)
      await dialog().getByRole('button', { name: 'Đóng', exact: true }).click()
      await expect(dialog()).not.toBeVisible()
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
      await page.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).click()
      const input = page.getByLabel('Nhận xét review *', { exact: true })
      await input.fill('Review đang soạn')
      await resume.getByRole('checkbox').check()
      await expect(resume.getByRole('button', { name: 'Tiếp tục khám', exact: true })).toBeDisabled()
      await page.getByRole('button', { name: 'Bỏ nhận xét đang soạn', exact: true }).click()
      let attempts = 0
      await page.route(`**${root}/start`, async route => {
        attempts++
        if (attempts === 1) await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture resume unavailable"}' })
        else if (attempts === 2) { const response = await route.fetch(); assert.equal(response.status(), 200); await route.abort('failed') }
        else await route.continue()
      })
      await resume.getByRole('button', { name: 'Tiếp tục khám', exact: true }).evaluate(button => { button.click(); button.click() })
      await expect(resume.getByRole('button', { name: 'Thử lại tiếp tục khám', exact: true })).toBeEnabled()
      assert.equal(starts.length, 1)
      await expect(page.getByRole('button', { name: 'Quay lại danh sách lượt khám', exact: true })).toBeDisabled()
      await resume.getByRole('button', { name: 'Thử lại tiếp tục khám', exact: true }).click()
      await expect(page.getByText('Chưa xác minh được trạng thái khám.', { exact: false })).toBeVisible()
      await resume.getByRole('button', { name: 'Thử lại tiếp tục khám', exact: true }).click()
      await expect(resume).toHaveCount(0)
      assert.equal(starts.length, 3)
      assert.ok(starts.every(body => body === starts[0]))
      await page.unroute(`**${root}/start`)
      // Cancel the unstarted second order as test fixture only; P29 is not implemented here.
      fixtureSql(`BEGIN TRAN; UPDATE dbo.ClinicalOrder SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='CLINICAL_DECISION' WHERE id=${f.otherOrderId}; UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=${f.actorId},cancel_reason='ORDER_CANCELLED' WHERE order_id=${f.otherOrderId}; INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,idempotency_key) SELECT CONCAT('P28DREF',pa.id),pa.payment_id,pa.id,'LINE_CANCELLED',pa.amount,'REQUESTED',SYSUTCDATETIME(),'p28d-refund-${f.otherOrderId}' FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id WHERE l.order_id=${f.otherOrderId}; COMMIT;`)
      await openCompletion()
      await expect(dialog()).toContainText('chỉ định chưa có kết quả phát hành hiện hành được review')
      await expect(dialog()).toContainText('Chưa có chẩn đoán FINAL')
      await expect(finish()).toBeDisabled()
      await dialog().getByRole('button', { name: 'Đóng', exact: true }).click()
      await expect(dialog()).not.toBeVisible()
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
      await page.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).click()
      if (f.type === 'IMAGING') {
        await page.getByRole('button', { name: 'Phóng to ảnh demo-complete.png', exact: true }).click()
        await expect(page.getByRole('dialog').getByRole('img')).toBeVisible()
        await page.getByRole('button', { name: 'Đóng ảnh phóng to', exact: true }).click()
        await expect(page.getByRole('dialog')).toHaveCount(0)
      }
      await page.getByLabel('Nhận xét review *', { exact: true }).fill('Review hoàn tất demo P28.d')
      await expect(page.getByLabel('Nhận xét review *', { exact: true })).toHaveValue('Review hoàn tất demo P28.d')
      await page.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
      await expect(page.getByRole('region', { name: 'Review đã lưu', exact: true })).toBeVisible()
      await openCompletion()
      await expect(dialog()).toContainText('được review đúng bản kết quả hiện hành')
      await expect(finish()).toBeDisabled() // FINAL and examination fee still missing.
      await api(`${root}/clinical/diagnoses`, 'POST', { diagnosisConceptId: f.diagnosisConceptId, description: 'Chẩn đoán demo P28.d', diagnosisType: 'FINAL', isPrimary: true }, f.token, `p28d-final-${f.encounterId}`)
      await api(`/api/cashier/invoices/${f.feeInvoice}/cash-payments`, 'POST', { amount: '500000' }, f.cashierToken, `p28d-paid-${f.encounterId}`)
      const draft = await api(`${root}/prescriptions`, 'POST', f.prescriptionBody, f.token, `p28d-rx-${f.encounterId}`)
      await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
      await expect(dialog()).toContainText('Còn đơn thuốc DRAFT')
      await expect(finish()).toBeDisabled()
      await api(`${root}/prescriptions/${draft.id}`, 'DELETE', { version: draft.version }, f.token, `p28d-discard-${f.encounterId}`)
      await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
      await expect(finish()).toBeEnabled()
      // A newly published version cannot reuse the old review. Synthetic successor only.
      const next = Number(fixtureSql(`INSERT dbo.ResultVersion(order_id,version_no,replaces_version_id,status,description,conclusion,correction_reason,authored_by,confirmed_by,confirmed_at,published_by,published_at) OUTPUT INSERTED.id VALUES (${f.orderId},2,${f.resultId},'PUBLISHED',N'Báo cáo fixture bản 2',N'Kết luận fixture bản 2',N'Fixture only',${f.actorId},${f.actorId},SYSUTCDATETIME(),${f.actorId},SYSUTCDATETIME());`))
      await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
      await expect(dialog()).toContainText('chỉ định chưa có kết quả phát hành hiện hành được review')
      await expect(finish()).toBeDisabled()
      await dialog().getByRole('button', { name: 'Đóng', exact: true }).click()
      await expect(dialog()).not.toBeVisible()
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
      await page.getByRole('button', { name: 'Tải lại kết quả', exact: true }).click()
      await page.getByRole('button', { name: 'Xem kết quả · phiên bản 2', exact: true }).click()
      await page.getByLabel('Nhận xét review *', { exact: true }).fill(`Review bản mới ${next}`)
      await page.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
      await expect(page.getByRole('region', { name: 'Review đã lưu', exact: true })).toBeVisible()
      await openCompletion()
    } else await openCompletion()
    await expect(finish()).toBeEnabled()
    await page.route(`**${root}/clinical-results`, route => route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture check unavailable"}' }), { times: 1 })
    await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
    await expect(dialog()).toContainText('Fixture check unavailable')
    await expect(finish()).toBeDisabled()
    await dialog().getByRole('button', { name: 'Kiểm tra lại', exact: true }).click()
    await expect(finish()).toBeEnabled()
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
      await page.screenshot({ path: path.join(f.output, `p28d-${f.type}-${width}.png`), fullPage: true })
    }
    // Real role revocation must reject even after a successful checklist load.
    fixtureSql(`DELETE dbo.AccountRole WHERE account_id=${f.actorId} AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR');`)
    await finish().click()
    await expect(dialog().getByRole('alert')).toBeVisible()
    assert.equal(completes.length, 1)
    fixtureSql(`INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ${f.actorId},id,SYSUTCDATETIME() FROM dbo.Role WHERE code='DOCTOR';`)
    await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
    await expect(finish()).toBeEnabled()
    // A real conflict keeps the screen; explicit recheck enables retry after resolution.
    fixtureSql(`UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=${f.encounterId};`)
    await finish().click()
    await expect(dialog()).toContainText('Lượt khám đang chờ CLS.')
    await expect(finish()).toBeDisabled()
    fixtureSql(`UPDATE dbo.Encounter SET status='IN_PROGRESS' WHERE id=${f.encounterId};`)
    await dialog().getByRole('button', { name: 'Kiểm tra lại điều kiện', exact: true }).click()
    await expect(finish()).toBeEnabled()
    let attempts = 0
    await page.route(`**${root}/complete`, async route => {
      attempts++
      if (attempts === 1) await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture before complete commit"}' })
      else if (attempts === 2) { const response = await route.fetch(); assert.equal(response.status(), 200); await route.abort('failed') }
      else await route.continue()
    })
    await finish().evaluate(button => { button.click(); button.click() })
    await expect(dialog().getByRole('button', { name: 'Thử lại hoàn tất', exact: true })).toBeEnabled()
    assert.equal(completes.length, 3)
    await dialog().getByRole('button', { name: 'Thử lại hoàn tất', exact: true }).click()
    await expect(dialog().getByRole('button', { name: 'Thử lại hoàn tất', exact: true })).toBeEnabled()
    await dialog().getByRole('button', { name: 'Thử lại hoàn tất', exact: true }).click()
    await expect(page.getByText('Đã hoàn tất lượt khám lúc', { exact: false })).toBeVisible()
    assert.equal(completes.length, 5)
    assert.ok(completes.every(body => body === completes[0]))
    await page.unroute(`**${root}/complete`)
    await page.reload({ waitUntil: 'domcontentloaded' })
    await openEncounter()
    await expect(page.getByRole('region', { name: 'Tiếp tục lượt khám', exact: true })).toHaveCount(0)
    await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
    await expect(page.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })).toBeDisabled()
    const foreign = await context.request.get(f.url + root, { headers: { Authorization: `Bearer ${f.otherToken}` } })
    assert.equal(foreign.status(), 404)
    assert.deepEqual(errors, [])
    console.log(`PASS ${f.type}: actual API/SQL review, resume/completion retries, role/409 checks, reload/read-only, 4 widths; ${starts.length} start / ${completes.length} completion requests`)
  } catch (error) {
    if (page) { await page.screenshot({ path: path.join(f.output, `p28d-${f.type}-failure.png`), fullPage: true }).catch(() => {}); console.error((await page.locator('body').innerText()).slice(-9000)) }
    console.error(error.message); process.exitCode = 1
  } finally { await browser.close() }
})()
