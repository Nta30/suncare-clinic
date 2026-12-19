const { chromium, expect: baseExpect } = require(process.env.SUNCARE_PLAYWRIGHT_TEST || 'playwright/test')
const expect = baseExpect.configure({ timeout: 20000 })
const assert = require('node:assert/strict')
const path = require('node:path')
const f = JSON.parse(process.env.CHANGE_PASSWORD_FIXTURE)

;(async () => {
  const browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
  try {
    for (const account of f.accounts) {
      const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
      const page = await context.newPage()
      const errors = []
      page.on('pageerror', error => errors.push(error.message))
      const nav = page.locator('header nav')
      await page.goto(f.url)
      await nav.getByRole('button', { name: 'Đăng nhập', exact: true }).click()
      async function login(password) {
        await page.getByLabel('Tên đăng nhập', { exact: true }).fill(account.login)
        await page.getByLabel('Mật khẩu', { exact: true }).fill(password)
        await page.locator('form').getByRole('button', { name: 'Đăng nhập', exact: true }).click()
        await expect(nav.getByRole('button', { name: 'Tài khoản', exact: true })).toBeVisible()
      }
      await login(f.oldPassword)
      if (account.role === 'DEPARTMENT_HEAD') {
        await page.getByLabel('Portal đang sử dụng', { exact: true }).selectOption('head')
        await expect(page.locator('#head-dashboard-title')).toBeVisible()
      }
      const oldToken = await page.evaluate(() => sessionStorage.getItem('suncareAccessToken'))
      const another = await context.request.post(`${f.url}/api/auth/login`, { data: { loginName: account.login, password: f.oldPassword } })
      assert.equal(another.status(), 200)
      const secondToken = (await another.json()).accessToken
      await nav.getByRole('button', { name: 'Tài khoản', exact: true }).click()
      const section = page.getByRole('region', { name: 'Đổi mật khẩu', exact: true })
      await expect(section).toBeVisible()
      const current = section.getByLabel('Mật khẩu hiện tại', { exact: false })
      const next = section.locator('[name="newPassword"]')
      const confirm = section.getByLabel('Xác nhận mật khẩu mới', { exact: false })
      const submit = section.getByRole('button', { name: 'Cập nhật mật khẩu', exact: true })
      await current.fill('wrong-password')
      await next.fill(f.newPassword)
      await confirm.fill(f.newPassword)
      await submit.click()
      await expect(section.getByRole('alert')).toHaveText('Mật khẩu hiện tại không đúng.')
      await current.fill(f.oldPassword)
      await confirm.fill('mismatched-password')
      await submit.click()
      await expect(section.getByRole('alert')).toHaveText('Xác nhận mật khẩu mới không khớp.')
      await confirm.fill(f.newPassword)
      await section.getByLabel('Hiển thị mật khẩu').check()
      await expect(current).toHaveAttribute('type', 'text')
      await section.getByLabel('Hiển thị mật khẩu').uncheck()
      await expect(current).toHaveAttribute('type', 'password')
      if (account.role === 'SYSTEM_ADMIN') {
        await page.route('**/api/auth/change-password', route => route.abort('failed'))
        await submit.click()
        await expect(section.getByRole('alert')).not.toHaveText('Xác nhận mật khẩu mới không khớp.')
        await expect(submit).toBeEnabled()
        await page.unroute('**/api/auth/change-password')
        // Screenshots contain no password values.
        await current.clear(); await next.clear(); await confirm.clear()
        for (const width of [320, 375, 768, 1280]) {
          await page.setViewportSize({ width, height: 1000 })
          await section.scrollIntoViewIfNeeded()
          await section.screenshot({ path: path.resolve(`target/change-password-${width}.png`) })
          const overflow = await page.evaluate(() => [...document.querySelectorAll('body *')]
            .filter(element => element.getBoundingClientRect().right > innerWidth + 1)
            .map(element => ({ tag: element.tagName, classes: String(element.className), width: element.getBoundingClientRect().width })))
          if (overflow.length) console.error(JSON.stringify({ viewport: width, overflow }))
          assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `Overflow ${width}`)
        }
        await current.fill(f.oldPassword); await next.fill(f.newPassword); await confirm.fill(f.newPassword)
      }
      await submit.click()
      await expect(page.getByRole('status').filter({ hasText: 'Đã đổi mật khẩu thành công.' })).toBeVisible()
      assert.equal(await page.evaluate(() => sessionStorage.getItem('suncareAccessToken')), null)
      for (const token of [oldToken, secondToken]) {
        const response = await context.request.get(`${f.url}/api/auth/me`, { headers: { Authorization: `Bearer ${token}` } })
        assert.equal(response.status(), 401)
      }
      const oldLogin = await context.request.post(`${f.url}/api/auth/login`, { data: { loginName: account.login, password: f.oldPassword } })
      assert.equal(oldLogin.status(), 401)
      await login(f.newPassword)
      await nav.getByRole('button', { name: 'Tài khoản', exact: true }).click()
      await expect(section).toBeVisible()
      await expect(current).toHaveValue('')
      assert.deepEqual(errors, [])
      console.log(`PASS ${account.role}: shared form, validation, change, old tokens revoked, re-login`)
      await context.close()
    }
  } finally { await browser.close() }
})().catch(error => {
  console.error('Change password browser verification failed.')
  console.error((error.stack || '').split('\n').filter(line => /^\s+at .*change-password\.cjs:\d/.test(line)).join('\n'))
  process.exitCode = 1
})
