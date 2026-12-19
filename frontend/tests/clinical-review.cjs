const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 30000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const { execFileSync } = require('node:child_process')
const f = JSON.parse(process.env.REVIEW_FIXTURE)
for (const key of ['orderId', 'resultId', 'encounterId', 'actorId']) assert.ok(Number.isSafeInteger(f[key]) && f[key] > 0)
const api = `/api/doctor/encounters/${f.encounterId}/clinical-results`
function fixtureSql(sql) {
  // SQL changes are only synthetic successor fixtures; this does not test a correction API.
  return execFileSync('C:/Program Files/Microsoft SQL Server/Client SDK/ODBC/170/Tools/Binn/SQLCMD.EXE', [
    '-S', '127.0.0.1', '-d', 'SuncareClinicMigrationTest', '-E', '-C', '-b', '-h', '-1', '-W', '-Q',
    `SET QUOTED_IDENTIFIER ON; SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF; SET NOCOUNT ON; IF DB_NAME()<>'SuncareClinicMigrationTest' THROW 51000,'Wrong test database',1; ${sql}`,
  ], { encoding: 'utf8' }).trim()
}
;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  let page
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript(token => sessionStorage.setItem('suncareAccessToken', token), f.token)
    page = await context.newPage()
    page.setDefaultNavigationTimeout(90000)
    page.setDefaultTimeout(30000)
    const errors = [], posts = [], labCalls = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('request', request => {
      if (request.method() === 'POST' && request.url().endsWith('/review')) posts.push({ key: request.headers()['idempotency-key'], body: request.postData() })
      if (request.url().includes('/api/lab/')) labCalls.push(request.url())
    })
    async function openEncounter() {
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(f.code)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${f.code} của `) }).click()
      await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
    }
    await page.route(`**${api}`, route => route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Fixture list unavailable' }) }), { times: 1 })
    await page.goto(f.url, { waitUntil: 'domcontentloaded' })
    await openEncounter()
    const list = page.getByRole('region', { name: 'Kết quả và review CLS', exact: true })
    await expect(list.getByText('Fixture list unavailable', { exact: true })).toBeVisible()
    await list.getByRole('button', { name: 'Thử tải lại kết quả', exact: true }).click()
    await expect(list.getByText('Chưa có kết quả CLS đã phát hành trong lượt khám này.', { exact: true })).toBeVisible()
    // Prepare the published fixture through the real Lab APIs, independently of the doctor UI.
    for (const action of ['confirm', 'publish']) {
      const currentResponse = await context.request.get(`${f.url}/api/lab/orders/${f.orderId}/result?roomId=${f.roomId}`, { headers: { Authorization: `Bearer ${f.token}` } })
      assert.equal(currentResponse.status(), 200)
      const current = await currentResponse.json()
      const signed = await context.request.post(`${f.url}/api/lab/orders/${f.orderId}/results/${f.resultId}/${action}`, {
        headers: { Authorization: `Bearer ${f.token}`, 'Idempotency-Key': `p28b-fixture-${f.orderId}-${action}` },
        data: { roomId: f.roomId, orderVersion: current.orderVersion, version: current.result.version },
      })
      assert.equal(signed.status(), 200)
    }
    await list.getByRole('button', { name: 'Tải lại kết quả', exact: true }).click()
    const first = list.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true })
    await expect(first).toBeVisible()
    await expect(page.getByText('Kết quả và đánh giá chưa khả dụng.', { exact: false })).toHaveCount(0)
    await expect(page.getByText('Có kết quả', { exact: true }).locator('..').locator('dd')).toHaveText('1')
    // Dev mode may load the image more than once; hold the failure until explicit retry.
    const imageRoute = `**${api}/${f.resultId}/attachments/*/content`
    if (f.type === 'IMAGING') await page.route(imageRoute, route => route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Fixture image unavailable' }) }))
    await first.click()
    let detail = page.getByRole('region', { name: 'Chi tiết kết quả CLS', exact: true })
    await expect(detail.getByText('Báo cáo demo P28.b', { exact: true })).toBeVisible()
    if (f.type === 'LAB') {
      await expect(detail.getByRole('cell', { name: '999999999999.123456', exact: true })).toBeVisible()
      await expect(detail.getByRole('cell', { name: 'Âm tính demo', exact: true })).toBeVisible()
      await expect(detail.getByText('Không có hình ảnh đính kèm.', { exact: true })).toBeVisible()
    } else {
      await expect(detail.getByText('Kết luận demo P28.b', { exact: true })).toBeVisible()
      const gallery = detail.getByRole('region', { name: 'Ảnh kết quả đã phát hành' })
      await expect(gallery.getByText('Fixture image unavailable', { exact: true })).toBeVisible()
      await page.unroute(imageRoute)
      await gallery.getByRole('button', { name: 'Thử xem lại', exact: true }).click()
      await detail.getByRole('button', { name: 'Phóng to ảnh demo-review.png', exact: true }).click()
      await expect(page.getByRole('dialog').getByRole('img')).toBeVisible()
      assert.ok((await page.getByRole('dialog').getByRole('img').getAttribute('src')).startsWith('blob:'))
      await page.getByRole('button', { name: 'Đóng ảnh phóng to', exact: true }).click()
      await expect(page.getByRole('dialog')).toHaveCount(0)
    }
    await expect(detail.getByRole('button', { name: /Xóa ảnh|Chọn ảnh|Phát hành/ })).toHaveCount(0)
    const input = detail.getByLabel('Nhận xét review *', { exact: true })
    await input.fill('   ')
    await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
    await expect(detail.getByText('Nhập nhận xét review từ 1 đến 2000 ký tự.', { exact: true })).toBeVisible()
    assert.equal(posts.length, 0)
    await expect(page.getByRole('button', { name: 'Quay lại danh sách lượt khám', exact: true })).toBeDisabled()
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toBeDisabled()
    await expect(page.getByRole('button', { name: 'Tiếp theo phần sau', exact: true })).toBeDisabled()
    await detail.getByRole('button', { name: 'Bỏ nhận xét đang soạn', exact: true }).click()
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toBeEnabled()
    await input.fill(`Review demo ${f.type} bản 1`)
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), 'No page overflow at ' + width)
      await detail.scrollIntoViewIfNeeded()
      await page.screenshot({ path: path.join(f.output, `p28b-${f.type}-${width}.png`), fullPage: true })
    }
    let attempts = 0
    const mutation = `**${api}/${f.resultId}/review`
    await page.route(mutation, async route => {
      attempts++
      if (attempts === 1) await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Fixture before commit' }) })
      else {
        const response = await route.fetch()
        assert.equal(response.status(), 200)
        await route.abort('failed')
      }
    })
    await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).evaluate(button => { button.click(); button.click() })
    await expect(detail.getByText('Fixture before commit', { exact: true })).toBeVisible()
    assert.equal(posts.length, 1)
    await expect(input).toBeDisabled()
    await detail.getByRole('button', { name: 'Kiểm tra trạng thái review', exact: true }).click()
    await expect(detail.getByText('Chưa có review được lưu cho phiên bản này.', { exact: true })).toBeVisible()
    await expect(input).toHaveValue(`Review demo ${f.type} bản 1`)
    await detail.getByRole('button', { name: 'Thử lại cùng yêu cầu', exact: true }).click()
    await expect(detail.getByText('Kiểm tra trạng thái trên máy chủ trước khi thử gửi lại. Nhận xét đang soạn được giữ lại.', { exact: true })).toBeVisible()
    assert.equal(posts.length, 2)
    assert.deepEqual(posts[0], posts[1], 'Same key/body on retry')
    await detail.getByRole('button', { name: 'Kiểm tra trạng thái review', exact: true }).click()
    await expect(detail.getByRole('region', { name: 'Review đã lưu' })).toContainText(`Review demo ${f.type} bản 1`)
    await expect(detail.getByRole('textbox')).toHaveCount(0)
    await expect(list.getByText('Hiện hành · Đã review', { exact: true })).toBeVisible()
    await page.unroute(mutation)
    await page.reload({ waitUntil: 'domcontentloaded' })
    await openEncounter()
    await list.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).click()
    detail = page.getByRole('region', { name: 'Chi tiết kết quả CLS', exact: true })
    await expect(detail.getByRole('region', { name: 'Review đã lưu' })).toContainText(`Review demo ${f.type} bản 1`)

    const successor = Number(fixtureSql(`INSERT dbo.ResultVersion(order_id,version_no,replaces_version_id,status,description,conclusion,correction_reason,authored_by) OUTPUT INSERTED.id VALUES (${f.orderId},2,${f.resultId},'DRAFT',N'Báo cáo fixture bản 2',N'Kết luận fixture bản 2',N'Fixture version test only',${f.actorId});`))
    assert.ok(Number.isSafeInteger(successor) && successor > 0)
    await list.getByRole('button', { name: 'Tải lại kết quả', exact: true }).click()
    await expect(list.getByRole('button', { name: 'Xem kết quả · phiên bản 2', exact: true })).toHaveCount(0)
    await expect(list.getByText('Hiện hành · Đã review', { exact: true })).toBeVisible()
    fixtureSql(`UPDATE dbo.ResultVersion SET status='PUBLISHED',confirmed_by=${f.actorId},confirmed_at=SYSUTCDATETIME(),published_by=${f.actorId},published_at=SYSUTCDATETIME() WHERE id=${successor};`)
    await list.getByRole('button', { name: 'Tải lại kết quả', exact: true }).click()
    await expect(list.getByText('Hiện hành · Chưa review', { exact: true })).toBeVisible()
    await list.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).click()
    await expect(detail.getByRole('textbox')).toHaveCount(0)
    await expect(detail.getByText('Bản cũ · chỉ đọc · Đã review', { exact: true })).toBeVisible()
    await list.getByRole('button', { name: 'Xem kết quả · phiên bản 2', exact: true }).click()
    await expect(detail.getByText('Báo cáo fixture bản 2', { exact: true })).toBeVisible()
    await detail.getByLabel('Nhận xét review *', { exact: true }).fill(`Review demo ${f.type} bản 2`)
    if (f.type === 'IMAGING') {
      await page.route(`**${api}/${successor}/review`, route => route.fulfill({ status: 409, contentType: 'application/json', body: JSON.stringify({ code: 'REVIEW_NOT_ALLOWED', message: 'Fixture encounter state changed' }) }), { times: 1 })
      await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
      await expect(detail.getByText('Nhận xét đang soạn chưa được lưu', { exact: true })).toBeVisible()
      await detail.getByRole('button', { name: 'Kiểm tra trạng thái review', exact: true }).click()
      await expect(detail.getByText('Quyền hoặc trạng thái lượt khám đã thay đổi. Bỏ nhận xét đang soạn và mở lại hồ sơ để kiểm tra.', { exact: true })).toBeVisible()
      await expect(detail.getByRole('button', { name: 'Lưu review kết quả', exact: true })).toHaveCount(0)
      await detail.getByRole('button', { name: 'Bỏ nhận xét đang soạn', exact: true }).click()
      await page.reload({ waitUntil: 'domcontentloaded' })
      await openEncounter()
      await list.getByRole('button', { name: 'Xem kết quả · phiên bản 2', exact: true }).click()
      await detail.getByLabel('Nhận xét review *', { exact: true }).fill(`Review demo ${f.type} bản 2`)
    }
    await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
    await expect(detail.getByRole('region', { name: 'Review đã lưu' })).toContainText(`Review demo ${f.type} bản 2`)
    await expect(page.getByText('Có kết quả', { exact: true }).locator('..').locator('dd')).toHaveText('1')
    await expect(page.getByText('Đã review · bản 2', { exact: true })).toBeVisible()
    await expect(detail.getByText('Không có hình ảnh đính kèm.', { exact: true })).toBeVisible()
    const forbidden = await context.request.get(`${f.url}${api}/${successor}`, { headers: { Authorization: `Bearer ${f.otherToken}` } })
    assert.equal(forbidden.status(), 404)
    const patient = await context.request.get(`${f.url}${api}/${successor}`, { headers: { Authorization: `Bearer ${f.patientToken}` } })
    assert.equal(patient.status(), 403)
    assert.equal(labCalls.length, 0, 'Doctor never calls Lab image endpoints')
    assert.deepEqual(errors, [])
    await page.screenshot({ path: path.join(f.output, `p28b-${f.type}-reviewed.png`), fullPage: true })
    fixtureSql(`UPDATE dbo.AuthToken SET revoked_at=SYSUTCDATETIME() WHERE account_id=${f.actorId};`)
    await detail.getByRole('button', { name: 'Kiểm tra trạng thái review', exact: true }).click()
    await expect(page.getByRole('region', { name: 'Chi tiết kết quả CLS', exact: true })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Đăng nhập', exact: true }).first()).toBeVisible()
    assert.deepEqual(errors, [])
    await context.close()
    console.log(f.type + ': PASS real SQL/API UI review, retry, reload, snapshots, version separation, permissions and responsive layout')
  } catch (error) {
    if (page) {
      await page.screenshot({ path: path.join(f.output, `p28b-${f.type}-error.png`), fullPage: true }).catch(() => {})
      console.error((await page.locator('body').innerText().catch(() => '')).slice(-3500))
    }
    throw error
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
