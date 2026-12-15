import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, PauseCircle, PlayCircle } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { ChartCard, DailyCountChart } from '@/components/charts/Charts'
import { ConfirmDialog } from '@/components/common/ConfirmDialog'
import { DataTable } from '@/components/common/DataTable'
import { KpiCard } from '@/components/common/KpiCard'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, EmptyState, ErrorState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { ApiError, api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date, humanize, money, num, relative } from '@/lib/format'
import type { TenantDetail } from '@/lib/types'
import { NotFoundPage } from '../StatusPages'

export default function TenantDetailPage() {
  const { id = '' } = useParams()
  const { session } = useAuth()
  const queryClient = useQueryClient()
  const [reason, setReason] = useState('')
  const { data, isLoading, error, refetch } = useQuery({ queryKey: ['admin', 'tenant', id], queryFn: () => api<TenantDetail>(`/api/admin/tenants/${id}`) })
  const toggle = useMutation({
    mutationFn: (suspend: boolean) =>
      api(`/api/admin/tenants/${id}/${suspend ? 'suspend' : 'reactivate'}`, { method: 'POST', body: suspend ? { reason: reason.trim() || null } : undefined }),
    onSuccess: async (_, suspend) => {
      toast.success(suspend ? `${data?.tenant.name} suspended. Its members are locked out.` : `${data?.tenant.name} reactivated`)
      setReason('')
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (error instanceof ApiError && error.status === 404) return <NotFoundPage />
  const suspended = data?.tenant.status === 'SUSPENDED'
  const ownOrg = data?.tenant.id === session?.organization?.id

  return (
    <div className="space-y-6">
      <Button asChild variant="ghost" size="sm" className="-ml-2">
        <Link to="/admin/tenants">
          <ArrowLeft aria-hidden /> Tenants
        </Link>
      </Button>
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <CardsSkeleton />
      ) : (
        <>
          <PageHeader
            title={data.tenant.name}
            description={
              <span className="flex flex-wrap items-center gap-2">
                <StatusBadge status={suspended ? 'SUSPENDED' : data.tenant.subscriptionStatus} />
                <span>{humanize(data.tenant.planCode)} plan</span>
                <span>· {data.tenant.slug}</span>
                {data.tenant.demo ? <Badge variant="outline">demo</Badge> : null}
              </span>
            }
            actions={
              suspended ? (
                <Button onClick={() => toggle.mutate(false)} disabled={toggle.isPending}>
                  <PlayCircle aria-hidden /> Reactivate
                </Button>
              ) : (
                <ConfirmDialog
                  destructive
                  title={`Suspend ${data.tenant.name}?`}
                  description={
                    <div className="space-y-3">
                      <p>All members lose access immediately (their requests are rejected) until you reactivate the tenant. Data is kept.</p>
                      <div className="space-y-1.5">
                        <Label htmlFor="suspend-reason">Reason (recorded in the audit log)</Label>
                        <Textarea id="suspend-reason" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Unpaid for 60 days" />
                      </div>
                    </div>
                  }
                  confirmLabel="Suspend tenant"
                  onConfirm={() => toggle.mutateAsync(true)}
                  trigger={
                    <Button variant="outline" className="text-destructive hover:text-destructive" disabled={ownOrg} title={ownOrg ? "You can't suspend your current organization" : undefined}>
                      <PauseCircle aria-hidden /> Suspend
                    </Button>
                  }
                />
              )
            }
          />
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <KpiCard label="Members" value={num(data.tenant.members)} />
            <KpiCard label="Customers" value={num(data.tenant.customers)} />
            <KpiCard label="API calls (30 days)" value={num(data.tenant.apiCalls30d)} />
            <KpiCard
              label={data.trialEndsAt ? 'Trial ends' : 'Current period ends'}
              value={date(data.trialEndsAt ?? data.currentPeriodEnd)}
              hint={`Billing: ${data.billingEmail ?? 'not set'}`}
            />
          </div>
          {data.usage.length ? (
            <ChartCard
              title="API usage"
              description="Daily API calls, last 30 days"
              rows={data.usage}
              columns={[
                { header: 'Day', value: (r) => date(r.day) },
                { header: 'API calls', value: (r) => num(r.apiCalls), align: 'right' },
              ]}
            >
              <DailyCountChart data={data.usage} label="API calls" />
            </ChartCard>
          ) : null}
          <div className="grid gap-4 xl:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>Members</CardTitle>
                <CardDescription>People with access to this tenant</CardDescription>
              </CardHeader>
              <CardContent>
                <DataTable
                  caption="Tenant members"
                  data={data.members}
                  isLoading={false}
                  rowKey={(m) => m.id}
                  columns={[
                    {
                      key: 'name',
                      header: 'Member',
                      cell: (m) => (
                        <div>
                          <div className="font-medium">{m.fullName}</div>
                          <div className="text-xs text-muted-foreground">{m.email}</div>
                        </div>
                      ),
                    },
                    { key: 'role', header: 'Role', cell: (m) => <Badge variant="secondary">{m.role.toLowerCase()}</Badge> },
                    { key: 'last', header: 'Last sign-in', cell: (m) => relative(m.lastLoginAt), className: 'hidden sm:table-cell' },
                  ]}
                />
              </CardContent>
            </Card>
            <Card>
              <CardHeader>
                <CardTitle>Nimbus invoices</CardTitle>
                <CardDescription>Subscription charges to this tenant</CardDescription>
              </CardHeader>
              <CardContent>
                <DataTable
                  caption="Tenant invoices"
                  data={data.invoices}
                  isLoading={false}
                  rowKey={(i) => i.id}
                  empty={<EmptyState title="No invoices" />}
                  columns={[
                    { key: 'number', header: 'Invoice', cell: (i) => <span className="tabular">{i.number}</span> },
                    { key: 'status', header: 'Status', cell: (i) => <StatusBadge status={i.status} /> },
                    { key: 'amount', header: 'Amount', align: 'right', cell: (i) => money(i.amountCents) },
                    { key: 'issued', header: 'Issued', align: 'right', cell: (i) => date(i.issuedAt), className: 'hidden sm:table-cell' },
                  ]}
                />
              </CardContent>
            </Card>
          </div>
          <Button asChild variant="link" className="px-0">
            <Link to={`/admin/audit?organizationId=${data.tenant.id}`}>View this tenant's audit trail</Link>
          </Button>
        </>
      )}
    </div>
  )
}
