import { AlertTriangle, CircleDollarSign, Repeat, TrendingDown, UserPlus, Users, Wallet } from 'lucide-react'
import { Link } from 'react-router'
import { ChartCard, CustomerMovementChart, MrrAreaChart } from '@/components/charts/Charts'
import { KpiCard } from '@/components/common/KpiCard'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, ErrorState } from '@/components/common/States'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { useAuth } from '@/lib/auth'
import { dateTime, money, moneyWhole, monthLabel, num, pct } from '@/lib/format'
import { useOverview } from './useOverview'

export default function DashboardPage() {
  const { session } = useAuth()
  const { data, isLoading, error, refetch } = useOverview(12)
  const firstName = session?.user.fullName.split(' ')[0]

  return (
    <div className="space-y-6">
      <PageHeader
        title={`Welcome back${firstName ? `, ${firstName}` : ''}`}
        documentTitle="Dashboard"
        description={`Revenue and customer health for ${session?.organization?.name ?? 'your organization'}.`}
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/analytics">Open analytics</Link>
          </Button>
        }
      />
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <>
          <CardsSkeleton />
          <Skeleton className="h-80 w-full rounded-xl" />
        </>
      ) : (
        <>
          <section aria-label="Key metrics" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <KpiCard
              label="Monthly recurring revenue"
              value={moneyWhole(data.kpis.mrrCents)}
              icon={<CircleDollarSign />}
              delta={{ value: pct(Math.abs(data.kpis.mrrGrowthPct)), positive: data.kpis.mrrGrowthPct >= 0 }}
              hint="vs. 30 days ago"
            />
            <KpiCard label="Active customers" value={num(data.kpis.activeCustomers)} icon={<Users />} hint={`${num(data.kpis.newCustomers30d)} new in 30 days`} />
            <KpiCard label="Avg. revenue per account" value={money(data.kpis.arpaCents)} icon={<Wallet />} hint={`ARR ${moneyWhole(data.kpis.arrCents)}`} />
            <KpiCard
              label="Churn (30 days)"
              value={pct(data.kpis.churnRate30d)}
              icon={<TrendingDown />}
              hint={`${moneyWhole(data.kpis.overdueCents)} overdue`}
            />
          </section>

          <div className="grid gap-4 xl:grid-cols-3">
            <ChartCard
              className="xl:col-span-2"
              title="MRR trend"
              description="Monthly recurring revenue at each month end, last 12 months"
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'MRR', value: (r) => money(r.mrrCents), align: 'right' },
                { header: 'Active subscriptions', value: (r) => num(r.activeSubscriptions), align: 'right' },
              ]}
            >
              <MrrAreaChart data={data.months} height={280} />
            </ChartCard>

            <Card>
              <CardHeader>
                <CardTitle>Top customers</CardTitle>
                <CardDescription>By current MRR</CardDescription>
              </CardHeader>
              <CardContent>
                {data.topCustomers.length === 0 ? (
                  <p className="text-sm text-muted-foreground">No paying customers yet.</p>
                ) : (
                  <ol className="space-y-3">
                    {data.topCustomers.map((c, i) => (
                      <li key={c.id} className="flex items-center gap-3">
                        <span className="w-4 text-xs text-muted-foreground tabular">{i + 1}</span>
                        <div className="min-w-0 flex-1">
                          <Link to={`/customers/${c.id}`} className="block truncate text-sm font-medium hover:underline">
                            {c.name}
                          </Link>
                          <span className="block truncate text-xs text-muted-foreground">{c.company ?? '—'}</span>
                        </div>
                        <span className="text-sm font-medium tabular">{money(c.mrrCents)}</span>
                      </li>
                    ))}
                  </ol>
                )}
              </CardContent>
            </Card>
          </div>

          <div className="grid gap-4 xl:grid-cols-3">
            <ChartCard
              className="xl:col-span-2"
              title="Customer movement"
              description="New vs. churned customers per month"
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'New', value: (r) => num(r.newCustomers), align: 'right' },
                { header: 'Churned', value: (r) => num(r.churnedCustomers), align: 'right' },
              ]}
            >
              <CustomerMovementChart data={data.months} />
            </ChartCard>

            <Card>
              <CardHeader>
                <CardTitle>Collections</CardTitle>
                <CardDescription>Invoice health right now</CardDescription>
              </CardHeader>
              <CardContent className="space-y-4">
                <Stat icon={<Repeat />} label="Collected, last 30 days" value={money(data.kpis.collected30dCents)} />
                <Stat icon={<UserPlus />} label="Outstanding (open invoices)" value={money(data.kpis.outstandingCents)} />
                <Stat
                  icon={<AlertTriangle className="text-[var(--status-critical)]" />}
                  label={`Overdue · ${num(data.kpis.overdueInvoices)} invoices`}
                  value={money(data.kpis.overdueCents)}
                />
                <Button asChild variant="outline" size="sm" className="w-full">
                  <Link to="/invoices?status=OVERDUE">Review overdue invoices</Link>
                </Button>
              </CardContent>
            </Card>
          </div>
          <p className="text-xs text-muted-foreground">Figures computed from this organization's data · updated {dateTime(data.generatedAt)}</p>
        </>
      )}
    </div>
  )
}

function Stat({ icon, label, value }: { icon: React.ReactNode; label: string; value: string }) {
  return (
    <div className="flex items-center gap-3">
      <span className="rounded-md bg-muted p-2 text-muted-foreground [&_svg]:size-4" aria-hidden>
        {icon}
      </span>
      <div className="min-w-0 flex-1 text-sm text-muted-foreground">{label}</div>
      <div className="font-semibold tabular">{value}</div>
    </div>
  )
}
