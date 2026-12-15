import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, CreditCard, ExternalLink, FlaskConical } from 'lucide-react'
import { useEffect } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { ChartCard, DailyCountChart } from '@/components/charts/Charts'
import { ConfirmDialog } from '@/components/common/ConfirmDialog'
import { DataTable } from '@/components/common/DataTable'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, EmptyState, ErrorState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from '@/components/ui/card'
import { Progress } from '@/components/ui/progress'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date, money, moneyWhole, num } from '@/lib/format'
import type { CheckoutResponse, Plan, SubscriptionSummary, UsageMeter, UsagePoint } from '@/lib/types'
import { cn } from '@/lib/utils'

const METER_LABEL: Record<UsageMeter['metric'], string> = { seats: 'Seats', customers: 'Customers', api_calls: 'API calls this month' }

export default function BillingPage() {
  const { session, can, reload } = useAuth()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [params, setParams] = useSearchParams()
  const orgId = session?.organization?.id
  const manage = can('BILLING_MANAGE')
  const summary = useQuery({ queryKey: ['billing', orgId], queryFn: () => api<SubscriptionSummary>('/api/billing') })
  const plans = useQuery({ queryKey: ['plans'], queryFn: () => api<Plan[]>('/api/plans'), staleTime: 3_600_000 })
  const usage = useQuery({ queryKey: ['usage', orgId], queryFn: () => api<UsagePoint[]>('/api/billing/usage', { query: { days: 30 } }) })

  useEffect(() => {
    const outcome = params.get('checkout')
    if (!outcome) return
    if (outcome === 'success') toast.success('Request submitted. Your plan will update after Stripe confirms payment.')
    if (outcome === 'canceled') toast.info('Checkout canceled. Nothing was charged.')
    setParams({}, { replace: true })
  }, [params, setParams])

  const afterChange = async (next: SubscriptionSummary) => {
    queryClient.setQueryData(['billing', orgId], next)
    await reload()
  }
  const checkout = useMutation({
    mutationFn: (planCode: string) => api<CheckoutResponse>('/api/billing/checkout', { method: 'POST', body: { planCode } }),
    onSuccess: (r) => {
      if (r.mode === 'demo') navigate(`/billing/checkout/${r.sessionId}`)
      else window.location.assign(r.url)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const cancel = useMutation({
    mutationFn: () => api<SubscriptionSummary>('/api/billing/cancel', { method: 'POST' }),
    onSuccess: async (s) => {
      toast.success(s.cancelAtPeriodEnd ? `Your plan will end on ${date(s.currentPeriodEnd)}` : "Cancellation requested. Awaiting confirmation.")
      await afterChange(s)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const resume = useMutation({
    mutationFn: () => api<SubscriptionSummary>('/api/billing/resume', { method: 'POST' }),
    onSuccess: async (s) => {
      toast.success(s.cancelAtPeriodEnd ? 'Renewal requested. Awaiting confirmation.' : 'Cancellation undone. Your plan renews as usual.')
      await afterChange(s)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (summary.error) return <ErrorState error={summary.error} onRetry={() => summary.refetch()} />
  const s = summary.data
  const paid = s && (s.status === 'ACTIVE' || s.status === 'PAST_DUE') && !s.trialEndsAt

  return (
    <div className="space-y-6">
      <PageHeader title="Billing & plan" description="Your Nimbus subscription, usage against plan limits, and invoices." />
      {!s ? (
        <CardsSkeleton count={3} />
      ) : (
        <>
          {s.billingMode === 'demo' ? (
            <Alert>
              <FlaskConical aria-hidden />
              <AlertTitle>Demo billing</AlertTitle>
              <AlertDescription>
                No Stripe keys are configured, so checkout runs a local simulation. It signs Stripe-format webhook events and processes them through the
                same verification path. No card is charged.
              </AlertDescription>
            </Alert>
          ) : null}
          <div className="grid gap-4 lg:grid-cols-3">
            <Card className="lg:col-span-1">
              <CardHeader>
                <CardDescription>Current plan</CardDescription>
                <CardTitle className="flex items-center gap-2 text-2xl">
                  {s.plan.name} <StatusBadge status={s.status} />
                </CardTitle>
              </CardHeader>
              <CardContent className="space-y-2 text-sm">
                <div className="text-3xl font-semibold tracking-tight">
                  {moneyWhole(s.plan.monthlyPriceCents)}
                  <span className="text-base font-normal text-muted-foreground"> / month</span>
                </div>
                {s.trialEndsAt ? <p className="text-muted-foreground">Trial ends {date(s.trialEndsAt)}</p> : null}
                {s.currentPeriodEnd ? (
                  <p className="text-muted-foreground">
                    {s.cancelAtPeriodEnd ? 'Ends' : 'Renews'} on {date(s.currentPeriodEnd)}
                  </p>
                ) : null}
                {s.cancelAtPeriodEnd ? <Badge variant="outline">Cancellation scheduled</Badge> : null}
              </CardContent>
              {manage && paid ? (
                <CardFooter>
                  {s.cancelAtPeriodEnd ? (
                    <Button variant="outline" onClick={() => resume.mutate()} disabled={resume.isPending}>
                      Keep my plan
                    </Button>
                  ) : (
                    <ConfirmDialog
                      destructive
                      title="Cancel your subscription?"
                      description={`You keep ${s.plan.name} until ${date(s.currentPeriodEnd)}. After that the organization becomes read-only until you choose a plan.`}
                      confirmLabel="Cancel at period end"
                      onConfirm={() => cancel.mutateAsync()}
                      trigger={<Button variant="outline">Cancel subscription</Button>}
                    />
                  )}
                </CardFooter>
              ) : null}
            </Card>
            <Card className="lg:col-span-2">
              <CardHeader>
                <CardTitle>Usage</CardTitle>
                <CardDescription>Against your {s.plan.name} limits. Going over a limit blocks new seats, customers or API calls.</CardDescription>
              </CardHeader>
              <CardContent className="space-y-5">
                {s.usage.map((m) => (
                  <Meter key={m.metric} meter={m} />
                ))}
              </CardContent>
            </Card>
          </div>

          {usage.error ? <ErrorState error={usage.error} onRetry={() => usage.refetch()} /> : usage.data ? (
            <ChartCard
              title="API calls"
              description="Requests made by this organization per day, last 30 days"
              rows={usage.data}
              columns={[
                { header: 'Day', value: (r) => date(r.day) },
                { header: 'API calls', value: (r) => num(r.apiCalls), align: 'right' },
              ]}
            >
              <DailyCountChart data={usage.data} label="API calls" />
            </ChartCard>
          ) : null}

          <section aria-labelledby="plans-heading" className="space-y-3">
            <h2 id="plans-heading" className="text-lg font-semibold">
              Plans
            </h2>
            {plans.error ? (
              <ErrorState error={plans.error} onRetry={() => plans.refetch()} />
            ) : (
              <div className="grid gap-4 md:grid-cols-3">
                {(plans.data ?? []).map((p) => {
                  const current = p.code === s.plan.code && s.status !== 'CANCELED'
                  return (
                    <Card key={p.id} className={cn(current && 'border-primary ring-1 ring-primary')}>
                      <CardHeader>
                        <CardTitle className="flex items-center justify-between">
                          {p.name}
                          {current ? <Badge>Current</Badge> : null}
                        </CardTitle>
                        <CardDescription>{p.description}</CardDescription>
                      </CardHeader>
                      <CardContent className="space-y-4">
                        <div className="text-2xl font-semibold">
                          {moneyWhole(p.monthlyPriceCents)}
                          <span className="text-sm font-normal text-muted-foreground"> / month</span>
                        </div>
                        <ul className="space-y-1.5 text-sm">
                          {p.features.map((f) => (
                            <li key={f} className="flex gap-2">
                              <Check className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
                              {f}
                            </li>
                          ))}
                        </ul>
                      </CardContent>
                      <CardFooter>
                        {manage ? (
                          <Button
                            className="w-full"
                            variant={current ? 'outline' : 'default'}
                            disabled={(current && s.status === 'ACTIVE' && !s.trialEndsAt) || checkout.isPending}
                            onClick={() => checkout.mutate(p.code)}
                          >
                            <CreditCard aria-hidden />
                            {current ? (s.status === 'ACTIVE' && !s.trialEndsAt ? 'Your plan' : 'Pay for this plan') : `Switch to ${p.name}`}
                          </Button>
                        ) : (
                          <p className="text-xs text-muted-foreground">Only the organization owner can change plans.</p>
                        )}
                      </CardFooter>
                    </Card>
                  )
                })}
              </div>
            )}
          </section>

          <Card>
            <CardHeader>
              <CardTitle>Invoices from Nimbus</CardTitle>
              <CardDescription>What this organization has been billed for its Nimbus subscription</CardDescription>
            </CardHeader>
            <CardContent>
              <DataTable
                caption="Nimbus invoices"
                data={s.invoices}
                isLoading={false}
                rowKey={(i) => i.id}
                empty={<EmptyState title="No invoices yet" description="Invoices appear here after your first payment." />}
                columns={[
                  { key: 'number', header: 'Invoice', cell: (i) => <span className="font-medium tabular">{i.number}</span> },
                  { key: 'desc', header: 'Description', cell: (i) => i.description, className: 'hidden md:table-cell' },
                  { key: 'status', header: 'Status', cell: (i) => <StatusBadge status={i.status} /> },
                  { key: 'amount', header: 'Amount', align: 'right', cell: (i) => money(i.amountCents) },
                  { key: 'issued', header: 'Issued', align: 'right', cell: (i) => date(i.issuedAt), className: 'hidden sm:table-cell' },
                  {
                    key: 'link',
                    header: '',
                    align: 'right',
                    cell: (i) =>
                      i.hostedInvoiceUrl ? (
                        <a href={i.hostedInvoiceUrl} target="_blank" rel="noreferrer noopener" className="inline-flex items-center gap-1 text-sm text-primary hover:underline">
                          View <ExternalLink className="size-3.5" aria-hidden />
                          <span className="sr-only">(opens Stripe in a new tab)</span>
                        </a>
                      ) : null,
                  },
                ]}
              />
            </CardContent>
          </Card>
        </>
      )}
    </div>
  )
}

function Meter({ meter }: { meter: UsageMeter }) {
  const ratio = meter.limit > 0 ? meter.used / meter.limit : 0
  const value = Math.min(100, Math.round(ratio * 100))
  const tone = ratio >= 1 ? 'critical' : ratio >= 0.8 ? 'warning' : 'normal'
  return (
    <div className="space-y-1.5">
      <div className="flex items-baseline justify-between gap-2 text-sm">
        <span className="font-medium">{METER_LABEL[meter.metric]}</span>
        <span className="tabular text-muted-foreground">
          <span className="font-medium text-foreground">{num(meter.used)}</span> of {num(meter.limit)}
          {tone !== 'normal' ? <span className={cn('ml-2 font-medium', tone === 'critical' ? 'text-[var(--status-critical)]' : 'text-foreground')}>{tone === 'critical' ? '· limit reached' : '· nearly full'}</span> : null}
        </span>
      </div>
      <Progress
        value={value}
        aria-label={`${METER_LABEL[meter.metric]}: ${num(meter.used)} of ${num(meter.limit)}`}
        className={cn(tone === 'critical' && '[&>div]:bg-[var(--status-critical)]', tone === 'warning' && '[&>div]:bg-[var(--status-warning)]')}
      />
    </div>
  )
}
