import { BarChart3, Building2, ShieldCheck } from 'lucide-react'
import type { ReactNode } from 'react'
import { useDocumentTitle } from '@/lib/hooks'

export function AuthLayout({ title, subtitle, children, footer }: { title: string; subtitle?: ReactNode; children: ReactNode; footer?: ReactNode }) {
  useDocumentTitle(title)
  return (
    <div className="grid min-h-svh lg:grid-cols-[1.05fr_1fr]">
      <aside className="relative hidden flex-col justify-between overflow-hidden bg-[oklch(0.24_0.07_274)] p-10 text-white lg:flex">
        <div className="pointer-events-none absolute -top-32 -right-24 size-[28rem] rounded-full bg-[oklch(0.5_0.21_274)] opacity-40 blur-3xl" aria-hidden />
        <div className="relative flex items-center gap-2 text-lg font-semibold">
          <span className="flex size-8 items-center justify-center rounded-lg bg-white text-[oklch(0.3_0.1_274)]">N</span>
          Nimbus
        </div>
        <div className="relative space-y-6">
          <h2 className="max-w-md text-3xl leading-tight font-semibold">Revenue operations for subscription businesses.</h2>
          <ul className="space-y-4 text-sm text-white/80">
            <li className="flex gap-3">
              <BarChart3 className="size-5 shrink-0 text-white" aria-hidden />
              MRR, churn and collections computed live from your customers, subscriptions and invoices.
            </li>
            <li className="flex gap-3">
              <Building2 className="size-5 shrink-0 text-white" aria-hidden />
              Every organization is isolated: data, roles, billing and audit trail.
            </li>
            <li className="flex gap-3">
              <ShieldCheck className="size-5 shrink-0 text-white" aria-hidden />
              Role-based access, rotating sessions and a complete audit log.
            </li>
          </ul>
        </div>
        <p className="relative text-xs text-white/60">Nimbus · Subscription management and analytics</p>
      </aside>
      <main className="flex items-center justify-center p-6 sm:p-10">
        <div className="w-full max-w-sm space-y-6">
          <div className="space-y-1.5">
            <div className="mb-6 flex items-center gap-2 font-semibold lg:hidden">
              <span className="flex size-7 items-center justify-center rounded-lg bg-primary text-primary-foreground">N</span>
              Nimbus
            </div>
            <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
            {subtitle ? <p className="text-sm text-muted-foreground">{subtitle}</p> : null}
          </div>
          {children}
          {footer ? <div className="text-center text-sm text-muted-foreground">{footer}</div> : null}
        </div>
      </main>
    </div>
  )
}
