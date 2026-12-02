const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 30000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const { execFileSync } = require('node:child_process')
const f = JSON.parse(process.env.REFUND_FIXTURE)
assert.ok(Number.isSafeInteger(f.requestId) && Number.isSafeInteger(f.actorId))
const root = '/api/cashier/refund-requests'
const resource = `${root}/${f.requestId}`
function sql(statement) {
  return execFileSync('sqlcmd', ['-b', '-S', '127.0.0.1,1433', '-E', '-C', '-d', 'SuncareClinicMigrationTest', '-h', '-1', '-W', '-Q',
    `SET QUOTED_IDENTIFIER ON; SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF; SET XACT_ABORT ON; SET NOCOUNT ON; IF DB_NAME()<>'SuncareClinicMigrationTest' THROW 51000,'Wrong DB',1; ${statement}`], { encoding: 'utf8' }).trim()
}
;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript(token => sessionStorage.setItem('suncareAccessToken', token), f.token)
    const page = await context.newPage()
    page.setDefaultTimeout(30000)
    const errors = [], commands = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('request', request => { if (request.method() === 'POST' && request.url().endsWith(`${resource}/refunds`)) commands.push({ body: request.postData(), key: request.headers()['idempotency-key'] }) })
    const detail = () => page.getByRole('region', { name: `Yêu cầu ${f.code}`, exact: true })
    const amount = () => page.getByLabel('Số tiền đã chi (VND) *', { exact: true })
    const reference = () => page.getByLabel('Mã phiếu biên nhận có ký nhận *', { exact: true })
    const check = () => page.getByRole('checkbox', { name: /Tôi xác nhận đã giao/ })
    const review = () => page.getByRole('button', { name: 'Kiểm tra khoản chi', exact: true })
    const dialog = () => page.getByRole('dialog', { name: 'Ghi nhận khoản hoàn đã chi', exact: true })
    async function open() {
      await page.getByRole('button', { name: 'Hoàn tiền', exact: true }).click()
      await expect(page.getByRole('heading', { name: 'Hoàn tiền mặt', exact: true })).toBeVisible()
    }
    async function select() {
      await page.getByRole('button', { name: `Xem yêu cầu ${f.code}`, exact: true }).click()
      await expect(detail()).toBeVisible()
    }
    async function fill(value, ref) {
      await amount().fill(value); await reference().fill(ref); await check().check()
    }
    async function submit() { await review().click(); await expect(dialog()).toBeVisible(); await dialog().getByRole('button', { name: 'Ghi nhận đã chi', exact: true }).click() }
    async function dbCount(n) { await expect.poll(() => Number(sql(`SELECT COUNT(*) FROM dbo.Refund WHERE request_id=${f.requestId}`))).toBe(n) }
    await page.goto(f.url, { waitUntil: 'domcontentloaded', timeout: 90000 })
    let failList = true
    await page.route(`**${root}?**`, async route => {
      if (failList) { failList = false; await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture list unavailable"}' }) }
      else await route.continue()
    })
    await open()
    await expect(page.getByRole('alert')).toContainText('Fixture list unavailable')
    await page.getByRole('button', { name: 'Thử lại danh sách', exact: true }).click()
    await select()
    await page.getByRole('button', { name: 'Bắt đầu xử lý', exact: true }).click()
    await expect(amount()).toBeVisible()
    await dbCount(0)
    await fill('150001', 'P30-BROWSER-INVALID')
    await expect(review()).toBeDisabled()
    await amount().fill('1.5'); await expect(review()).toBeDisabled()
    await fill('50000', '   '); await expect(review()).toBeDisabled()
    await fill('50000', 'P30-BROWSER-PARTIAL')
    await review().click()
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
      assert.ok(await dialog().evaluate(element => element.scrollWidth <= element.clientWidth + 1))
      await page.screenshot({ path: path.join(f.output, `p30c-confirm-${width}.png`), fullPage: true })
    }
    await page.keyboard.press('Escape'); await expect(dialog()).not.toBeVisible()
    // A real SQL rowversion change rejects stale input, while preserving form values.
    sql(`UPDATE dbo.RefundRequest SET updated_at=SYSUTCDATETIME() WHERE id=${f.requestId}`)
    await submit()
    await expect(page.getByRole('button', { name: 'Tải lại trạng thái', exact: true })).toBeVisible()
    await expect(amount()).toHaveValue('50000')
    await expect(check()).not.toBeChecked()
    await page.getByRole('button', { name: 'Tải lại trạng thái', exact: true }).click()
    await expect(amount()).toBeEnabled()
    await check().check()
    // Transport failure before commit; exact command must survive reload.
    let before = true
    await page.route(`**${resource}/refunds`, async route => {
      if (before) { before = false; await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Fixture before commit"}' }) }
      else await route.continue()
    })
    await submit()
    await expect(page.getByRole('button', { name: 'Xác minh yêu cầu', exact: true })).toBeVisible()
    await dbCount(0)
    await expect(amount()).toBeDisabled()
    await page.reload(); await open()
    await page.getByRole('button', { name: 'Xác minh yêu cầu', exact: true }).click()
    await expect(page.getByRole('status').filter({ hasText: 'Đã ghi nhận hoàn tiền' })).toBeVisible()
    await dbCount(1)
    assert.deepEqual(commands[1], commands[2])
    await page.unroute(`**${resource}/refunds`)
    // A lost response after real commit is replayed, without a second payout row.
    await fill('100000', 'P30-BROWSER-FINAL')
    let after = true
    await page.route(`**${resource}/refunds`, async route => {
      if (after) { after = false; const response = await route.fetch(); assert.equal(response.status(), 200); await route.abort('failed') }
      else await route.continue()
    })
    await submit()
    await expect(page.getByRole('button', { name: 'Xác minh yêu cầu', exact: true })).toBeVisible()
    await dbCount(2)
    await page.reload(); await open()
    await expect(detail()).toContainText('Đã hoàn đủ')
    await page.getByRole('button', { name: 'Xác minh yêu cầu', exact: true }).click()
    await expect(page.getByRole('status').filter({ hasText: 'Đã xác minh khoản hoàn đã ghi nhận' })).toBeVisible()
    await dbCount(2)
    assert.deepEqual(commands[3], commands[4])
    await expect(amount()).toHaveCount(0)
    await expect(detail()).toContainText('P30-BROWSER-PARTIAL')
    await expect(detail()).toContainText('P30-BROWSER-FINAL')
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
      await page.screenshot({ path: path.join(f.output, `p30c-completed-${width}.png`), fullPage: true })
    }
    await page.getByLabel('Trạng thái', { exact: true }).selectOption('COMPLETED')
    await select()
    await expect(detail()).toContainText('Đã hoàn đủ')
    await page.getByLabel('Tìm yêu cầu hoàn', { exact: true }).fill('NOT_FOUND_FAKE_P30')
    await page.getByRole('button', { name: 'Tìm', exact: true }).click()
    await expect(page.getByText('Không có yêu cầu hoàn phù hợp.', { exact: true })).toBeVisible()
    // Revoke real permission through the fixture role, retaining the token.
    sql(`DELETE dbo.AccountRole WHERE account_id=${f.actorId} AND role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER')`)
    await page.getByRole('button', { name: 'Tải lại danh sách', exact: true }).click()
    await expect(page.getByRole('alert')).toBeVisible()
    assert.equal(sql(`SELECT COUNT(*) FROM dbo.Refund WHERE request_id=${f.requestId}`), '2')
    assert.deepEqual(errors, [])
    console.log('PASS P30.c browser: real SQL/API; validation, stale409, before/after commit retry+reload, partial/completed, permission, responsive320/375/768/1280')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
