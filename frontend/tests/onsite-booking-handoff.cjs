const { chromium, expect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.ONSITE_HANDOFF_FIXTURE)

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    const errors = []
    async function session(token) {
      const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
      await context.addInitScript(value => sessionStorage.setItem('suncareAccessToken', value), token)
      const page = await context.newPage()
      page.setDefaultTimeout(20000)
      page.setDefaultNavigationTimeout(60000)
      page.on('pageerror', error => errors.push(error.message))
      await page.goto(f.url, { waitUntil: 'domcontentloaded' })
      return { context, page }
    }
    const { context, page } = await session(f.patientToken)
    let release
    const pending = new Promise(resolve => { release = resolve })
    await page.route('**/api/appointments/onsite/options', async route => { await pending; await route.abort('failed') })
    await page.getByRole('button', { name: 'Tìm lịch khám', exact: true }).click()
    await expect(page.getByText('Đang tải tiêu chí tìm lịch...', { exact: true })).toBeVisible()
    release()
    await expect(page.getByRole('alert')).toBeVisible()
    await page.unroute('**/api/appointments/onsite/options')
    await page.getByRole('button', { name: 'Tải lại', exact: true }).click()
    await page.locator('#onsite-specialty').selectOption(String(f.specialtyId))
    await page.locator('[aria-controls="onsite-date-range-panel"]').click()
    await page.getByLabel('Ngày bắt đầu', { exact: true }).fill(f.date)
    await page.getByLabel('Ngày kết thúc', { exact: true }).fill(f.date)
    await page.getByRole('button', { name: 'Áp dụng', exact: true }).click()
    await page.getByLabel('Tìm theo bác sĩ', { exact: true }).fill('R08_NO_MATCH_' + f.specialtyId)
    await expect(page.getByText('Không tìm thấy lịch còn chỗ phù hợp với các tiêu chí đã chọn.', { exact: true })).toBeVisible()
    await page.getByLabel('Tìm theo bác sĩ', { exact: true }).fill(f.doctorName)
    await page.getByRole('button', { name: 'Xem lịch', exact: true }).click()
    await page.getByRole('button').filter({ hasText: 'Chọn buổi' }).click()
    await page.getByLabel('Triệu chứng / lý do khám', { exact: false }).fill(f.symptoms)
    await page.getByRole('button', { name: 'Tiếp tục đặt lịch', exact: true }).click()
    const bookedResponse = page.waitForResponse(response => response.url().endsWith('/api/appointments/onsite/bookings') && response.request().method() === 'POST')
    await page.getByRole('button', { name: 'Xác nhận đặt lịch', exact: true }).click()
    const response = await bookedResponse
    assert.equal(response.status(), 201)
    const booking = await response.json()
    assert.equal(booking.appointmentStatus, 'BOOKED')
    assert.equal(booking.encounterStatus, 'PLANNED')
    const retry = await context.request.post(f.url + '/api/appointments/onsite/bookings', {
      headers: { Authorization: `Bearer ${f.patientToken}`, 'Idempotency-Key': response.request().headers()['idempotency-key'] },
      data: response.request().postDataJSON()
    })
    assert.equal(retry.status(), 200)
    const replay = await retry.json()
    assert.equal(replay.appointmentId, booking.appointmentId)
    assert.equal(replay.encounterId, booking.encounterId)
    assert.equal(replay.replayed, true)
    await expect(page.getByText('Đặt lịch thành công', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'Lịch hẹn của tôi', exact: true }).click()
    await page.getByRole('button', { name: `Xem chi tiết lịch ${booking.appointmentCode}`, exact: true }).click()
    await expect(page.getByText(f.symptoms, { exact: true })).toBeVisible()
    async function request(url, token, method = 'GET', data) {
      return context.request.fetch(f.url + url, { method, headers: { Authorization: `Bearer ${token}` }, ...(data ? { data } : {}) })
    }
    assert.equal((await request(`/api/patient/appointments/${booking.appointmentId}`, f.otherPatientToken)).status(), 404)
    assert.equal((await context.request.get(f.url + `/api/doctor/appointments/${booking.appointmentId}`)).status(), 401)
    assert.equal((await request(`/api/doctor/appointments/${booking.appointmentId}`, f.otherDoctorToken)).status(), 404)
    const start = `/api/doctor/encounters/${booking.encounterId}/start`
    assert.equal((await request(start, f.patientToken, 'POST', { presenceConfirmed: true })).status(), 403)
    assert.equal((await request(start, f.otherDoctorToken, 'POST', { presenceConfirmed: true })).status(), 404)
    const doctor = await session(f.doctorToken)
    let failSymptomReads = true
    await doctor.page.route(`**/api/doctor/appointments/${booking.appointmentId}`, async route => {
      if (failSymptomReads) await route.abort('failed')
      else await route.continue()
    })
    await doctor.page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await doctor.page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
    await doctor.page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(booking.encounterCode)
    await doctor.page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${booking.encounterCode} của `) }).click()
    const selfReported = doctor.page.getByRole('region', { name: 'Triệu chứng khai khi đặt lịch', exact: true })
    await expect(selfReported.getByRole('alert')).toBeVisible()
    failSymptomReads = false
    await selfReported.getByRole('button', { name: 'Thử lại triệu chứng', exact: true }).click()
    await expect(doctor.page.getByText(f.symptoms, { exact: true })).toBeVisible()
    const begin = doctor.page.getByRole('button', { name: 'Bắt đầu khám và chốt thông tin', exact: true })
    await expect(begin).toBeDisabled()
    await doctor.page.getByLabel('Tôi xác nhận người bệnh đã có mặt và đã kiểm tra tiền sử/dị ứng.', { exact: true }).check()
    const startedResponse = doctor.page.waitForResponse(response => response.url().endsWith(start) && response.request().method() === 'POST')
    await begin.click()
    const started = await startedResponse
    assert.equal(started.status(), 200)
    assert.equal((await started.json()).status, 'IN_PROGRESS')
    await doctor.page.reload()
    await doctor.page.getByRole('button', { name: 'Khám trực tiếp', exact: true }).click()
    await doctor.page.getByLabel('Ngày khám', { exact: true }).fill(f.date)
    await doctor.page.getByLabel('Tìm bệnh nhân hoặc lượt khám', { exact: true }).fill(booking.encounterCode)
    await doctor.page.getByRole('button', { name: new RegExp(`^Xem chi tiết lượt khám ${booking.encounterCode} của `) }).click()
    await expect(doctor.page.getByText(f.symptoms, { exact: true })).toBeVisible()
    for (const [name, screen] of [['patient', page], ['doctor', doctor.page]]) {
      for (const width of [320, 375, 768, 1280]) {
        await screen.setViewportSize({ width, height: 1000 })
        assert.ok(await screen.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `${name} overflow ${width}`)
        await screen.screenshot({ path: path.join(f.output, `r08weba-${name}-${width}.png`), fullPage: true })
      }
    }
    assert.deepEqual(errors, [])
    console.log('PASS patient booking -> assigned doctor start; real API/SQL; symptoms/reload/ownership/loading/error/empty/success; 4 widths')
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
