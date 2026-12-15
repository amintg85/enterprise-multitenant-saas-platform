import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { Link } from 'react-router'
import { DataTable, type Column } from '@/components/common/DataTable'
import { FilterSelect } from '@/components/common/FormControls'
import { PageHeader } from '@/components/common/PageHeader'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Button } from '@/components/ui/button'
import { api } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date, money } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { Invoice, Page } from '@/lib/types'
import { InvoiceActions } from './customers/RecordDialogs'

export default function InvoicesPage() {
  const { can, session } = useAuth()
  const t = useTableParams({ sort: 'issuedAt,desc' })
  const query = { q: t.get('q'), status: t.get('status'), customerId: t.get('customerId'), page: t.page, size: 20, sort: t.get('sort') }
  const { data, isLoading, isFetching, error, refetch } = useQuery({
    queryKey: ['invoices', session?.organization?.id, query],
    queryFn: () => api<Page<Invoice>>('/api/invoices', { query }),
    placeholderData: keepPreviousData,
  })
  const columns: Column<Invoice>[] = [
    { key: 'number', header: 'Invoice', sort: 'number', cell: (i) => <span className="font-medium tabular">{i.number}</span> },
    {
      key: 'customer',
      header: 'Customer',
      cell: (i) => (
        <Link to={`/customers/${i.customerId}`} className="hover:underline">
          {i.customerName}
        </Link>
      ),
    },
    { key: 'status', header: 'Status', sort: 'status', cell: (i) => <StatusBadge status={i.overdue ? 'OVERDUE' : i.status} /> },
    { key: 'amount', header: 'Amount', sort: 'amountCents', align: 'right', cell: (i) => money(i.amountCents) },
    { key: 'issued', header: 'Issued', sort: 'issuedAt', align: 'right', cell: (i) => date(i.issuedAt), className: 'hidden md:table-cell' },
    { key: 'due', header: 'Due', sort: 'dueAt', align: 'right', cell: (i) => date(i.dueAt), className: 'hidden sm:table-cell' },
    ...(can('INVOICES_WRITE') ? [{ key: 'actions', header: '', align: 'right' as const, cell: (i: Invoice) => <InvoiceActions invoice={i} /> }] : []),
  ]
  return (
    <div className="space-y-6">
      <PageHeader title="Invoices" description="Customer invoices with payment status. Overdue means open and past its due date." />
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center" role="search">
        <SearchInput label="Search invoices" placeholder="Search number or customer" value={query.q} onChange={(q) => t.set({ q })} />
        <FilterSelect
          label="Statuses"
          value={query.status}
          onChange={(status) => t.set({ status })}
          options={[
            { value: 'OPEN', label: 'Open' },
            { value: 'OVERDUE', label: 'Overdue' },
            { value: 'PAID', label: 'Paid' },
            { value: 'VOID', label: 'Void' },
            { value: 'UNCOLLECTIBLE', label: 'Uncollectible' },
          ]}
        />
        {query.customerId ? (
          <Button variant="secondary" size="sm" onClick={() => t.set({ customerId: '' })}>
            One customer only <X aria-label="Remove customer filter" />
          </Button>
        ) : null}
      </div>
      <DataTable
        caption="Invoices"
        columns={columns}
        data={data}
        isLoading={isLoading || isFetching}
        error={error}
        onRetry={() => refetch()}
        rowKey={(i) => i.id}
        sort={query.sort}
        onSortChange={(sort) => t.set({ sort })}
        onPageChange={(page) => t.set({ page }, false)}
        empty={<EmptyState title="No invoices match" description="Try a different search or status." />}
      />
    </div>
  )
}
