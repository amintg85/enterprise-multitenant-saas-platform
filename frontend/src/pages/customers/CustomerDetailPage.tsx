import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, FilePlus2, Pencil, Plus, Trash2 } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { ConfirmDialog } from '@/components/common/ConfirmDialog'
import { DataTable, type Column } from '@/components/common/DataTable'
import { KpiCard } from '@/components/common/KpiCard'
import { PageHeader } from '@/components/common/PageHeader'
import { CardsSkeleton, EmptyState, ErrorState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Button } from '@/components/ui/button'
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ApiError, api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { countryName, date, money } from '@/lib/format'
import type { CustomerDetail, Invoice, Subscription } from '@/lib/types'
import { NotFoundPage } from '../StatusPages'
import { CustomerFormDialog } from './CustomerFormDialog'
import { InvoiceActions, InvoiceFormDialog, SubscriptionActions, SubscriptionFormDialog } from './RecordDialogs'

export default function CustomerDetailPage() {
  const { id = '' } = useParams()
  const { can } = useAuth()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['customer', id],
    queryFn: () => api<CustomerDetail>(`/api/customers/${id}`),
  })
  const remove = useMutation({
    mutationFn: () => api(`/api/customers/${id}`, { method: 'DELETE' }),
    onSuccess: () => {
      toast.success('Customer deleted')
      queryClient.invalidateQueries({ queryKey: ['customers'] })
      queryClient.invalidateQueries({ queryKey: ['analytics'] })
      navigate('/customers', { replace: true })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (error instanceof ApiError && error.status === 404) return <NotFoundPage />
  const canCustomers = can('CUSTOMERS_WRITE')
  const canInvoices = can('INVOICES_WRITE')

  const subColumns: Column<Subscription>[] = [
    { key: 'plan', header: 'Plan', cell: (s) => <span className="font-medium">{s.planName}</span> },
    { key: 'status', header: 'Status', cell: (s) => <StatusBadge status={s.status} /> },
    { key: 'mrr', header: 'MRR', align: 'right', cell: (s) => money(s.mrrCents) },
    { key: 'started', header: 'Started', align: 'right', cell: (s) => date(s.startedAt), className: 'hidden sm:table-cell' },
    { key: 'canceled', header: 'Canceled', align: 'right', cell: (s) => date(s.canceledAt), className: 'hidden md:table-cell' },
    ...(canCustomers ? [{ key: 'actions', header: '', align: 'right' as const, cell: (s: Subscription) => <SubscriptionActions subscription={s} /> }] : []),
  ]
  const invColumns: Column<Invoice>[] = [
    { key: 'number', header: 'Invoice', cell: (i) => <span className="font-medium tabular">{i.number}</span> },
    { key: 'status', header: 'Status', cell: (i) => <StatusBadge status={i.overdue ? 'OVERDUE' : i.status} /> },
    { key: 'amount', header: 'Amount', align: 'right', cell: (i) => money(i.amountCents) },
    { key: 'issued', header: 'Issued', align: 'right', cell: (i) => date(i.issuedAt), className: 'hidden sm:table-cell' },
    { key: 'due', header: 'Due', align: 'right', cell: (i) => date(i.dueAt), className: 'hidden md:table-cell' },
    { key: 'paid', header: 'Paid', align: 'right', cell: (i) => date(i.paidAt), className: 'hidden lg:table-cell' },
    ...(canInvoices ? [{ key: 'actions', header: '', align: 'right' as const, cell: (i: Invoice) => <InvoiceActions invoice={i} /> }] : []),
  ]

  return (
    <div className="space-y-6">
      <Button asChild variant="ghost" size="sm" className="-ml-2">
        <Link to="/customers">
          <ArrowLeft aria-hidden /> Customers
        </Link>
      </Button>
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <CardsSkeleton count={3} />
      ) : (
        <>
          <PageHeader
            title={data.customer.name}
            description={
              <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
                <StatusBadge status={data.customer.status} />
                <span>{data.customer.email}</span>
                {data.customer.company ? <span>· {data.customer.company}</span> : null}
                <span>· {countryName(data.customer.country)}</span>
              </span>
            }
            actions={
              canCustomers ? (
                <>
                  <CustomerFormDialog
                    customer={data.customer}
                    trigger={
                      <Button variant="outline">
                        <Pencil aria-hidden /> Edit
                      </Button>
                    }
                  />
                  <ConfirmDialog
                    destructive
                    title={`Delete ${data.customer.name}?`}
                    description="This permanently removes the customer with their subscriptions and invoices. Revenue analytics will change accordingly. This can't be undone."
                    confirmLabel="Delete customer"
                    onConfirm={() => remove.mutateAsync()}
                    trigger={
                      <Button variant="outline" className="text-destructive hover:text-destructive">
                        <Trash2 aria-hidden /> Delete
                      </Button>
                    }
                  />
                </>
              ) : null
            }
          />
          <div className="grid gap-4 sm:grid-cols-3">
            <KpiCard label="Current MRR" value={money(data.customer.mrrCents)} hint={`Customer since ${date(data.customer.createdAt)}`} />
            <KpiCard label="Lifetime value (paid)" value={money(data.lifetimeValueCents)} />
            <KpiCard label="Outstanding" value={money(data.outstandingCents)} hint="Open invoices" />
          </div>
          {data.customer.notes ? (
            <Card>
              <CardHeader>
                <CardTitle className="text-base">Notes</CardTitle>
              </CardHeader>
              <CardContent className="text-sm whitespace-pre-wrap text-muted-foreground">{data.customer.notes}</CardContent>
            </Card>
          ) : null}
          <Card>
            <CardHeader>
              <CardTitle>Subscriptions</CardTitle>
              <CardDescription>Recurring plans this customer pays for</CardDescription>
              {canCustomers ? (
                <CardAction>
                  <SubscriptionFormDialog
                    customerId={data.customer.id}
                    trigger={
                      <Button size="sm" variant="outline">
                        <Plus aria-hidden /> Add subscription
                      </Button>
                    }
                  />
                </CardAction>
              ) : null}
            </CardHeader>
            <CardContent>
              <DataTable
                caption="Subscriptions"
                columns={subColumns}
                data={data.subscriptions}
                isLoading={false}
                rowKey={(s) => s.id}
                empty={<EmptyState title="No subscriptions" description="Add a subscription to start recurring revenue." />}
              />
            </CardContent>
          </Card>
          <Card>
            <CardHeader>
              <CardTitle>Invoices</CardTitle>
              <CardDescription>The 24 most recent invoices</CardDescription>
              {canInvoices ? (
                <CardAction>
                  <InvoiceFormDialog
                    customerId={data.customer.id}
                    subscriptions={data.subscriptions}
                    trigger={
                      <Button size="sm" variant="outline">
                        <FilePlus2 aria-hidden /> Create invoice
                      </Button>
                    }
                  />
                </CardAction>
              ) : null}
            </CardHeader>
            <CardContent className="space-y-3">
              <DataTable
                caption="Invoices"
                columns={invColumns}
                data={data.invoices}
                isLoading={false}
                rowKey={(i) => i.id}
                empty={<EmptyState title="No invoices yet" />}
              />
              {data.invoices.length >= 24 ? (
                <Button asChild variant="link" size="sm" className="px-0">
                  <Link to={`/invoices?customerId=${data.customer.id}`}>View all invoices for this customer</Link>
                </Button>
              ) : null}
            </CardContent>
          </Card>
        </>
      )}
    </div>
  )
}
