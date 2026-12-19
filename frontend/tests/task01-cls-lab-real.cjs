// Operates only on the newly booked Test encounter; never seeds SQL or mocks API responses.
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const f = JSON.parse(fs.readFileSync(process.env.SUNCARE_TASK01_SETTINGS, 'utf8'))
assert.equal(f.database, 'SuncareClinicMigrationTest')
assert.equal(new URL(f.url).hostname, '127.0.0.1')
expect.configure({ timeout: 20000 })
const m = JSON.parse(fs.readFileSync(f.manifest, 'utf8'))
const save = () => fs.writeFileSync(f.manifest, JSON.stringify(m, null, 2))
const values = { WBC: '8.6', NEUT_PCT: '60', LYMPH_PCT: '30', MONO_PCT: '7', EOS_PCT: '2', BASO_PCT: '1', NEUT_ABS: '5.16', LYMPH_ABS: '2.58', MONO_ABS: '0.602', EOS_ABS: '0.172', BASO_ABS: '0.086', RBC: '4.7', HGB: '140', HCT: '42', MCV: '89.4', MCH: '29.8', MCHC: '333', RDW_CV: '13', PLT: '250', MPV: '9.5' }

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  const errors = []
  try {
    for (const order of m.orders) {
      const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
      const page = await context.newPage()
      page.on('pageerror', error => errors.push(error.message))
      await page.goto(f.url)
      await page.getByRole('button', { name: 'Đăng nhập', exact: true }).first().click()
      await page.getByLabel('Tên đăng nhập', { exact: true }).fill(f.accounts[order.actor].loginName)
      await page.getByLabel('Mật khẩu', { exact: true }).fill(f.accounts[order.actor].password)
      await page.getByRole('button', { name: 'Đăng nhập', exact: true }).last().click()
      await page.getByRole('button', { name: 'Cận lâm sàng', exact: true }).click()
      const token = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
      const headers = { Authorization: `Bearer ${token}` }
      const apiRoot = `${f.url}/api/lab/orders/${order.id}`
      const read = async () => {
        const response = await context.request.get(`${apiRoot}/result?roomId=${order.roomId}`, { headers })
        assert.equal(response.status(), 200)
        return response.json()
      }
      let current = await read()
      if (current.result?.status !== 'PUBLISHED') {
        await page.getByLabel('Tìm bệnh nhân hoặc chỉ định', { exact: true }).fill(order.code)
        await page.getByRole('row').filter({ hasText: order.code }).getByRole('button', { name: 'Tiếp tục thực hiện', exact: true }).click()
        if (!current.result || current.result.status === 'DRAFT') {
          const lab = order.config.resultType === 'LAB'
          await page.getByLabel(lab ? 'Nhận xét / báo cáo văn bản' : 'Mô tả', { exact: true }).fill(lab
            ? 'DEMO TASK01: Các chỉ số mô phỏng được chủ dự án cho phép nhập để kiểm thử; không dùng cho chẩn đoán thực tế.'
            : 'DEMO TASK01: Ảnh X-quang ngực do chủ dự án cung cấp. Nội dung báo cáo mô phỏng phục vụ kiểm thử, không diễn giải y khoa từ ảnh.')
          await page.getByLabel(lab ? 'Kết luận (nếu có)' : 'Kết luận', { exact: true }).fill('Kết quả mô phỏng DEMO TASK01, không dùng cho quyết định điều trị thực tế.')
          if (lab) for (const analyte of order.config.analytes) {
            assert(values[analyte.code], `Unspecified DEMO analyte ${analyte.code}`)
            await page.getByRole('textbox', { name: `${analyte.name} (${analyte.code})`, exact: true }).fill(values[analyte.code])
          }
          const saving = page.waitForResponse(r => r.request().method() === 'PUT' && r.url().includes(`/orders/${order.id}/result/draft`))
          await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click()
          assert.equal((await saving).status(), 200)
          current = await read()
          order.resultId = current.result.id
          order.resultVersionNo = current.result.versionNo
          save()
          if (!lab) {
            const attachments = await context.request.get(`${apiRoot}/results/${current.result.id}/attachments?roomId=${order.roomId}`, { headers })
            assert.equal(attachments.status(), 200)
            const files = (await attachments.json()).files
            assert(Array.isArray(files))
            if (!files.length) {
              await page.getByLabel('Chọn ảnh đính kèm', { exact: true }).setInputFiles(f.image)
              const uploading = page.waitForResponse(r => r.request().method() === 'POST' && r.url().includes(`/results/${current.result.id}/attachments`))
              await page.getByRole('button', { name: 'Tải ảnh đã chọn', exact: true }).click()
              assert.equal((await uploading).status(), 200)
              await expect(page.getByText('Đã lưu ảnh vào kết quả nháp.', { exact: true })).toBeVisible()
            }
          }
          await page.getByRole('button', { name: 'Tiếp tục', exact: true }).click()
          await expect(page.getByRole('heading', { name: 'Xác nhận kết quả cận lâm sàng', exact: true })).toBeVisible()
          const confirming = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/results/${order.resultId}/confirm`))
          await page.getByRole('button', { name: 'Xác nhận kết quả', exact: true }).click()
          assert.equal((await confirming).status(), 200)
          await expect(page.getByRole('button', { name: 'Phát hành kết quả', exact: true })).toBeVisible()
          assert.equal((await read()).result.status, 'CONFIRMED')
          await expect(page.getByRole('button', { name: 'Chọn ảnh', exact: true })).toHaveCount(0)
        }
        const publishing = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/results/${order.resultId}/publish`))
        await page.getByRole('button', { name: 'Phát hành kết quả', exact: true }).click()
        await page.getByRole('dialog', { name: 'Phát hành kết quả CLS?', exact: true }).getByRole('button', { name: 'Đồng ý phát hành', exact: true }).click()
        assert.equal((await publishing).status(), 200)
        current = await read()
      }
      assert.equal(current.result.status, 'PUBLISHED')
      assert.equal(current.result.versionNo, 1)
      assert(current.result.confirmedAt && current.result.publishedAt)
      order.resultId = current.result.id
      order.resultVersionNo = current.result.versionNo
      order.result = current.result
      order.status = 'COMPLETED'
      m.checks[`webPublished${order.actor}`] = true
      save()
      for (const width of [320, 375, 768, 1280]) {
        await page.setViewportSize({ width, height: 1000 })
        assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `overflow ${order.actor}/${width}`)
        await page.screenshot({ path: path.join(f.output, `task01-${order.actor}-published-${width}.png`), fullPage: true })
      }
      assert.equal((await context.request.post(`${f.url}/api/auth/logout`, { headers })).status(), 204)
      await context.close()
      console.log('PASS LAB Web saved and published', order.id, order.resultId, order.config.resultType)
    }
    assert.deepEqual(errors, [])
    m.stage = 'RESULTS_PUBLISHED'
    save()
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
