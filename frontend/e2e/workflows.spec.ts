import { expect, test, type Page } from '@playwright/test'
import { deleteOrganization, expectHealthy, login, register, unique, watch } from './helpers'

test.beforeEach(({ page }) => watch(page))
test.afterEach(({ page }) => expectHealthy(page))

const choose = async (page: Page, label: string, option: string) => {
  await page.getByRole('dialog').getByRole('combobox', { name: label }).click()
  await page.getByRole('option', { name: option, exact: true }).click()
}

test('a deep link survives sign-in', async ({ page }) => {
  await page.goto('/invoices?status=OVERDUE')
  await expect(page).toHaveURL(/\/login/)
  await page.getByRole('button', { name: 'Owner · Lumen Health' }).click()
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/invoices\?status=OVERDUE/)
})

test('forms validate before and after calling the API', async ({ page }) => {
  const { organization } = await register(page, 'Vera Validator', 'forms')
  await page.goto('/customers')
  await expect(page.getByText('No customers yet')).toBeVisible()
  await page.getByRole('button', { name: 'Add customer' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: 'Add customer' }).click()
  await expect(dialog.getByText('Enter a name')).toBeVisible()
  await expect(dialog.getByText('Enter a valid email address')).toBeVisible()
  await dialog.getByLabel('Name').fill('Nora Northwind')
  await dialog.getByLabel('Email').fill('nora@northwind.example')
  await dialog.getByLabel('Country').fill('1x')
  await dialog.getByRole('button', { name: 'Add customer' }).click()
  await expect(dialog.getByText(/two-letter country code/)).toBeVisible()
  await dialog.getByLabel('Country').fill('ca')
  await dialog.getByRole('button', { name: 'Add customer' }).click()
  await expect(page.getByRole('heading', { name: 'Nora Northwind' })).toBeVisible()

  // Server-side rule: one customer per email.
  await page.goto('/customers')
  await page.getByRole('button', { name: 'Add customer' }).click()
  await dialog.getByLabel('Name').fill('Duplicate')
  await dialog.getByLabel('Email').fill('nora@northwind.example')
  await dialog.getByRole('button', { name: 'Add customer' }).click()
  await expect(dialog.getByText('A customer with this email already exists.')).toBeVisible()
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  await deleteOrganization(page, organization)
})

test('customer edit, subscription status changes and invoice voiding', async ({ page }) => {
  const { organization } = await register(page, 'Ray Records', 'records')
  await page.goto('/customers')
  await page.getByRole('button', { name: 'Add customer' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Name').fill('Harbor Cafe')
  await dialog.getByLabel('Email').fill('ap@harbor.example')
  await dialog.getByRole('button', { name: 'Add customer' }).click()
  await expect(page.getByRole('heading', { name: 'Harbor Cafe' })).toBeVisible()

  await page.getByRole('button', { name: 'Edit' }).click()
  await dialog.getByLabel('Company').fill('Harbor Group')
  await dialog.getByLabel('Notes').fill('Prefers quarterly reviews')
  await dialog.getByRole('button', { name: 'Save changes' }).click()
  await expect(page.getByText('Prefers quarterly reviews')).toBeVisible()

  await page.getByRole('button', { name: 'Add subscription' }).click()
  await dialog.getByLabel('Plan name').fill('Basic')
  await dialog.getByLabel('Monthly amount (USD)').fill('12.345')
  await dialog.getByRole('button', { name: 'Add subscription' }).click()
  await expect(dialog.getByText(/amount like 49/)).toBeVisible()
  await dialog.getByLabel('Monthly amount (USD)').fill('99')
  await choose(page, 'Status', 'Trialing')
  await dialog.getByRole('button', { name: 'Add subscription' }).click()
  const subscriptions = page.getByRole('table', { name: 'Subscriptions' })
  await expect(subscriptions.getByText('Trialing')).toBeVisible()
  for (const [action, result] of [['Convert to active', 'Active'], ['Mark past due', 'Past due'], ['Mark active (recovered)', 'Active'], ['Cancel subscription', 'Canceled']] as const) {
    await page.getByRole('button', { name: 'Actions for Basic' }).click()
    await page.getByRole('menuitem', { name: action }).click()
    await expect(subscriptions.locator('tbody').getByText(result, { exact: true }).first()).toBeVisible()
  }
  await expect(page.getByText('Churned').first()).toBeVisible()

  await page.getByRole('button', { name: 'Create invoice' }).click()
  await dialog.getByLabel('Amount (USD)').fill('40')
  await dialog.getByRole('button', { name: 'Create invoice' }).click()
  await page.getByRole('button', { name: /Actions for invoice INV-/ }).click()
  await page.getByRole('menuitem', { name: 'Void invoice' }).click()
  await expect(page.getByRole('table', { name: 'Invoices' }).getByText('Void', { exact: true })).toBeVisible()
  await deleteOrganization(page, organization)
})

test('sorting, paging and the command palette', async ({ page }) => {
  await login(page, 'owner@lumen.example')
  await page.goto('/customers')
  const table = page.getByRole('table', { name: 'Customers' })
  await table.getByRole('button', { name: 'Customer', exact: true }).click()
  await expect(page).toHaveURL(/sort=name%2Cdesc/)
  await table.getByRole('button', { name: 'Customer', exact: true }).click()
  await expect(page).toHaveURL(/sort=name%2Casc/)
  await expect(table.getByRole('columnheader', { name: 'Customer' })).toHaveAttribute('aria-sort', 'ascending')
  await page.getByRole('button', { name: 'Next page' }).click()
  await expect(page.getByText('Page 2 of')).toBeVisible()
  await page.getByRole('button', { name: 'Previous page' }).click()
  await expect(page.getByText('Page 1 of')).toBeVisible()

  await page.keyboard.press('ControlOrMeta+k')
  await page.getByPlaceholder('Name, email or company…').fill('noah dubois')
  await page.getByRole('option', { name: /Noah Dubois/ }).first().click()
  await expect(page.getByRole('heading', { name: 'Noah Dubois' })).toBeVisible()
})

test('theme choice persists and analytics ranges load', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' })
  await login(page, 'admin@lumen.example')
  await page.getByRole('button', { name: 'Switch to dark theme' }).click()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await page.reload()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await page.goto('/analytics')
  for (const range of ['6 months', '24 months']) {
    await page.getByText(range, { exact: true }).click()
    await expect(page.locator('.recharts-surface').first()).toBeVisible()
  }
})

test('profile, password, organization settings and notifications', async ({ page, browser }) => {
  const { email, organization } = await register(page, 'Sid Settings', 'settings')
  await page.goto('/notifications')
  await expect(page.getByText('Welcome to Nimbus')).toBeVisible()
  await page.getByRole('button', { name: 'Mark read' }).click()
  await page.getByRole('tab', { name: 'Unread' }).click()
  await expect(page.getByText("You're all caught up")).toBeVisible()

  await page.goto('/settings')
  await page.getByLabel('Full name').fill('Sidney Settings')
  await page.getByRole('button', { name: 'Save profile' }).click()
  await expect(page.getByText('Profile saved')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Account menu' })).toContainText('Sidney Settings')

  const other = await browser.newPage({ baseURL: new URL(page.url()).origin })
  await login(other, email, 'Correct-horse-42')
  await page.getByLabel('Current password').fill('wrong-password-1')
  await page.getByLabel('New password', { exact: true }).fill('Battery-staple-77')
  await page.getByLabel('Confirm new password').fill('Battery-staple-78')
  await page.getByRole('button', { name: 'Change password' }).click()
  await expect(page.getByText("Passwords don't match")).toBeVisible()
  await page.getByLabel('Confirm new password').fill('Battery-staple-77')
  await page.getByRole('button', { name: 'Change password' }).click()
  await expect(page.getByText('Your current password is incorrect.')).toBeVisible()
  await page.getByLabel('Current password').fill('Correct-horse-42')
  await page.getByRole('button', { name: 'Change password' }).click()
  await expect(page.getByText(/Password changed/)).toBeVisible()
  // The other device is signed out; this one keeps its session.
  await other.reload()
  await expect(other).toHaveURL(/\/login/)
  await other.close()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Settings' })).toBeVisible()

  const renamed = `${organization} Renamed`
  await page.getByLabel('Organization name').fill(renamed)
  await page.getByRole('button', { name: 'Save organization' }).click()
  await expect(page.getByRole('button', { name: 'Switch organization' })).toContainText(renamed)
  await deleteOrganization(page, renamed)
})

test('an existing user joins a second organization, switches, changes role and leaves', async ({ page, browser }) => {
  const { organization } = await register(page, 'Olga Owner', 'multi')
  const guest = await browser.newPage({ baseURL: new URL(page.url()).origin })
  watch(guest)
  const { email, organization: home } = await register(guest, 'Gus Guest', 'guest')

  await page.goto('/team')
  await page.getByRole('button', { name: 'Invite member' }).click()
  await page.getByRole('dialog').getByLabel('Email').fill(email)
  await page.getByRole('dialog').getByRole('button', { name: 'Send invitation' }).click()
  const first = await page.getByRole('textbox', { name: 'Invitation link' }).inputValue()
  await page.getByRole('button', { name: 'Done' }).click()
  await page.getByRole('button', { name: 'Resend' }).click()
  const link = await page.getByRole('textbox', { name: 'Invitation link' }).inputValue()
  await page.getByRole('button', { name: 'Done' }).click()

  await guest.goto(new URL(first).pathname)
  await expect(guest.getByRole('heading', { name: 'Invitation not found' })).toBeVisible()
  await guest.goto(new URL(link).pathname)
  await guest.getByLabel('Password').fill('Correct-horse-42')
  await guest.getByRole('button', { name: 'Accept invitation' }).click()
  const switcher = guest.getByRole('button', { name: 'Switch organization' })
  await expect(switcher).toContainText(organization)

  await page.reload()
  await page.getByRole('button', { name: 'Manage Gus Guest' }).click()
  await page.getByRole('menuitemradio', { name: /viewer/i }).click()
  await expect(page.getByText('Gus Guest is now viewer')).toBeVisible()
  // The server applies the new role at once, without a new sign-in.
  await guest.goto('/customers')
  await expect(guest.getByRole('heading', { name: 'Customers' })).toBeVisible()
  await expect(guest.getByRole('button', { name: 'Add customer' })).toHaveCount(0)

  await guest.goto('/team')
  await guest.getByRole('button', { name: 'Leave' }).click()
  await guest.getByRole('alertdialog').getByRole('button', { name: 'Leave organization' }).click()
  await expect(guest).toHaveURL(/\/login/)
  await login(guest, email, 'Correct-horse-42')
  await expect(switcher).toContainText(home)
  await deleteOrganization(guest, home)
  expectHealthy(guest)
  await guest.close()
  await deleteOrganization(page, organization)
})

test('switching organizations replaces all tenant data', async ({ page, browser }) => {
  const { email, organization } = await register(page, 'Sue Switcher', 'switcher')
  const owner = await browser.newPage({ baseURL: new URL(page.url()).origin })
  const { organization: second } = await register(owner, 'Tom Tenant', 'tenant')
  await owner.goto('/customers')
  await owner.getByRole('button', { name: 'Add customer' }).click()
  const secret = unique('Secret')
  await owner.getByRole('dialog').getByLabel('Name').fill(secret)
  await owner.getByRole('dialog').getByLabel('Email').fill('secret@tenant.example')
  await owner.getByRole('dialog').getByRole('button', { name: 'Add customer' }).click()
  await owner.goto('/team')
  await owner.getByRole('button', { name: 'Invite member' }).click()
  await owner.getByRole('dialog').getByLabel('Email').fill(email)
  await owner.getByRole('dialog').getByRole('button', { name: 'Send invitation' }).click()
  const link = await owner.getByRole('textbox', { name: 'Invitation link' }).inputValue()

  await page.goto(new URL(link).pathname)
  await page.getByLabel('Password').fill('Correct-horse-42')
  await page.getByRole('button', { name: 'Accept invitation' }).click()
  await page.getByRole('link', { name: 'Customers' }).click()
  await expect(page.getByRole('link', { name: secret })).toBeVisible()
  await page.getByRole('button', { name: 'Switch organization' }).click()
  await page.getByRole('menuitem', { name: new RegExp(organization) }).click()
  await expect(page.getByText(`Switched to ${organization}`)).toBeVisible()
  await page.getByRole('link', { name: 'Customers' }).click()
  await expect(page.getByText('No customers yet')).toBeVisible()
  await expect(page.getByText(secret)).toHaveCount(0)

  await deleteOrganization(owner, second)
  await owner.close()
  await deleteOrganization(page, organization)
})

test('failed requests show an error state that recovers on retry', async ({ page }) => {
  await login(page, 'viewer@lumen.example')
  let failing = true
  await page.route('**/api/subscriptions?*', (route) => (failing ? route.fulfill({ status: 404, contentType: 'application/problem+json', body: '{"detail":"Simulated failure"}' }) : route.fallback()))
  await page.goto('/subscriptions')
  await expect(page.getByRole('alert')).toContainText('Simulated failure')
  failing = false
  await page.getByRole('button', { name: 'Try again' }).click()
  await expect(page.getByRole('table', { name: 'Subscriptions' })).toBeVisible()
})

test('mobile navigation opens, navigates and closes', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await login(page, 'owner@lumen.example')
  for (const [link, heading] of [['Invoices', 'Invoices'], ['Team', 'Team'], ['Billing & plan', 'Billing & plan']] as const) {
    await page.getByRole('button', { name: 'Toggle sidebar' }).first().click()
    await page.getByRole('dialog').getByRole('link', { name: link }).click()
    await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible()
    await expect(page.getByRole('dialog')).toHaveCount(0)
  }
})
