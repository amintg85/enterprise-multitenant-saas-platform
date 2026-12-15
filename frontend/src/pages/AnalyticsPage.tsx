import { useState } from 'react'
import { ChartCard, CustomerMovementChart, HorizontalBarChart, MonthlyMoneyBarChart, MrrAreaChart } from '@/components/charts/Charts'
import { KpiCard } from '@/components/common/KpiCard'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, ErrorState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { countryName, dateTime, money, moneyWhole, monthLabel, num, pct } from '@/lib/format'
import { useOverview } from './useOverview'

const RANGES = [6, 12, 24] as const

export default function AnalyticsPage() {
  const [months, setMonths] = useState<number>(12)
  const { data, isLoading, error, refetch, isFetching } = useOverview(months)

  return (
    <div className="space-y-6">
      <PageHeader
        title="Analytics"
        description="Revenue, retention and collections, computed live from your customers, subscriptions and invoices."
        actions={
          <Tabs value={String(months)} onValueChange={(v) => setMonths(Number(v))}>
            <TabsList aria-label="Time range">
              {RANGES.map((m) => (
                <TabsTrigger key={m} value={String(m)}>
                  {m} months
                </TabsTrigger>
              ))}
            </TabsList>
          </Tabs>
        }
      />
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <>
          <CardsSkeleton />
          <div className="grid gap-4 lg:grid-cols-2">
            <Skeleton className="h-80 rounded-xl" />
            <Skeleton className="h-80 rounded-xl" />
          </div>
        </>
      ) : (
        <div className={isFetching ? 'space-y-6 opacity-80 transition-opacity' : 'space-y-6'}>
          <section aria-label="Key metrics" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <KpiCard label="ARR" value={moneyWhole(data.kpis.arrCents)} hint={`MRR ${moneyWhole(data.kpis.mrrCents)}`} />
            <KpiCard
              label="MRR growth (30 days)"
              value={pct(data.kpis.mrrGrowthPct)}
              delta={{ value: pct(Math.abs(data.kpis.mrrGrowthPct)), positive: data.kpis.mrrGrowthPct >= 0 }}
            />
            <KpiCard label="Collected (30 days)" value={money(data.kpis.collected30dCents)} hint={`${money(data.kpis.outstandingCents)} outstanding`} />
            <KpiCard label="Churn rate (30 days)" value={pct(data.kpis.churnRate30d)} hint={`${num(data.kpis.newCustomers30d)} new customers`} />
          </section>

          <div className="grid gap-4 lg:grid-cols-2">
            <ChartCard
              title="Monthly recurring revenue"
              description={`Month-end MRR, last ${months} months`}
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'MRR', value: (r) => money(r.mrrCents), align: 'right' },
              ]}
            >
              <MrrAreaChart data={data.months} />
            </ChartCard>
            <ChartCard
              title="Cash collected"
              description="Paid invoice amounts by month"
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'Collected', value: (r) => money(r.collectedCents), align: 'right' },
              ]}
            >
              <MonthlyMoneyBarChart data={data.months as unknown as Record<string, string | number>[]} dataKey="collectedCents" label="Collected" />
            </ChartCard>
            <ChartCard
              title="Customer movement"
              description="New and churned customers per month"
              rows={data.months}
              columns={[
                { header: 'Month', value: (r) => monthLabel(r.month, true) },
                { header: 'New', value: (r) => num(r.newCustomers), align: 'right' },
                { header: 'Churned', value: (r) => num(r.churnedCustomers), align: 'right' },
              ]}
            >
              <CustomerMovementChart data={data.months} />
            </ChartCard>
            <ChartCard
              title="MRR by plan"
              description="Current MRR from live subscriptions, by plan name"
              rows={data.plans}
              columns={[
                { header: 'Plan', value: (r) => r.plan },
                { header: 'Subscriptions', value: (r) => num(r.subscriptions), align: 'right' },
                { header: 'MRR', value: (r) => money(r.mrrCents), align: 'right' },
              ]}
            >
              <HorizontalBarChart data={data.plans} labelKey="plan" valueKey="mrrCents" label="MRR" />
            </ChartCard>
            <ChartCard
              title="Top countries"
              description="Current MRR by customer country"
              rows={data.countries}
              columns={[
                { header: 'Country', value: (r) => countryName(r.country) },
                { header: 'Customers', value: (r) => num(r.customers), align: 'right' },
                { header: 'MRR', value: (r) => money(r.mrrCents), align: 'right' },
              ]}
            >
              <HorizontalBarChart
                data={data.countries.map((c) => ({ ...c, label: countryName(c.country) }))}
                labelKey="label"
                valueKey="mrrCents"
                label="MRR"
              />
            </ChartCard>
            <Card>
              <CardHeader>
                <CardTitle>Invoice status</CardTitle>
                <CardDescription>All invoices issued by this organization</CardDescription>
              </CardHeader>
              <CardContent>
                <ul className="divide-y">
                  {data.invoiceStatus.map((s) => (
                    <li key={s.status} className="flex items-center justify-between gap-3 py-2.5">
                      <StatusBadge status={s.status} />
                      <span className="ml-auto text-sm text-muted-foreground tabular">{num(s.count)} invoices</span>
                      <span className="w-28 text-right text-sm font-medium tabular">{money(s.amountCents)}</span>
                    </li>
                  ))}
                </ul>
              </CardContent>
            </Card>
          </div>
          <p className="text-xs text-muted-foreground">Updated {dateTime(data.generatedAt)} · cached for up to 10 minutes and refreshed on every change.</p>
        </div>
      )}
    </div>
  )
}
