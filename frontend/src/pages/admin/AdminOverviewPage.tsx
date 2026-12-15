import { useQuery } from '@tanstack/react-query'
import { Activity, AlertTriangle, Building2, CircleDollarSign, PauseCircle, Users } from 'lucide-react'
import { Link } from 'react-router'
import { ChartCard, HorizontalBarChart, MonthlyMoneyBarChart } from '@/components/charts/Charts'
import { KpiCard } from '@/components/common/KpiCard'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, ErrorState } from '@/components/common/States'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { api } from '@/lib/api'
import { money, moneyWhole, monthLabel, num, numCompact } from '@/lib/format'
import type { PlatformOverview } from '@/lib/types'

export default function AdminOverviewPage() {
  const { data, isLoading, error, refetch } = useQuery({ queryKey: ['admin', 'overview'], queryFn: () => api<PlatformOverview>('/api/admin/overview') })
  return (
    <div className="space-y-6">
      <PageHeader
        title="Platform overview"
        description="Nimbus-wide health across every tenant. Visible to platform administrators only."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/admin/tenants">Manage tenants</Link>
          </Button>
        }
      />
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <>
          <CardsSkeleton />
          <Skeleton className="h-80 rounded-xl" />
        </>
      ) : (
        <>
          <section aria-label="Platform metrics" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <KpiCard label="Platform MRR" value={moneyWhole(data.kpis.platformMrrCents)} icon={<CircleDollarSign />} hint={`${money(data.kpis.revenue30dCents)} collected in 30 days`} />
            <KpiCard
              label="Tenants"
              value={num(data.kpis.tenants)}
              icon={<Building2 />}
              hint={`${num(data.kpis.activeTenants)} active · ${num(data.kpis.trialingTenants)} trialing`}
            />
            <KpiCard
              label="Need attention"
              value={num(data.kpis.pastDueTenants + data.kpis.suspendedTenants)}
              icon={<AlertTriangle />}
              hint={
                <span className="inline-flex items-center gap-1">
                  {num(data.kpis.pastDueTenants)} past due · <PauseCircle className="size-3" aria-hidden /> {num(data.kpis.suspendedTenants)} suspended
                </span>
              }
            />
            <KpiCard label="Users" value={num(data.kpis.users)} icon={<Users />} hint={`${numCompact(data.kpis.apiCalls30d)} API calls in 30 days`} />
          </section>
          <div className="grid gap-4 lg:grid-cols-2">
            <ChartCard
              title="Subscription revenue"
              description="Paid Nimbus invoices per month"
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'Revenue', value: (r) => money(r.revenueCents), align: 'right' },
                { header: 'MRR', value: (r) => money(r.platformMrrCents), align: 'right' },
                { header: 'Sign-ups', value: (r) => num(r.signups), align: 'right' },
              ]}
            >
              <MonthlyMoneyBarChart data={data.months as unknown as Record<string, string | number>[]} dataKey="revenueCents" label="Revenue" color="var(--chart-1)" />
            </ChartCard>
            <ChartCard
              title="MRR by plan"
              description="Paying tenants on each Nimbus plan"
              rows={data.plans}
              columns={[
                { header: 'Plan', value: (r) => r.plan },
                { header: 'Tenants', value: (r) => num(r.tenants), align: 'right' },
                { header: 'MRR', value: (r) => money(r.mrrCents), align: 'right' },
              ]}
            >
              <HorizontalBarChart data={data.plans} labelKey="plan" valueKey="mrrCents" label="MRR" />
            </ChartCard>
            <ChartCard
              title="Top tenants by API usage"
              description="API calls in the last 30 days"
              className="lg:col-span-2"
              rows={data.topUsage}
              columns={[
                { header: 'Tenant', value: (r) => <Link to={`/admin/tenants/${r.id}`} className="hover:underline">{r.name}</Link> },
                { header: 'API calls', value: (r) => num(r.apiCalls30d), align: 'right' },
              ]}
            >
              <HorizontalBarChart data={data.topUsage} labelKey="name" valueKey="apiCalls30d" label="API calls" money={false} />
            </ChartCard>
          </div>
          <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
            <Activity className="size-3.5" aria-hidden /> Computed from tenant subscriptions, Nimbus invoices and metered API usage.
          </p>
        </>
      )}
    </div>
  )
}
