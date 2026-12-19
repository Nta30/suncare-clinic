const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const assert = require('node:assert/strict')
const f = JSON.parse(process.env.WORKFLOW_FIXTURE)

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
    await context.addInitScript(token => { if (!sessionStorage.getItem('suncareAccessToken')) sessionStorage.setItem('suncareAccessToken', token) }, f.token)
    const page = await context.newPage()
    page.setDefaultTimeout(30000)
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    async function api(id, suffix, method = 'GET', data, token = f.token) {
      const response = await context.request.fetch(`${f.url}/api/doctor/encounters/${id}${suffix}`, {
        method, headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': crypto.randomUUID() }, ...(data ? { data } : {})
      })
      assert.equal(response.status(), 200, `${method} ${suffix}: ${await response.text()}`)
      return response.json()
    }
    async function open(code) {
      await page.goto(f.url)
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(code)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${code} của `) }).click()
    }
    const tabs = () => page.getByRole('tablist', { name: 'Các mục trong lượt khám' }).getByRole('tab')
    await open(f.noneCode)
    await expect(tabs()).toHaveText(['Khám lâm sàng', 'Chẩn đoán và điều trị', 'Viện phí'])
    await page.getByRole('tabpanel', { name: 'Khám lâm sàng', exact: true }).getByLabel('Lý do vào khám').fill('Workflow saved DEMO')
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toBeDisabled()
    await page.getByRole('button', { name: 'Lưu hồ sơ khám', exact: true }).click()
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toBeEnabled()
    await open(f.noneCode)
    await expect(page.getByRole('tabpanel', { name: 'Khám lâm sàng', exact: true }).getByLabel('Lý do vào khám')).toHaveValue('Workflow saved DEMO')
    await page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true }).click()
    await api(f.none, '/clinical/diagnoses', 'POST', { diagnosisConceptId: f.diagnosisConceptId, description: 'DEMO final', diagnosisType: 'FINAL', isPrimary: true })
    await page.getByRole('tab', { name: 'Viện phí', exact: true }).click()
    const draft = await api(f.none, '/invoices', 'POST')
    await api(f.none, `/invoices/${draft.id}/issue`, 'POST', { version: draft.version })
    const paid = await context.request.post(`${f.url}/api/cashier/invoices/${draft.id}/cash-payments`, {
      headers: { Authorization: `Bearer ${f.cashierToken}`, 'Idempotency-Key': crypto.randomUUID() }, data: { amount: 500000 }
    })
    assert.equal(paid.status(), 200)
    await api(f.none, '/complete', 'POST', { completionConfirmed: true })
    assert.equal((await api(f.none, '/invoices')).length, 1)

    await open(f.clsCode)
    await expect(tabs()).toHaveText(['Khám lâm sàng', 'Cận lâm sàng'])
    await expect(page.getByRole('tab', { name: 'Cận lâm sàng', exact: true })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveCount(0)
    for (let index = 0; index < f.results.length; index++) {
      await page.getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).nth(index).click()
      const detail = page.getByRole('region', { name: 'Chi tiết kết quả CLS', exact: true })
      await detail.getByLabel('Nhận xét review *', { exact: true }).fill(`Review DEMO ${index}`)
      await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
      await expect(detail.getByRole('region', { name: 'Review đã lưu' })).toBeVisible()
      if (index === 0) {
        await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveCount(0)
        await open(f.clsCode)
      }
    }
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toBeVisible({ timeout: 20000 })
    await expect(page.getByRole('tab', { name: 'Viện phí', exact: true })).toHaveCount(0)
    await open(f.clsCode)
    const resume = page.getByRole('region', { name: 'Tiếp tục lượt khám', exact: true })
    await resume.getByRole('checkbox').check()
    await resume.getByRole('button', { name: 'Tiếp tục khám', exact: true }).click()
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveAttribute('aria-selected', 'true')
    await open(f.clsCode)
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveAttribute('aria-selected', 'true')
    const login = await context.request.post(`${f.url}/api/auth/login`, { data: { loginName: f.loginName, password: f.password } })
    assert.equal(login.status(), 200)
    f.token = (await login.json()).accessToken
    await page.evaluate(token => sessionStorage.setItem('suncareAccessToken', token), f.token)
    await open(f.clsCode)
    await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveAttribute('aria-selected', 'true')
    for (const width of [320, 375, 768, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `overflow at ${width}`)
    }
    await api(f.cls, '/clinical/diagnoses', 'POST', { diagnosisConceptId: f.diagnosisConceptId, description: 'DEMO final after review', diagnosisType: 'FINAL', isPrimary: true })
    await api(f.cls, '/complete', 'POST', { completionConfirmed: true })
    assert.equal((await api(f.cls, '/invoices')).length, 2)
    assert.deepEqual(errors, [])
    console.log('PASS: both branches, dirty notes, paid invoice removal, all-result reviews, resume, reload, completion and invoice counts')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exit(1) })
