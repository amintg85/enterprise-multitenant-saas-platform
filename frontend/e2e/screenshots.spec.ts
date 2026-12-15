import { expect, test } from '@playwright/test'
import { login } from './helpers'

// Documentation screenshots: `SCREENSHOTS=1 npx playwright test screenshots` writes docs/screenshots/*.png
test.skip(!process.env.SCREENSHOTS, 'set SCREENSHOTS=1 to capture documentation screenshots')
test.setTimeout(120_000) // each capture waits for chart animations to finish

const OUT = process.env.SCREENSHOT_DIR ?? '../docs/screenshots'
const settle = async (page: import('@playwright/test').Page) => {
  await page.waitForLoadState('networkidle')
  await page.evaluate(() => document.fonts.ready)
  await page.waitForTimeout(2000) // chart entry animations run for 1.5 s
  await expect(page.getByRole('heading', { level: 1 }).first()).toBeVisible()
  await expect(page.getByText(/could not reach the server|something went wrong|page not found/i)).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
}

/** Captures the whole page by growing the viewport, so the fixed sidebar spans the image too. */
const capture = async (page: import('@playwright/test').Page, name: string) => {
  const size = page.viewportSize()!
  const height = await page.evaluate(() => document.documentElement.scrollHeight)
  await page.setViewportSize({ width: size.width, height: Math.max(size.height, height) })
  await settle(page)
  await page.screenshot({ path: `${OUT}/${name}.png` })
  await page.setViewportSize(size)
}

for (const theme of ['light', 'dark'] as const) {
  test(`tenant screens (${theme})`, async ({ page }) => {
    await page.emulateMedia({ colorScheme: theme })
    await login(page, 'owner@lumen.example')
    await expect(page.locator('.recharts-surface').first()).toBeVisible()
    await settle(page)
    await capture(page, `dashboard-${theme}`)
    if (theme === 'dark') return
    for (const [path, name] of [
      ['/analytics', 'analytics'],
      ['/customers', 'customers'],
      ['/invoices?status=OVERDUE', 'invoices-overdue'],
      ['/team', 'team'],
      ['/billing', 'billing'],
      ['/audit', 'audit-log'],
    ] as const) {
      await page.goto(path)
      await settle(page)
      await capture(page, name)
    }
    await page.goto('/customers')
    await page.getByRole('table', { name: 'Customers' }).getByRole('row').nth(1).getByRole('link').click()
    await settle(page)
    await capture(page, 'customer-detail')
  })
}

test('platform admin screens', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' })
  await login(page, 'superadmin@nimbus.dev')
  await settle(page)
  await capture(page, 'admin-overview-dark')
  await page.emulateMedia({ colorScheme: 'light' })
  await page.goto('/admin/tenants')
  await settle(page)
  await capture(page, 'admin-tenants')
})

test('sign-in and mobile layout', async ({ page }) => {
  await page.goto('/login')
  await settle(page)
  await page.screenshot({ path: `${OUT}/login.png` })
  await page.setViewportSize({ width: 390, height: 844 })
  await login(page, 'owner@lumen.example')
  await settle(page)
  await capture(page, 'dashboard-mobile')
})
