import { expect, type Page } from '@playwright/test'

const diagnostics = new WeakMap<Page, string[]>()

/** Records uncaught errors, unexpected console errors and failed API calls; assert with {@link expectHealthy}. */
export function watch(page: Page) {
  const failures: string[] = []
  page.on('pageerror', (error) => failures.push(error.message))
  page.on('console', (message) => {
    // Rejected requests (wrong password, another tenant's record) are logged by the browser itself; status codes are checked below.
    if (message.type() === 'error' && !message.text().startsWith('Failed to load resource:')) failures.push(message.text())
  })
  page.on('response', (response) => {
    const path = new URL(response.url()).pathname
    if (path.startsWith('/api/') && response.status() >= 500) failures.push(`${response.status()} ${path}`)
    // Opening the app signed out is normal and must not log an error.
    if (path === '/api/auth/refresh' && response.status() >= 400) failures.push(`${response.status()} ${path}`)
  })
  page.on('requestfailed', (request) => {
    const path = new URL(request.url()).pathname
    if (path.startsWith('/api/') && request.failure()?.errorText !== 'net::ERR_ABORTED') failures.push(`Network failure ${path}`)
  })
  diagnostics.set(page, failures)
}

export function expectHealthy(page: Page) {
  expect(diagnostics.get(page)).toEqual([])
}

/** Registers a throwaway organization; pair with {@link deleteOrganization} so runs leave nothing behind. */
export async function register(page: Page, person: string, prefix: string) {
  const id = unique(prefix)
  const organization = `Org ${id}`
  await page.goto('/register')
  await page.getByLabel('Your name').fill(person)
  await page.getByLabel('Work email').fill(`${id}@example.com`)
  await page.getByLabel('Organization name').fill(organization)
  await page.getByLabel('Password', { exact: true }).fill('Correct-horse-42')
  await page.getByRole('button', { name: /create/i }).click()
  await expect(page.getByRole('heading', { name: /welcome back/i })).toBeVisible()
  return { email: `${id}@example.com`, organization }
}

export async function deleteOrganization(page: Page, organization: string) {
  await page.goto('/settings')
  await page.getByRole('button', { name: 'Delete organization' }).click()
  const confirm = page.getByRole('dialog').getByRole('button', { name: 'Delete permanently' })
  await expect(confirm).toBeDisabled()
  await page.getByRole('dialog').getByLabel('Organization name').fill(organization)
  await confirm.click()
  await expect(page).toHaveURL(/\/login/)
}

export const PASSWORD = 'Nimbus-demo-2026!'

export async function login(page: Page, email: string, password = PASSWORD) {
  await page.goto('/login')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).not.toHaveURL(/\/login/)
}

export const unique = (prefix: string) => `${prefix}-${Date.now().toString(36)}${Math.floor(Math.random() * 1e4)}`
