// Mirrors the API's DTOs (backend/src/main/java/com/nimbus/saas/web/dto).

export type Role = 'OWNER' | 'ADMIN' | 'MEMBER' | 'VIEWER'
export type Permission =
  | 'ORG_READ' | 'ORG_MANAGE' | 'ORG_DELETE' | 'MEMBERS_READ' | 'MEMBERS_MANAGE' | 'BILLING_READ' | 'BILLING_MANAGE'
  | 'CUSTOMERS_READ' | 'CUSTOMERS_WRITE' | 'INVOICES_READ' | 'INVOICES_WRITE' | 'ANALYTICS_READ' | 'AUDIT_READ'

export interface UserView { id: string; email: string; fullName: string; superAdmin: boolean }
export interface OrganizationView {
  id: string; name: string; slug: string; status: string; demo: boolean; planCode: string; planName: string
  subscriptionStatus: string; trialEndsAt: string | null
}
export interface MembershipView { organizationId: string; organizationName: string; role: Role }
export interface Session {
  accessToken: string | null; expiresAt: string | null; user: UserView; organization: OrganizationView | null
  role: Role | null; permissions: Permission[]; memberships: MembershipView[]
}

export interface Page<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number }

export type CustomerStatus = 'ACTIVE' | 'TRIAL' | 'CHURNED'
export type SubscriptionStatus = 'TRIALING' | 'ACTIVE' | 'PAST_DUE' | 'CANCELED'
export type InvoiceStatus = 'OPEN' | 'PAID' | 'VOID' | 'UNCOLLECTIBLE'

export interface Customer {
  id: string; name: string; email: string; company: string | null; country: string | null; status: CustomerStatus
  notes: string | null; mrrCents: number; createdAt: string; updatedAt: string
}
export interface Subscription {
  id: string; customerId: string; customerName: string; planName: string; mrrCents: number; status: SubscriptionStatus
  startedAt: string; canceledAt: string | null
}
export interface Invoice {
  id: string; number: string; customerId: string; customerName: string; subscriptionId: string | null; amountCents: number
  currency: string; status: InvoiceStatus; overdue: boolean; issuedAt: string; dueAt: string; paidAt: string | null
}
export interface CustomerDetail {
  customer: Customer; subscriptions: Subscription[]; invoices: Invoice[]; lifetimeValueCents: number; outstandingCents: number
}

export interface Kpis {
  mrrCents: number; arrCents: number; activeCustomers: number; arpaCents: number; churnRate30d: number; newCustomers30d: number
  collected30dCents: number; outstandingCents: number; overdueCents: number; overdueInvoices: number; mrrGrowthPct: number
}
export interface MonthPoint {
  month: string; mrrCents: number; newCustomers: number; churnedCustomers: number; collectedCents: number; activeSubscriptions: number
}
export interface Overview {
  kpis: Kpis; months: MonthPoint[]; plans: { plan: string; mrrCents: number; subscriptions: number }[]
  invoiceStatus: { status: string; count: number; amountCents: number }[]
  countries: { country: string; customers: number; mrrCents: number }[]
  topCustomers: { id: string; name: string; company: string | null; mrrCents: number }[]; generatedAt: string
}

export interface Member { id: string; userId: string; email: string; fullName: string; role: Role; joinedAt: string; lastLoginAt: string | null }
export interface Invitation {
  id: string; email: string; role: Role; status: string; expiresAt: string; createdAt: string; invitedBy: string | null
}
export interface InvitationCreated { invitation: Invitation; acceptUrl: string; emailSent: boolean }
export interface InvitationPreview {
  organizationName: string; email: string; role: Role; status: string; expired: boolean; accountExists: boolean
}
export interface OrganizationDetail {
  id: string; name: string; slug: string; status: string; billingEmail: string | null; demo: boolean; createdAt: string
}

export interface Plan {
  id: string; code: string; name: string; description: string; monthlyPriceCents: number; seatLimit: number
  customerLimit: number; apiCallLimit: number; features: string[]
}
export interface BillingInvoice {
  id: string; number: string; description: string; amountCents: number; currency: string; status: InvoiceStatus
  periodStart: string | null; periodEnd: string | null; issuedAt: string; paidAt: string | null; hostedInvoiceUrl: string | null
}
export interface UsageMeter { metric: 'seats' | 'customers' | 'api_calls'; used: number; limit: number }
export interface SubscriptionSummary {
  plan: Plan; status: SubscriptionStatus; trialEndsAt: string | null; currentPeriodEnd: string | null; cancelAtPeriodEnd: boolean
  billingMode: 'demo' | 'stripe'; usage: UsageMeter[]; invoices: BillingInvoice[]
}
export interface CheckoutResponse { sessionId: string; url: string; mode: 'demo' | 'stripe' }
export interface DemoCheckout { sessionId: string; status: string; plan: Plan; organizationName: string }
export interface UsagePoint { day: string; apiCalls: number }

export interface AuditEvent {
  id: string; organizationId: string | null; actorEmail: string | null; action: string; targetType: string | null
  targetId: string | null; summary: string; metadata: Record<string, unknown>; ip: string | null; requestId: string | null
  createdAt: string
}
export interface Notification { id: string; type: string; title: string; body: string; link: string | null; read: boolean; createdAt: string }

export interface PlatformOverview {
  kpis: {
    tenants: number; activeTenants: number; trialingTenants: number; pastDueTenants: number; suspendedTenants: number; users: number
    platformMrrCents: number; revenue30dCents: number; apiCalls30d: number
  }
  months: { month: string; signups: number; platformMrrCents: number; revenueCents: number }[]
  plans: { plan: string; tenants: number; mrrCents: number }[]
  topUsage: { id: string; name: string; apiCalls30d: number }[]
}
export interface TenantRow {
  id: string; name: string; slug: string; status: string; planCode: string; subscriptionStatus: string; members: number
  customers: number; apiCalls30d: number; demo: boolean; createdAt: string
}
export interface TenantDetail {
  tenant: TenantRow; billingEmail: string | null; trialEndsAt: string | null; currentPeriodEnd: string | null; members: Member[]
  invoices: BillingInvoice[]; usage: UsagePoint[]
}
