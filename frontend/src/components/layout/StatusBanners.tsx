import { useState } from 'react'
import { AlertTriangle, FlaskConical, Hourglass } from 'lucide-react'
import { Link } from 'react-router'
import { useAuth } from '@/lib/auth'

/** Context the user must know about: demo data, trial countdown, failed payments. */
export function StatusBanners() {
  const { session, can } = useAuth()
  const [now] = useState(() => Date.now())
  const org = session?.organization
  if (!org) return null
  const trialDays = org.trialEndsAt ? Math.ceil((new Date(org.trialEndsAt).getTime() - now) / 86_400_000) : null
  return (
    <div className="empty:hidden">
      {org.demo ? (
        <div className="flex items-center gap-2 border-b bg-accent/50 px-4 py-1.5 text-xs text-accent-foreground sm:px-6">
          <FlaskConical className="size-3.5 shrink-0" aria-hidden />
          <span>
            <strong>Demo workspace.</strong> Customers, revenue and usage here are generated sample data, not real businesses.
          </span>
        </div>
      ) : null}
      {org.subscriptionStatus === 'TRIALING' && trialDays !== null ? (
        <div className="flex items-center gap-2 border-b px-4 py-1.5 text-xs sm:px-6">
          <Hourglass className="size-3.5 shrink-0 text-primary" aria-hidden />
          <span>
            {trialDays > 0 ? `${trialDays} day${trialDays === 1 ? '' : 's'} left in your free trial.` : 'Your free trial has ended.'}
          </span>
          {can('BILLING_MANAGE') ? (
            <Link to="/billing" className="font-medium text-primary underline-offset-4 hover:underline">
              Choose a plan
            </Link>
          ) : null}
        </div>
      ) : null}
      {org.subscriptionStatus === 'PAST_DUE' ? (
        <div role="status" className="flex items-center gap-2 border-b bg-[color-mix(in_oklab,var(--status-serious)_14%,transparent)] px-4 py-1.5 text-xs sm:px-6">
          <AlertTriangle className="size-3.5 shrink-0" aria-hidden />
          <span>
            <strong>Payment past due.</strong> Update billing to keep full access.
          </span>
          {can('BILLING_READ') ? (
            <Link to="/billing" className="font-medium underline underline-offset-4">
              Go to billing
            </Link>
          ) : null}
        </div>
      ) : null}
    </div>
  )
}
