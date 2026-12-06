// Real browser/read-only portal checks on the isolated Test proxy; no fixture data.
const fs = require('node:fs')
const path = require('node:path')
const { chromium, expect } = require(path.join(process.env.TEMP, 'suncare-rebuild04-browser/node_modules/@playwright/test'))
const accounts = JSON.parse(fs.readFileSync(path.join(process.env.LOCALAPPDATA, 'SuncareClinicDemo/rebuild04/browser-accounts.local.json'), 'utf8'))
const output = path.resolve(__dirname, '../../backend/target/rebuild04-browser')
fs.mkdirSync(output, { recursive: true })
const origin = 'http://127.0.0.1:5190'

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  const results = {}
  try {
    for (const [role, account] of Object.entries(accounts)) {
      const context = await browser.newContext({ viewport: { width: 1365, height: 1000 } })
      const page = await context.newPage()
      page.setDefaultTimeout(25000)
      const errors = [], failedApis = [], businessWrites = []
      page.on('pageerror', e => errors.push(e.message))
      page.on('response', r => { if (r.url().includes('/api/') && r.status() >= 400) failedApis.push({ path: new URL(r.url()).pathname, status: r.status() }) })
      await context.route('**/api/**', async route => {
        const request = route.request(), url = new URL(request.url())
        if (url.origin !== origin) return route.abort()
        if (request.method() !== 'GET' && !url.pathname.startsWith('/api/auth/')) {
          businessWrites.push(url.pathname)
          return route.abort()
        }
        return route.continue()
      })
      try {
        await page.goto(origin)
        await page.getByRole('button', { name: 'Đăng nhập', exact: true }).first().click()
        await page.locator('input[name="loginName"]').fill(account.loginName)
        await page.locator('input[name="password"]').fill(account.password)
        const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/auth/login')
        await page.locator('form').getByRole('button', { name: 'Đăng nhập', exact: true }).click()
        if ((await response).status() !== 200) throw new Error('Login rejected')
        const portal = { admin: 'admin', doctor: 'doctor', clinicHead: 'head', labHead: 'head', patient: 'patient', lab: 'lab', cashier: 'cashier' }[role]
        if (role === 'doctor') {
          await expect(page.locator('#head-dashboard-title')).toBeVisible()
          await page.getByLabel('Portal đang sử dụng').selectOption('doctor')
        }
        await expect(page.locator(`#${portal}-dashboard-title`)).toBeVisible()
        const kpis = portal === 'admin' ? '[data-testid^="kpi-"]' : `[data-testid^="${portal}-kpi-"]`
        await expect.poll(async () => page.locator(kpis).count()).toBeGreaterThan(0)
        const numeric = await page.locator(kpis).allTextContents()
        const result = { status: 'PASS', login: account.loginName, portal, visibleKpis: numeric }
        if (role === 'patient') {
          const emr = await page.evaluate(async () => {
            const response = await fetch('/api/patient/medical-records?page=1&size=10', { headers: { Authorization: `Bearer ${sessionStorage.getItem('suncareAccessToken')}` } })
            return { status: response.status, body: await response.json() }
          })
          if (emr.status !== 200 || !emr.body.items?.some(item => item.encounterCode?.startsWith('DR03ENC'))) throw new Error('New DEMO EMR not present')
          result.emrCount = emr.body.totalElements
          await page.getByRole('button', { name: 'Lịch sử khám', exact: true }).first().click()
          await expect(page.getByRole('heading', { name: 'Lịch sử khám bệnh', exact: true })).toBeVisible()
          await expect(page.getByText(/DR03ENC/).first()).toBeVisible()
          const rich = emr.body.items.find(item => item.encounterCode === 'DR03ENC00')
          if (!rich) throw new Error('Rich DEMO encounter missing')
          await page.locator(`#emr-open-${rich.encounterId}`).click()
          await expect(page.getByRole('heading', { name: 'Chi tiết lượt khám', exact: true })).toBeVisible()
          await page.getByRole('tab', { name: 'Kết quả CLS', exact: true }).click()
          await expect(page.getByRole('heading', { name: 'Kết quả cận lâm sàng', exact: true })).toBeVisible()
          await expect.poll(async () => page.locator('main img').count()).toBeGreaterThan(0)
          result.emrPublishedResultsAndImage = 'PASS'
          await page.getByRole('tab', { name: 'Đơn thuốc', exact: true }).click()
          await expect(page.getByRole('tabpanel')).toContainText('DR03RX00')
          result.emrPrescription = 'PASS'
        }
        await page.screenshot({ path: path.join(output, `${role}.png`), fullPage: true })
        await page.setViewportSize({ width: 375, height: 812 })
        await expect(page.locator('main')).toBeVisible()
        result.mobile375 = 'PASS_MAIN_VISIBLE'
        if (errors.length || failedApis.length || businessWrites.length) throw new Error(JSON.stringify({ errors, failedApis, businessWrites }))
        results[role] = result
      } catch (error) {
        results[role] = { status: 'FAIL', login: account.loginName, error: error.message, errors, failedApis, businessWrites }
        await page.screenshot({ path: path.join(output, `${role}-failed.png`), fullPage: true }).catch(() => {})
      } finally { await context.close() }
    }
  } finally { await browser.close() }
  fs.writeFileSync(path.join(output, 'report.json'), JSON.stringify({ origin, database: 'SuncareClinicMigrationTest', sttApiUi: 'NOT_IMPLEMENTED', results }, null, 2))
  console.log(JSON.stringify(results))
  if (Object.values(results).some(r => r.status !== 'PASS')) process.exitCode = 1
})().catch(error => { console.error(error.message); process.exitCode = 1 })
