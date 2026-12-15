import { expect, test } from '@playwright/test'
import { deleteOrganization, expectHealthy, login, register, unique, watch } from './helpers'

test.beforeEach(({ page }) => watch(page))
test.afterEach(({ page }) => expectHealthy(page))

test.describe('authentication', () => {
  test('rejects a wrong password and signs in with the right one', async ({ page }) => {
    await page.goto('/login')
    await page.getByLabel('Email').fill('owner@lumen.example')
    await page.getByLabel('Password', { exact: true }).fill('not-the-password-1')
    await page.getByRole('button', { name: 'Sign in' }).click()
    await expect(page.getByRole('alert')).toContainText(/invalid email or password/i)

    await login(page, 'owner@lumen.example')
    await expect(page.getByRole('heading', { name: /welcome back, maya/i })).toBeVisible()
  })

  test('session survives a reload (refresh cookie) and ends on sign out', async ({ page }) => {
    await login(page, 'owner@lumen.example')
    await page.reload()
    await expect(page.getByRole('heading', { name: /welcome back/i })).toBeVisible()
    await page.getByRole('button', { name: /account menu/i }).click()
    await page.getByRole('menuitem', { name: /sign out/i }).click()
    await expect(page).toHaveURL(/\/login/)
    await page.goto('/customers')
    await expect(page).toHaveURL(/\/login/)
  })

  test('registers a new organization', async ({ page }) => {
    const { organization } = await register(page, 'Erin Tester', 'e2e')
    await expect(page.getByText(/trial/i).first()).toBeVisible()
    await expect(page).toHaveTitle('Dashboard · Nimbus')
    await deleteOrganization(page, organization)
  })
})

test.describe('tenant workspace', () => {
  test('dashboard shows real KPIs and charts', async ({ page }) => {
    await login(page, 'owner@lumen.example')
    const kpis = page.getByRole('region', { name: 'Key metrics' })
    await expect(kpis.getByText('Monthly recurring revenue')).toBeVisible()
    await expect(kpis.getByText(/\$\d/).first()).toBeVisible()
    await expect(page.locator('.recharts-surface').first()).toBeVisible()
    // Every chart has a table view
    await page.getByRole('button', { name: 'Show MRR trend as table' }).click()
    await expect(page.getByRole('columnheader', { name: 'MRR' })).toBeVisible()
  })

  test('customer lifecycle: create, subscribe, invoice, mark paid, delete', async ({ page }) => {
    const name = unique('Acme')
    await login(page, 'owner@lumen.example')
    await page.getByRole('link', { name: 'Customers' }).click()
    await expect(page.getByRole('table', { name: 'Customers' })).toBeVisible()

    await page.getByRole('button', { name: 'Add customer' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Name').fill(name)
    await dialog.getByLabel('Email').fill(`${name.toLowerCase()}@acme.example`)
    await dialog.getByLabel('Company').fill('Acme Corp')
    await dialog.getByLabel('Country').fill('de')
    await dialog.getByRole('button', { name: 'Add customer' }).click()
    await expect(page.getByRole('heading', { name })).toBeVisible()

    await page.getByRole('button', { name: 'Add subscription' }).click()
    const sub = page.getByRole('dialog')
    await sub.getByLabel('Plan name').fill('Pro')
    await sub.getByLabel('Monthly amount (USD)').fill('249')
    await sub.getByRole('button', { name: 'Add subscription' }).click()
    await expect(page.getByText('Pro subscription started')).toBeVisible()
    await expect(page.getByRole('table', { name: 'Subscriptions' }).getByText('$249.00')).toBeVisible()

    await page.getByRole('button', { name: 'Create invoice' }).click()
    await page.getByRole('dialog').getByRole('button', { name: 'Create invoice' }).click()
    await expect(page.getByText(/Invoice INV-\d+ created for \$249\.00/)).toBeVisible()

    await page.getByRole('button', { name: /Actions for invoice INV-/ }).click()
    await page.getByRole('menuitem', { name: 'Mark as paid' }).click()
    await expect(page.getByText(/INV-\d+ marked as paid/)).toBeVisible()
    await expect(page.getByRole('table', { name: 'Invoices' }).locator('tbody').getByText('Paid')).toBeVisible()

    await page.getByRole('button', { name: 'Delete' }).click()
    await page.getByRole('alertdialog').getByRole('button', { name: 'Delete customer' }).click()
    await expect(page).toHaveURL(/\/customers$/)
  })

  test('search and filters are reflected in the URL', async ({ page }) => {
    await login(page, 'owner@lumen.example')
    await page.goto('/invoices')
    await page.getByRole('combobox', { name: 'Statuses' }).click()
    await page.getByRole('option', { name: 'Overdue' }).click()
    await expect(page).toHaveURL(/status=OVERDUE/)
    const rows = page.getByRole('table', { name: 'Invoices' }).getByRole('row')
    await expect(rows.nth(1)).toContainText('Overdue')

    await page.goto('/customers')
    await page.getByRole('searchbox', { name: 'Search customers' }).fill('zzzz-no-match')
    await expect(page.getByText('No customers match these filters')).toBeVisible()
    await expect(page).toHaveURL(/q=zzzz-no-match/)
  })

  test('invite a teammate and accept the invitation as a new user', async ({ page, browser }) => {
    const email = `${unique('invitee')}@example.com`
    await login(page, 'owner@lumen.example')
    await page.goto('/team')
    await page.getByRole('button', { name: 'Invite member' }).click()
    await page.getByRole('dialog').getByLabel('Email').fill(email)
    await page.getByRole('dialog').getByRole('button', { name: 'Send invitation' }).click()
    const link = await page.getByRole('textbox', { name: 'Invitation link' }).inputValue()
    expect(link).toMatch(/\/invite\/[A-Za-z0-9_-]+$/)
    await page.getByRole('button', { name: 'Done' }).click()
    await expect(page.getByRole('table', { name: 'Pending invitations' }).getByText(email)).toBeVisible()

    const other = await browser.newContext({ baseURL: new URL(page.url()).origin })
    const invitee = await other.newPage()
    await invitee.goto(new URL(link).pathname)
    await expect(invitee.getByText('Lumen Health')).toBeVisible()
    await invitee.getByLabel('Your name').fill('Ivy Invitee')
    await invitee.getByLabel('Choose a password').fill('Invited-user-2026')
    await invitee.getByRole('button', { name: 'Accept invitation' }).click()
    await expect(invitee.getByRole('heading', { name: /welcome back, ivy/i })).toBeVisible()
    // MEMBER role: can read, cannot manage the team
    await invitee.goto('/team')
    await expect(invitee.getByRole('button', { name: 'Invite member' })).toHaveCount(0)
    await other.close()

    // Clean up: the new member is removed again so seat counts stay stable across runs.
    await page.reload()
    await page.getByRole('button', { name: 'Manage Ivy Invitee' }).click()
    await page.getByRole('menuitem', { name: /remove from organization/i }).click()
    await page.getByRole('alertdialog').getByRole('button', { name: 'Remove member' }).click()
    await expect(page.getByText(/member removed/i)).toBeVisible()
  })
})

test.describe('authorization', () => {
  test('viewer sees read-only UI and is blocked from restricted pages', async ({ page }) => {
    await login(page, 'viewer@lumen.example')
    await page.goto('/customers')
    await expect(page.getByRole('table', { name: 'Customers' })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Add customer' })).toHaveCount(0)
    await expect(page.getByRole('link', { name: 'Audit log' })).toHaveCount(0)
    await page.goto('/audit')
    await expect(page.getByRole('heading', { name: /don't have access/i })).toBeVisible()
    await page.goto('/admin')
    await expect(page.getByRole('heading', { name: /don't have access/i })).toBeVisible()
  })

  test("one tenant cannot open another tenant's customer", async ({ page }) => {
    await login(page, 'owner@lumen.example')
    await page.goto('/customers')
    await page.getByRole('table', { name: 'Customers' }).getByRole('row').nth(1).getByRole('link').click()
    await expect(page).toHaveURL(/\/customers\/[0-9a-f-]{36}$/)
    const lumenCustomerUrl = new URL(page.url()).pathname

    await page.getByRole('button', { name: /account menu/i }).click()
    await page.getByRole('menuitem', { name: /sign out/i }).click()
    await expect(page).toHaveURL(/\/login/)
    await login(page, 'owner@brightpath.example')
    await page.goto(lumenCustomerUrl)
    await expect(page.getByRole('heading', { name: 'Page not found' })).toBeVisible()
  })
})

test.describe('billing', () => {
  test('demo checkout upgrades the plan through signed webhook events', async ({ page }) => {
    // A fresh organization starts on a Starter trial; upgrade it to Growth.
    const { organization } = await register(page, 'Bill Payer', 'bill')

    await page.goto('/billing')
    await expect(page.getByText('Demo billing')).toBeVisible()
    await page.getByRole('button', { name: 'Switch to Growth' }).click()
    await expect(page).toHaveURL(/\/billing\/checkout\//)
    const originalCheckout = page.url()
    await page.getByRole('link', { name: 'Cancel', exact: true }).click()
    await page.getByRole('button', { name: 'Switch to Growth' }).click()
    await expect(page).toHaveURL(originalCheckout)
    await page.getByRole('button', { name: /confirm demo payment of \$199\.00/i }).click()
    await expect(page).toHaveURL(/\/billing$/)
    await expect(page.getByText(/you're on growth/i)).toBeVisible()
    await expect(page.getByRole('table', { name: 'Nimbus invoices' }).getByText('$199.00')).toBeVisible()
    await page.getByRole('button', { name: 'Cancel subscription' }).click()
    await page.getByRole('alertdialog').getByRole('button', { name: 'Cancel at period end' }).click()
    await expect(page.getByText('Cancellation scheduled', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'Keep my plan' }).click()
    await expect(page.getByRole('button', { name: 'Cancel subscription' })).toBeVisible()
    await deleteOrganization(page, organization)
  })

  test('an abandoned checkout does not block choosing a different plan', async ({ page }) => {
    const { organization } = await register(page, 'Mia Mindchanger', 'switch')
    await page.goto('/billing')
    await page.getByRole('button', { name: 'Switch to Growth' }).click()
    await page.getByRole('link', { name: 'Cancel', exact: true }).click()
    await page.getByRole('button', { name: 'Switch to Enterprise' }).click()
    await page.getByRole('button', { name: /confirm demo payment of \$799\.00/i }).click()
    await expect(page.getByText(/you're on enterprise/i)).toBeVisible()
    await deleteOrganization(page, organization)
  })
})

test.describe('platform admin', () => {
  test('overview, tenant list, suspend and reactivate', async ({ page }) => {
    await login(page, 'superadmin@nimbus.dev')
    await expect(page).toHaveURL(/\/admin$/)
    await expect(page.getByRole('heading', { name: 'Platform overview' })).toBeVisible()
    await expect(page.getByRole('region', { name: 'Platform metrics' }).getByText('Platform MRR')).toBeVisible()

    await page.getByRole('link', { name: 'Tenants', exact: true }).click()
    await page.getByRole('searchbox', { name: 'Search tenants' }).fill('quill')
    await page.getByRole('table', { name: 'Tenants' }).getByRole('link', { name: 'Quill Publishing' }).click()
    await page.getByRole('button', { name: 'Suspend' }).click()
    await page.getByRole('alertdialog').getByLabel(/reason/i).fill('E2E check')
    await page.getByRole('alertdialog').getByRole('button', { name: 'Suspend tenant' }).click()
    await expect(page.getByText(/quill publishing suspended/i)).toBeVisible()
    await page.getByRole('button', { name: 'Reactivate' }).click()
    await expect(page.getByText(/quill publishing reactivated/i)).toBeVisible()

    await page.getByRole('link', { name: "View this tenant's audit trail" }).click()
    await expect(page.getByRole('table', { name: 'Audit events' }).getByText('platform.tenant_suspended').first()).toBeVisible()
  })
})

test('tenant pages fit mobile and desktop in both themes', async ({ page }) => {
  await login(page, 'owner@lumen.example')
  for (const colorScheme of ['light', 'dark'] as const) {
    await page.emulateMedia({ colorScheme })
    for (const width of [390, 1440]) {
      await page.setViewportSize({ width, height: 900 })
      for (const route of ['subscriptions', 'notifications', 'settings']) {
        await page.goto('/' + route)
        await expect(page.getByRole('heading', { level: 1, name: new RegExp(route, 'i') })).toBeVisible()
        await page.evaluate(() => document.fonts.ready)
        expect(await page.evaluate(() => document.documentElement.scrollWidth), route).toBeLessThanOrEqual(width)
      }
    }
  }
})
