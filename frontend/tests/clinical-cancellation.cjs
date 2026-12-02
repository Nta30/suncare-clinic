const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 30000 })
const assert = require('node:assert/strict')
const { execFileSync } = require('node:child_process')
const path = require('node:path')
const f = JSON.parse(process.env.CANCELLATION_FIXTURE)
for (const key of ['encounterId', 'orderId', 'otherOrderId', 'actorId', 'roomId']) assert.ok(Number.isSafeInteger(f[key]))
const root = `/api/doctor/encounters/${f.encounterId}`
const resource = `${root}/clinical-orders/${f.orderId}`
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
    page.on('dialog', dialog => dialog.accept())
    const errors = [], commands = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('request', request => { if (request.method() === 'POST' && request.url().endsWith(`${resource}/cancel`)) commands.push({ body: request.postData(), key: request.headers()['idempotency-key'] }) })
    const api = async (suffix, method = 'GET', data, token = f.token) => {
      const response = await context.request.fetch(f.url + suffix, { method, headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': crypto.randomUUID() }, ...(data ? { data } : {}) })
      assert.equal(response.status(), 200, `${method} ${suffix}`)
      return response.json()
    }
    async function openEncounter() {
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
    }
    const dialog = () => page.getByRole('dialog', { name: /Hủy chỉ định CLS|Thông tin hủy chỉ định CLS/ })
    const submit = () => dialog().getByRole('button', { name: 'Xác nhận hủy chỉ định', exact: true })
    const close = async () => { await dialog().getByRole('button', { name: 'Đóng', exact: true }).click(); await expect(dialog()).toHaveCount(0) }
    await page.goto(f.url, { waitUntil: 'domcontentloaded' })
    await openEncounter()
    let readFailure = true
    await page.route(`**${resource}/cancellation`, async route => {
      if (readFailure) { readFailure = false; await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture load unavailable"}' }) }
      else await route.continue()
    })
    await page.getByRole('button', { name: `Hủy chỉ định ${f.orderCode}`, exact: true }).click()
    await expect(dialog()).toContainText('Fixture load unavailable')
    await expect(submit()).toHaveCount(0)
    await dialog().getByRole('button', { name: 'Kiểm tra trạng thái', exact: true }).click()
    await expect(submit()).toBeDisabled()
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
      assert.ok(await dialog().evaluate(element => element.scrollWidth <= element.clientWidth + 1))
      await page.screenshot({ path: path.join(f.output, `p29c-${f.paid}-${width}.png`), fullPage: true })
    }
    const note = dialog().getByLabel('Ghi chú lý do *', { exact: true })
    await note.fill('   ')
    await dialog().getByRole('checkbox').check()
    await expect(submit()).toBeDisabled()
    await note.fill('Lý do hủy CLS giả lập để kiểm thử P29.c')
    if (f.paid) {
      await dialog().getByLabel('Lý do hủy *', { exact: true }).selectOption('PATIENT_REQUEST')
      fixtureSql(`UPDATE dbo.ClinicalOrder SET updated_at=SYSUTCDATETIME() WHERE id=${f.orderId}`)
      await submit().click()
      await expect(dialog()).toContainText('Chỉ định đã thay đổi.')
      await expect(dialog().getByRole('checkbox')).not.toBeChecked()
      await expect(note).toHaveValue('Lý do hủy CLS giả lập để kiểm thử P29.c')
      await dialog().getByRole('checkbox').check()
      let attempts = 0, blockRead = false
      await page.unroute(`**${resource}/cancellation`)
      await page.route(`**${resource}/cancellation`, async route => {
        if (blockRead) await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture verify unavailable"}' })
        else await route.continue()
      })
      await page.route(`**${resource}/cancel`, async route => {
        attempts++
        if (attempts === 1) await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture cancel unavailable"}' })
        else if (attempts === 2) { const response = await route.fetch(); assert.equal(response.status(), 200); blockRead = true; await route.abort('failed') }
        else { blockRead = false; await route.continue() }
      })
      await submit().click()
      await expect(dialog()).toContainText('Chưa xác minh được kết quả gửi.')
      await expect(dialog().getByRole('button', { name: 'Đóng', exact: true })).toBeDisabled()
      await expect(page.getByRole('tab', { name: 'Viện phí', exact: true })).toBeDisabled()
      await expect(page.getByRole('button', { name: 'Quay lại danh sách lượt khám', exact: true })).toBeDisabled()
      await expect(note).toBeDisabled()
      await page.keyboard.press('Escape')
      await expect(dialog()).toBeVisible()
      await dialog().getByRole('button', { name: 'Thử lại yêu cầu hủy', exact: true }).click()
      await expect(dialog()).toContainText('Fixture verify unavailable')
      assert.equal((await api(`${resource}/cancellation`)).status, 'CANCELLED')
      await dialog().getByRole('button', { name: 'Thử lại yêu cầu hủy', exact: true }).click()
      await expect(dialog()).toContainText('Chỉ định đã được hủy trên máy chủ.')
      assert.equal(commands.length, 4)
      assert.deepEqual(commands[1], commands[2]); assert.deepEqual(commands[2], commands[3])
      await expect(dialog()).toContainText('Đã tạo yêu cầu hoàn')
      await expect(dialog()).toContainText('150.000')
    } else {
      fixtureSql(`DELETE dbo.AccountRole WHERE account_id=${f.actorId} AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR')`)
      await submit().click()
      await expect(dialog().getByRole('button', { name: 'Đóng', exact: true })).toBeEnabled()
      await expect(submit()).toHaveCount(0)
      assert.equal(fixtureSql(`SELECT status FROM dbo.ClinicalOrder WHERE id=${f.orderId}`), 'PENDING_PAYMENT')
      fixtureSql(`INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ${f.actorId},id,SYSUTCDATETIME() FROM dbo.Role WHERE code='DOCTOR'`)
      await close()
      await page.getByRole('button', { name: `Hủy chỉ định ${f.orderCode}`, exact: true }).click()
      await expect(dialog().getByLabel('Ghi chú lý do *', { exact: true })).toBeVisible()
      await dialog().getByLabel('Ghi chú lý do *', { exact: true }).fill('Hủy chỉ định chưa thu tiền theo chuyên môn')
      await dialog().getByRole('checkbox').check()
      await submit().click()
      await expect(dialog()).toContainText('Không có yêu cầu hoàn tiền cho chỉ định này.')
    }
    await close()
    await expect(page.getByRole('button', { name: `Xem thông tin hủy ${f.orderCode}`, exact: true })).toBeEnabled()
    await page.reload({ waitUntil: 'domcontentloaded' })
    await openEncounter()
    await page.getByRole('button', { name: `Xem thông tin hủy ${f.orderCode}`, exact: true }).click()
    await expect(dialog()).toContainText(f.paid ? 'Bệnh nhân yêu cầu' : 'Quyết định chuyên môn')
    await expect(submit()).toHaveCount(0)
    await close()
    // Race with an actual P25 accept command after the doctor loaded the cancellation form.
    if (f.paid) {
      await page.getByRole('button', { name: `Hủy chỉ định ${f.otherCode}`, exact: true }).click()
      await dialog().getByLabel('Ghi chú lý do *', { exact: true }).fill('Kiểm thử tranh chấp với tiếp nhận Lab')
      await dialog().getByRole('checkbox').check()
      const labOrder = await api(`/api/lab/orders/${f.otherOrderId}?roomId=${f.roomId}`)
      await api(`/api/lab/orders/${f.otherOrderId}/accept`, 'POST', { roomId: f.roomId, version: labOrder.version, patientPresent: true })
      await submit().click()
      await expect(dialog()).toContainText('Đã tiếp nhận')
      await expect(submit()).toHaveCount(0)
      await close()
      await expect(page.getByRole('button', { name: `Hủy chỉ định ${f.otherCode}`, exact: true })).toHaveCount(0)
    }
    await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
    await expect(page.getByRole('tabpanel', { name: 'Viện phí', exact: true })).toContainText('450.000')
    assert.equal((await api(`${resource}/cancellation`)).refundRequests.length, f.paid ? 1 : 0)
    assert.equal(errors.length, 0, errors.join('\n'))
    console.log(`PASS cancellation paid=${f.paid}: real API/SQL, reload, permission/conflict, responsive, no duplicate refund`)
  } catch (error) {
    if (page) await page.screenshot({ path: path.join(f.output, `p29c-${f.paid}-failure.png`), fullPage: true }).catch(() => {})
    throw error
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
