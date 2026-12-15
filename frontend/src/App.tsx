import { lazy, Suspense, type ReactNode } from 'react'
import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation } from 'react-router'
import { AppShell } from './components/layout/AppShell'
import { Skeleton } from './components/ui/skeleton'
import { useAuth } from './lib/auth'
import type { Permission } from './lib/types'
import { AcceptInvitePage } from './pages/auth/AcceptInvitePage'
import { LoginPage } from './pages/auth/LoginPage'
import { RegisterPage } from './pages/auth/RegisterPage'
import { ForbiddenPage, NotFoundPage } from './pages/StatusPages'

const DashboardPage = lazy(() => import('./pages/DashboardPage'))
const CustomersPage = lazy(() => import('./pages/customers/CustomersPage'))
const CustomerDetailPage = lazy(() => import('./pages/customers/CustomerDetailPage'))
const SubscriptionsPage = lazy(() => import('./pages/SubscriptionsPage'))
const InvoicesPage = lazy(() => import('./pages/InvoicesPage'))
const AnalyticsPage = lazy(() => import('./pages/AnalyticsPage'))
const TeamPage = lazy(() => import('./pages/TeamPage'))
const BillingPage = lazy(() => import('./pages/billing/BillingPage'))
const DemoCheckoutPage = lazy(() => import('./pages/billing/DemoCheckoutPage'))
const AuditPage = lazy(() => import('./pages/AuditPage'))
const NotificationsPage = lazy(() => import('./pages/NotificationsPage'))
const SettingsPage = lazy(() => import('./pages/SettingsPage'))
const AdminOverviewPage = lazy(() => import('./pages/admin/AdminOverviewPage'))
const TenantsPage = lazy(() => import('./pages/admin/TenantsPage'))
const TenantDetailPage = lazy(() => import('./pages/admin/TenantDetailPage'))
const PlatformAuditPage = lazy(() => import('./pages/admin/PlatformAuditPage'))

function FullPageLoader() {
  return (
    <div className="flex min-h-svh items-center justify-center" aria-busy="true" aria-label="Loading">
      <div className="flex items-center gap-3 text-sm text-muted-foreground">
        <span className="size-4 animate-spin rounded-full border-2 border-primary border-t-transparent" aria-hidden />
        Loading Nimbus…
      </div>
    </div>
  )
}

function PageLoader() {
  return (
    <div className="space-y-4" aria-busy="true" aria-label="Loading">
      <Skeleton className="h-8 w-56" />
      <Skeleton className="h-28 w-full" />
      <Skeleton className="h-72 w-full" />
    </div>
  )
}

/** Signed-in area: anonymous visitors go to /login and come back afterwards. */
function RequireAuth() {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <FullPageLoader />
  if (status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  return <Outlet />
}

/** Sign-in pages: signed-in users skip them and continue to the page they originally asked for, if any. */
function AnonymousOnly() {
  const { status, session } = useAuth()
  const from = (useLocation().state as { from?: string } | null)?.from
  if (status === 'loading') return <FullPageLoader />
  if (status === 'authenticated') return <Navigate to={from ?? (session?.organization ? '/' : '/admin')} replace />
  return <Outlet />
}

/** Tenant pages need a current organization (a platform admin may have none) and, optionally, a permission. */
function Tenant({ permission, children }: { permission?: Permission; children: ReactNode }) {
  const { session, can } = useAuth()
  if (!session?.organization) return <Navigate to={session?.user.superAdmin ? '/admin' : '/settings'} replace />
  if (permission && !can(permission)) return <ForbiddenPage />
  return <Suspense fallback={<PageLoader />}>{children}</Suspense>
}

function PlatformAdmin() {
  const { session } = useAuth()
  if (!session?.user.superAdmin) return <ForbiddenPage />
  return (
    <Suspense fallback={<PageLoader />}>
      <Outlet />
    </Suspense>
  )
}

const router = createBrowserRouter([
  {
    element: <AnonymousOnly />,
    children: [
      { path: '/login', element: <LoginPage /> },
      { path: '/register', element: <RegisterPage /> },
    ],
  },
  // Reachable signed in or out: an existing user may accept while signed in as someone else.
  { path: '/invite/:token', element: <AcceptInvitePage /> },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          { index: true, element: <Tenant permission="ANALYTICS_READ"><DashboardPage /></Tenant> },
          { path: 'customers', element: <Tenant permission="CUSTOMERS_READ"><CustomersPage /></Tenant> },
          { path: 'customers/:id', element: <Tenant permission="CUSTOMERS_READ"><CustomerDetailPage /></Tenant> },
          { path: 'subscriptions', element: <Tenant permission="CUSTOMERS_READ"><SubscriptionsPage /></Tenant> },
          { path: 'invoices', element: <Tenant permission="INVOICES_READ"><InvoicesPage /></Tenant> },
          { path: 'analytics', element: <Tenant permission="ANALYTICS_READ"><AnalyticsPage /></Tenant> },
          { path: 'team', element: <Tenant permission="MEMBERS_READ"><TeamPage /></Tenant> },
          { path: 'billing', element: <Tenant permission="BILLING_READ"><BillingPage /></Tenant> },
          { path: 'billing/checkout/:id', element: <Tenant permission="BILLING_MANAGE"><DemoCheckoutPage /></Tenant> },
          { path: 'audit', element: <Tenant permission="AUDIT_READ"><AuditPage /></Tenant> },
          { path: 'notifications', element: <Tenant><NotificationsPage /></Tenant> },
          {
            path: 'settings',
            element: (
              <Suspense fallback={<PageLoader />}>
                <SettingsPage />
              </Suspense>
            ),
          },
          {
            path: 'admin',
            element: <PlatformAdmin />,
            children: [
              { index: true, element: <AdminOverviewPage /> },
              { path: 'tenants', element: <TenantsPage /> },
              { path: 'tenants/:id', element: <TenantDetailPage /> },
              { path: 'audit', element: <PlatformAuditPage /> },
            ],
          },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
])

export default function App() {
  return <RouterProvider router={router} />
}
