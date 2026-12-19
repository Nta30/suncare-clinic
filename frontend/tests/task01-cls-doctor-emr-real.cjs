// Continues the actual Test records created through booking/payment/LAB APIs and UI.
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const f = JSON.parse(fs.readFileSync(process.env.SUNCARE_TASK01_SETTINGS, 'utf8'))
const m = JSON.parse(fs.readFileSync(f.manifest, 'utf8'))
assert.equal(f.database, 'SuncareClinicMigrationTest')
assert.equal(new URL(f.url).hostname, '127.0.0.1')
const save = () => fs.writeFileSync(f.manifest, JSON.stringify(m, null, 2))
expect.configure({ timeout: 25000 })

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  const errors = []
  const sessions = []
  let activePage
  try {
    async function session(account) {
      const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
      const page = await context.newPage()
      activePage = page
      page.on('pageerror', e => errors.push(e.message))
      await page.goto(f.url)
      await page.getByRole('button', { name: 'Đăng nhập', exact: true }).first().click()
      await page.getByLabel('Tên đăng nhập', { exact: true }).fill(account.loginName)
      await page.getByLabel('Mật khẩu', { exact: true }).fill(account.password)
      await page.getByRole('button', { name: 'Đăng nhập', exact: true }).last().click()
      await expect(page.getByRole('button', { name: 'Đăng xuất', exact: true })).toBeVisible()
      const token = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
      const entry = { context, page, headers: { Authorization: `Bearer ${token}` } }
      sessions.push(entry)
      return entry
    }
    const doctor = await session(f.accounts.doctor)
    const { page, context, headers } = doctor
    const eid = m.booking.encounterId
    const root = `${f.url}/api/doctor/encounters/${eid}`
    async function api(suffix, method = 'GET', data, expected = 200) {
      const response = await context.request.fetch(root + suffix, { method, headers: { ...headers, 'Idempotency-Key': crypto.randomUUID() }, ...(data ? { data } : {}) })
      assert.equal(response.status(), expected, `${method} ${suffix}: ${await response.text()}`)
      return response.json()
    }
    async function open() {
      await page.goto(f.url)
      await page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
      await page.getByLabel('Ngày khám', { exact: true }).fill(m.date)
      await page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(m.booking.encounterCode)
      await page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${m.booking.encounterCode} của `) }).click()
      await expect(page.getByRole('tab', { name: 'Cận lâm sàng', exact: true })).toBeVisible()
    }
    await open()
    let rows = await api('/clinical-results')
    if (rows.some(row => !row.review)) await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveCount(0)
    for (let index = 0; index < m.orders.length; index++) {
      const order = m.orders[index]
      const summary = rows.find(row => row.resultId === order.resultId)
      assert(summary?.current)
      if (!summary.review) {
        await page.getByRole('tab', { name: 'Cận lâm sàng', exact: true }).click()
        await page.getByRole('region', { name: 'Kết quả và review CLS', exact: true }).getByRole('listitem').filter({ hasText: order.code })
          .getByRole('button', { name: 'Xem kết quả · phiên bản 1', exact: true }).click()
        const detail = page.getByRole('region', { name: 'Chi tiết kết quả CLS', exact: true })
        await detail.getByLabel('Nhận xét review *', { exact: true }).fill(`DEMO TASK01: Đã xem kết quả phiên bản 1 của ${order.code}; nội dung mô phỏng phục vụ kiểm thử.`)
        const reviewing = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/clinical-results/${order.resultId}/review`))
        await detail.getByRole('button', { name: 'Lưu review kết quả', exact: true }).click()
        const response = await reviewing
        assert.equal(response.status(), 200)
        const review = await response.json()
        assert.equal(review.resultVersionId, order.resultId)
        assert.equal(review.encounterId, eid)
        order.review = review
        await expect(detail.getByRole('region', { name: 'Review đã lưu', exact: true })).toBeVisible()
        rows = await api('/clinical-results')
        if (rows.some(row => !row.review)) {
          await expect(page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true })).toHaveCount(0)
          const denied = await api('/start', 'POST', { presenceConfirmed: true }, 409)
          assert.equal(denied.code, 'CLINICAL_TREATMENT_NOT_READY')
          m.checks.partialReviewKeepsTreatmentLocked = true
        }
        save()
      } else order.review = summary.review
    }
    assert(rows.every(row => row.current && row.review?.resultVersionId === row.resultId && row.review.encounterId === eid))
    const prior = await api('')
    if (prior.encounter.status === 'WAITING_CLS') {
      const resume = page.getByRole('region', { name: 'Tiếp tục lượt khám', exact: true })
      await resume.getByRole('checkbox').check()
      const resuming = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/encounters/${eid}/start`))
      await resume.getByRole('button', { name: 'Tiếp tục khám', exact: true }).click()
      assert.equal((await resuming).status(), 200)
      const resumed = await api('')
      assert.equal(resumed.encounter.status, 'IN_PROGRESS')
      assert.deepEqual(resumed.snapshot, prior.snapshot)
    }
    m.checks.webReviewAllCurrentVersions = true
    m.stage = 'REVIEWED_RESUMED'
    save()
    await page.getByRole('tab', { name: 'Chẩn đoán và điều trị', exact: true }).click()
    let clinical = await api('/clinical')
    if (!clinical.diagnoses.some(d => d.diagnosisType === 'FINAL')) {
      const denied = await api('/complete', 'POST', { completionConfirmed: true }, 409)
      assert.equal(denied.code, 'FINAL_DIAGNOSIS_REQUIRED')
      const diagnosis = page.getByRole('region', { name: 'Chẩn đoán xác định', exact: true })
      await diagnosis.getByLabel('Tìm mã hoặc tên bệnh', { exact: true }).fill('J06.9')
      await diagnosis.getByRole('list', { name: 'Kết quả tra cứu ICD', exact: true }).getByRole('button').filter({ hasText: 'J06.9' }).first().click()
      await diagnosis.getByLabel('Diễn giải chẩn đoán *', { exact: true }).fill('Viêm đường hô hấp trên cấp (dữ liệu mô phỏng DEMO TASK01).')
      await diagnosis.getByLabel('Chẩn đoán chính', { exact: true }).check()
      const diagnosing = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/encounters/${eid}/clinical/diagnoses`))
      await diagnosis.getByRole('button', { name: 'Thêm chẩn đoán', exact: true }).click()
      assert.equal((await diagnosing).status(), 200)
    }
    await page.getByRole('tabpanel', { name: 'Chẩn đoán và điều trị', exact: true }).getByLabel('Hướng xử trí và điều trị', { exact: true }).fill('Điều trị triệu chứng, theo dõi. Nội dung DEMO TASK01 mô phỏng phục vụ kiểm thử.')
    await page.getByLabel('Tư vấn và hẹn tái khám', { exact: true }).fill('DEMO TASK01: Theo dõi triệu chứng; nội dung mô phỏng, không dùng cho điều trị thực tế.')
    const savingNotes = page.waitForResponse(r => r.request().method() === 'PUT' && r.url().endsWith(`/encounters/${eid}/clinical/notes`))
    await page.getByRole('button', { name: 'Lưu hồ sơ khám', exact: true }).click()
    assert.equal((await savingNotes).status(), 200)
    let documents = await api('/prescriptions')
    if (!documents.length) {
      await page.getByRole('button', { name: 'Tạo đơn thuốc', exact: true }).click()
      await page.getByLabel('Tìm kiếm thuốc', { exact: true }).fill('SCG-C0343310944A97EE')
      await page.getByRole('option').filter({ hasText: 'SCG-C0343310944A97EE' }).click()
      const editor = page.getByRole('form', { name: 'Kê thuốc đã chọn', exact: true })
      await editor.getByLabel('Liều mỗi lần *', { exact: true }).fill('1')
      await editor.getByLabel('Đường dùng *', { exact: true }).fill('Uống (DEMO)')
      await editor.getByLabel('Tần suất sử dụng *', { exact: true }).fill('2 lần/ngày (DEMO)')
      await editor.getByLabel('Số ngày điều trị *', { exact: true }).fill('3')
      await editor.getByLabel('Số lượng thuốc *', { exact: true }).fill('6')
      await editor.getByRole('button', { name: 'Thêm thuốc vào đơn', exact: true }).click()
      await page.getByLabel('Lời dặn chung của bác sĩ', { exact: true }).fill('ĐƠN DEMO TASK01 — dữ liệu mô phỏng kiểm thử phần mềm, không dùng điều trị.')
      const saving = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/encounters/${eid}/prescriptions`))
      await page.getByRole('button', { name: 'Lưu đơn thuốc', exact: true }).click()
      assert.equal((await saving).status(), 200)
      documents = await api('/prescriptions')
    }
    let prescription = documents[0]
    m.prescription = prescription
    save()
    if (prescription.status === 'DRAFT') {
      const denied = await api('/complete', 'POST', { completionConfirmed: true }, 409)
      assert.equal(denied.code, 'DRAFT_PRESCRIPTION_EXISTS')
      await expect(page.getByRole('button', { name: 'Xem / in đơn thuốc', exact: true })).toHaveCount(0)
      await page.getByRole('button', { name: 'Phát hành đơn thuốc', exact: true }).click()
      const issuing = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/prescriptions/${prescription.id}/issue`))
      await page.getByRole('button', { name: 'Xác nhận phát hành', exact: true }).click()
      assert.equal((await issuing).status(), 200)
      const issued = (await api('/prescriptions'))[0]
      assert.equal(issued.status, 'ISSUED')
      assert.deepEqual(issued.items, prescription.items)
      prescription = issued
    }
    m.prescription = prescription
    m.checks.webFinalTreatmentPrescription = true
    save()
    async function printDocument(kind, expectedText) {
      await page.getByRole('button', { name: `Xem / in ${kind}`, exact: true }).click()
      const dialog = page.getByRole('dialog', { name: `Bản in ${kind}`, exact: true })
      await expect(dialog).toContainText(m.booking.encounterCode)
      await expect(dialog).toContainText(expectedText)
      const paper = page.locator('[data-suncare-clinical-paper]')
      await page.emulateMedia({ media: 'print' })
      await expect(paper).toBeVisible()
      await expect(paper).toContainText(expectedText)
      const filename = kind === 'đơn thuốc' ? 'task01-prescription.pdf' : 'task01-diagnosis.pdf'
      const pdf = await page.pdf({ path: path.join(f.output, filename), format: 'A4', printBackground: true })
      assert(pdf.subarray(0, 4).toString() === '%PDF' && pdf.length > 10000)
      await page.emulateMedia({ media: 'screen' })
      for (const width of [320, 375, 768, 1280]) {
        await page.setViewportSize({ width, height: 1000 })
        assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
        assert(await dialog.evaluate(element => element.scrollWidth <= element.clientWidth + 1))
        await page.screenshot({ path: path.join(f.output, `task01-print-${kind === 'đơn thuốc' ? 'rx' : 'diagnosis'}-${width}.png`), fullPage: true })
      }
      await dialog.getByRole('button', { name: 'Đóng bản in', exact: true }).click()
      await expect(dialog).not.toBeVisible()
      await page.setViewportSize({ width: 1280, height: 1000 })
    }
    await printDocument('phiếu chẩn đoán', 'J06.9')
    await printDocument('đơn thuốc', prescription.code)
    m.checks.webPrintDiagnosisAndIssuedPrescription = true
    m.stage = 'PRINTED'
    save()
    if ((await api('')).encounter.status !== 'COMPLETED') {
      await page.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
      const dialog = page.getByRole('dialog', { name: 'Hoàn tất lượt khám', exact: true })
      await expect(dialog.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true })).toBeEnabled()
      const completing = page.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith(`/encounters/${eid}/complete`))
      await dialog.getByRole('button', { name: 'Hoàn tất lượt khám', exact: true }).click()
      assert.equal((await completing).status(), 200)
    }
    const completed = await api('')
    assert.equal(completed.encounter.status, 'COMPLETED')
    assert.equal(completed.encounter.appointmentStatus, 'COMPLETED')
    assert((await api('/complete', 'POST', { completionConfirmed: true })).replayed)
    assert((await api('/clinical/print-detail')).diagnoses.every(d => d.diagnosisType === 'FINAL'))
    m.checks.webCompleteAndReplay = true
    m.stage = 'COMPLETED'
    save()
    const patient = await session(f.accounts.patient)
    await patient.page.getByRole('button', { name: 'Lịch sử khám', exact: true }).click()
    await patient.page.goto(`${f.url}/#medical-records?encounter=${eid}&tab=overview`)
    await expect(patient.page.locator('main')).toContainText(m.booking.encounterCode)
    await patient.page.getByRole('tab', { name: 'Chẩn đoán', exact: true }).click()
    await expect(patient.page.getByRole('tabpanel')).toContainText('J06.9')
    await patient.page.getByRole('tab', { name: 'Kết quả CLS', exact: true }).click()
    await expect(patient.page.getByRole('tabpanel')).toContainText('Tổng phân tích tế bào máu ngoại vi')
    await expect(patient.page.getByRole('tabpanel')).toContainText('Chụp X-quang ngực thẳng')
    await patient.page.getByRole('tab', { name: 'Đơn thuốc', exact: true }).click()
    await expect(patient.page.getByRole('tabpanel')).toContainText(prescription.code)
    for (const width of [320, 375, 768, 1280]) {
      await patient.page.setViewportSize({ width, height: 1000 })
      assert(await patient.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
      await patient.page.screenshot({ path: path.join(f.output, `task01-patient-emr-${width}.png`), fullPage: true })
    }
    const record = await patient.context.request.get(`${f.url}/api/patient/medical-records/${eid}`, { headers: patient.headers })
    assert.equal(record.status(), 200)
    const text = await record.text()
    assert(text.includes(m.booking.encounterCode) && text.includes(prescription.code))
    m.checks.patientEmrWebAndApi = true
    m.stage = 'EMR_VERIFIED'
    save()
    assert.deepEqual(errors, [])
    console.log('PASS actual Web: review both current versions/partial gate/resume/FINAL/treatment/issued prescription/A4 PDFs/Complete/replay/Patient EMR; 4 responsive widths; zero pageerror')
  } catch (error) {
    if (activePage) await activePage.screenshot({ path: path.join(f.output, 'task01-doctor-emr-failure.png'), fullPage: true }).catch(() => {})
    throw error
  } finally {
    for (const session of sessions) await session.context.request.post(`${f.url}/api/auth/logout`, { headers: session.headers }).catch(() => {})
    await browser.close()
  }
})().catch(error => { console.error(error); process.exitCode = 1 })
