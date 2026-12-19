// Real Web/API flow, launched only by the isolated SQL Server fixture.
const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.LAB_RECEPTION_FIXTURE)
expect.configure({ timeout: 15000 })

async function run() {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript((token) => sessionStorage.setItem('suncareAccessToken', token), f.token)
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', (error) => errors.push(error.message))
    const api = `${f.url}/api/lab/orders/${f.orderId}`
    const headers = { Authorization: `Bearer ${f.token}` }
    const detail = async () => {
      const response = await context.request.get(`${api}?roomId=${f.roomId}`, { headers })
      assert.equal(response.status(), 200)
      return response.json()
    }
    const post = (action, token, body, key = crypto.randomUUID()) => context.request.post(`${api}/${action}`, {
      headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': key }, data: body
    })
    const initial = await detail()
    const body = { roomId: f.roomId, version: initial.version, patientPresent: false }
    let denied = await post('accept', f.token, body)
    assert.equal(denied.status(), 400)
    assert.equal((await denied.json()).code, 'PATIENT_NOT_PRESENT')
    denied = await post('accept', f.patientToken, { ...body, patientPresent: true })
    assert.equal(denied.status(), 403)
    denied = await post('accept', f.token, { ...body, roomId: 99999999, patientPresent: true })
    assert.equal(denied.status(), 409)
    assert.equal((await denied.json()).code, 'LAB_NOT_ON_DUTY')

    await page.goto(f.url)
    await expect(page.getByRole('heading', { name: 'Tiếp nhận cận lâm sàng', exact: true })).toBeVisible()
    const search = page.getByLabel('Tìm bệnh nhân hoặc chỉ định', { exact: true })
    await search.fill('does-not-exist-fixture')
    await expect(page.getByText('Không tìm thấy chỉ định phù hợp.', { exact: true })).toBeVisible()
    await search.fill(f.orderCode)
    await page.getByRole('row').filter({ hasText: f.orderCode }).getByRole('button', { name: 'Tiếp nhận', exact: true }).click()
    const dialog = page.getByRole('dialog')
    const accept = dialog.getByRole('button', { name: 'Xác nhận tiếp nhận', exact: true })
    await expect(accept).toBeDisabled()
    await dialog.getByRole('checkbox').check()
    const accepting = page.waitForResponse((r) => r.url().endsWith(`/${f.orderId}/accept`) && r.request().method() === 'POST')
    await accept.click()
    const acceptedResponse = await accepting
    assert.equal(acceptedResponse.status(), 200)
    const accepted = await acceptedResponse.json()
    assert.equal(accepted.status, 'ACCEPTED')
    const replay = await post('accept', f.token, acceptedResponse.request().postDataJSON(), acceptedResponse.request().headers()['idempotency-key'])
    assert.equal(replay.status(), 200)
    denied = await post('accept', f.otherToken, { roomId: f.roomId, version: accepted.version, patientPresent: true })
    assert.equal(denied.status(), 409)
    assert.equal((await denied.json()).code, 'LAB_STATE_CONFLICT')
    denied = await post('start', f.otherToken, { roomId: f.roomId, version: accepted.version, patientPresent: false })
    assert.equal(denied.status(), 409)
    assert.equal((await denied.json()).code, 'LAB_NOT_ASSIGNED')
    await page.reload()
    const row = page.getByRole('row').filter({ hasText: f.orderCode })
    await expect(row).toContainText('Bạn đang phụ trách')
    await row.getByRole('button', { name: 'Tiếp tục thực hiện', exact: true }).click()
    const starting = page.waitForResponse((r) => r.url().endsWith(`/${f.orderId}/start`) && r.request().method() === 'POST')
    await page.getByRole('button', { name: 'Bắt đầu thực hiện', exact: true }).click()
    const startedResponse = await starting
    assert.equal(startedResponse.status(), 200)
    const started = await startedResponse.json()
    assert.equal(started.status, 'IN_PROGRESS')
    assert.equal(started.acceptedBy, accepted.acceptedBy)
    assert.equal(started.expiresAt, initial.expiresAt)
    const startedReplay = await post('start', f.token, startedResponse.request().postDataJSON(), startedResponse.request().headers()['idempotency-key'])
    assert.equal(startedReplay.status(), 200)
    await page.reload()
    await expect(row).toContainText('Đang thực hiện')
    await expect(row).toContainText('Bạn đang phụ trách')
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `page overflow at ${width}`)
      await page.screenshot({ path: path.join(f.output, `r08webd-started-${width}.png`), fullPage: true })
    }
    assert.deepEqual(errors, [])
    console.log('PASS: Web presence/accept/reload/start; actual API permissions, room, ownership and replay; responsive 4 widths')
  } finally { await browser.close() }
}
run().catch((error) => { console.error(error); process.exitCode = 1 })
