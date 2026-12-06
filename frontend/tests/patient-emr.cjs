const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 20000 })
const assert = require('node:assert/strict')
const { execFileSync } = require('node:child_process')
const path = require('node:path')
const f = JSON.parse(process.env.PATIENT_EMR_FIXTURE)
assert.ok(Number.isSafeInteger(f.rich))
const root = '/api/patient/medical-records'

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  let page
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    page = await context.newPage()
    page.setDefaultTimeout(30000)
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    async function login(name) {
      if (!await page.locator('form input[name="loginName"]').isVisible()) await page.getByRole('navigation', { name: 'Điều hướng tài khoản', exact: true }).getByRole('button', { name: 'Đăng nhập', exact: true }).click()
      await page.getByLabel('Tên đăng nhập', { exact: true }).fill(name)
      await page.getByLabel('Mật khẩu', { exact: true }).fill(f.password)
      await page.locator('form').getByRole('button', { name: 'Đăng nhập', exact: true }).click()
      await expect(page.getByRole('button', { name: 'Lịch sử khám', exact: true })).toBeVisible()
    }
    async function logout() {
      await page.getByRole('button', { name: 'Đăng xuất', exact: true }).click()
      await page.getByRole('dialog', { name: 'Bạn muốn đăng xuất?', exact: true }).getByRole('button', { name: 'Đăng xuất', exact: true }).click()
      await expect(page.getByRole('navigation', { name: 'Điều hướng tài khoản', exact: true }).getByRole('button', { name: 'Đăng nhập', exact: true })).toBeVisible()
    }
    async function api(suffix, token) {
      return context.request.get(`${f.url}${root}${suffix}`, { headers: { Authorization: `Bearer ${token}` } })
    }
    async function capture(name) {
      for (const width of [320, 375, 768, 1280]) {
        await page.setViewportSize({ width, height: 1000 })
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `${name} overflow ${width}`)
        await page.screenshot({ path: path.join('target', `patient-emr-${name}-${width}.png`), fullPage: true })
      }
    }
    await page.goto(f.url)
    await login(f.login)
    const ownerToken = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
    await page.getByRole('button', { name: 'Lịch sử khám', exact: true }).click()
    await expect(page.getByText('12 lượt khám · Chỉ hiển thị hồ sơ đã hoàn tất.', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'Trang sau', exact: true }).click()
    await expect(page.getByText('Trang 2/2', { exact: true })).toBeVisible()
    await page.getByLabel('Lọc lịch sử khám', { exact: true }).selectOption('WITH_CLS')
    await expect(page.getByText('1 lượt khám · Chỉ hiển thị hồ sơ đã hoàn tất.', { exact: true })).toBeVisible()
    await expect(page.getByText('2 chỉ định CLS', { exact: false })).toBeVisible()
    await capture('list')
    await page.getByLabel('Tìm lượt khám', { exact: true }).fill('NO_MATCH_EMR')
    await expect(page.getByText('Không tìm thấy lượt khám phù hợp.', { exact: true })).toBeVisible()
    await page.getByLabel('Tìm lượt khám', { exact: true }).fill(f.code)
    await page.getByRole('button', { name: `Xem chi tiết ${f.code}`, exact: true }).click()
    await expect(page.getByRole('heading', { name: 'Chi tiết lượt khám', exact: true })).toBeVisible()
    await expect(page.getByRole('tabpanel')).toContainText(f.expected.encounter.doctorName)
    const tab = name => page.getByRole('tab', { name, exact: true })
    await tab('Chẩn đoán').click()
    await expect(page.getByRole('tabpanel')).toContainText(f.expected.clinical.diagnoses[0].description)
    await expect(page.getByRole('tabpanel')).toContainText(f.expected.clinical.notes.treatmentPlan)
    assert.ok(!(await page.locator('main').innerText()).includes('PRIVATE_'))
    await tab('Chỉ định CLS').click()
    for (const order of f.expected.orders) await expect(page.getByRole('tabpanel')).toContainText(order.serviceName)
    await tab('Kết quả CLS').click()
    await expect(page.getByRole('tabpanel')).toContainText(f.numericSql)
    await expect(page.getByRole('tabpanel')).toContainText(f.expected.results.find(r => r.id === f.imageResult).conclusion)
    await expect(page.getByRole('img', { name: 'emr-demo.png', exact: true })).toBeVisible()
    await capture('results')
    await page.getByRole('button', { name: 'Phóng to ảnh emr-demo.png', exact: true }).click()
    await expect(page.getByRole('dialog').getByRole('img')).toBeVisible()
    await page.getByRole('button', { name: 'Đóng ảnh phóng to', exact: true }).click()
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await tab('Đơn thuốc').click()
    const drug = f.expected.prescriptions[0].items[0]
    await expect(page.getByRole('tabpanel')).toContainText(drug.drugName)
    await expect(page.getByRole('tabpanel')).toContainText(`${drug.dose} ${drug.doseUnit}`)
    await expect(page.getByRole('tabpanel')).toContainText(drug.dispensingUnit)
    await capture('prescription')
    await page.reload()
    await expect(tab('Đơn thuốc')).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByRole('tabpanel')).toContainText(drug.drugName)
    // Update only this fictional fixture to verify the next GET reads SQL, not a client snapshot.
    execFileSync('C:/Program Files/Microsoft SQL Server/Client SDK/ODBC/170/Tools/Binn/SQLCMD.EXE', [
      '-S', '127.0.0.1', '-d', 'SuncareClinicMigrationTest', '-E', '-C', '-I', '-b', '-Q',
      `SET NOCOUNT ON; IF DB_NAME()<>'SuncareClinicMigrationTest' THROW 51000,'Wrong DB',1; UPDATE dbo.Encounter SET treatment_plan=N'EMR DEMO refreshed from SQL' WHERE id=${f.rich};`
    ], { stdio: 'pipe' })
    await tab('Chẩn đoán').click()
    await page.getByRole('button', { name: 'Tải lại hồ sơ', exact: true }).click()
    await expect(page.getByRole('tabpanel')).toContainText('EMR DEMO refreshed from SQL')
    await page.getByRole('button', { name: 'Quay lại lịch sử khám', exact: true }).click()
    await page.getByLabel('Tìm lượt khám', { exact: true }).fill(f.noneCode)
    await page.getByLabel('Lọc lịch sử khám', { exact: true }).selectOption('WITHOUT_CLS')
    await page.getByRole('button', { name: `Xem chi tiết ${f.noneCode}`, exact: true }).click()
    await tab('Chỉ định CLS').click()
    await expect(page.getByText('Lượt khám này không có chỉ định cận lâm sàng.', { exact: true })).toBeVisible()
    await tab('Kết quả CLS').click()
    await expect(page.getByText('Chưa có kết quả cận lâm sàng được công bố.', { exact: true })).toBeVisible()
    await tab('Đơn thuốc').click()
    await expect(page.getByText('Không có đơn thuốc đã phát hành trong lượt khám này.', { exact: true })).toBeVisible()
    await logout()
    await login(f.emptyLogin)
    await page.getByRole('button', { name: 'Lịch sử khám', exact: true }).click()
    await expect(page.getByText('Bạn chưa có hồ sơ khám đã hoàn tất.', { exact: true })).toBeVisible()
    const otherToken = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
    for (const suffix of [`/${f.rich}`, `/${f.rich}/results/${f.imageResult}/attachments`, `/${f.rich}/results/${f.imageResult}/attachments/${f.file}/content`]) {
      assert.equal((await api(suffix, otherToken)).status(), 404)
    }
    await page.goto(`${f.url}/#medical-records?encounter=${f.rich}&tab=results`)
    await expect(page.getByRole('alert')).toContainText('Không tìm thấy hồ sơ được công bố.')
    assert.ok(!(await page.locator('main').innerText()).includes(drug.drugName))
    assert.equal((await api(`/${f.rich}/results/${f.draft}/attachments`, ownerToken)).status(), 401) // Logged-out session revoked.
    await logout()
    await login(f.login)
    await page.getByRole('button', { name: 'Lịch sử khám', exact: true }).click()
    // A real transport failure must not show stale medical content or be reported as an empty history.
    await page.route('**/api/patient/medical-records?*', route => route.abort('failed'), { times: 1 })
    await page.getByRole('button', { name: 'Tải lại hồ sơ', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Không tải được hồ sơ y tế.')
    await page.getByRole('button', { name: 'Thử tải lại', exact: true }).click()
    await expect(page.getByText('12 lượt khám · Chỉ hiển thị hồ sơ đã hoàn tất.', { exact: true })).toBeVisible()
    assert.deepEqual(errors, [])
    console.log('PASS EMR: real patient login, SQL data, pagination/search/filter, five tabs, published LAB/imaging/issued rx, image zoom, empty/owner/draft/role checks, reload/update/logout, network recovery, responsive four widths')
  } catch (error) {
    if (page) await page.screenshot({ path: path.join('target', 'patient-emr-failure.png'), fullPage: true }).catch(() => {})
    throw error
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
