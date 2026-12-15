import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { DataTable, type Column } from '@/components/common/DataTable'
import { FilterSelect } from '@/components/common/FormControls'
import { PageHeader } from '@/components/common/PageHeader'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { api } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date, money } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { Page, Subscription } from '@/lib/types'
import { SubscriptionActions } from './customers/RecordDialogs'

export default function SubscriptionsPage() {
  const { can, session } = useAuth()
  const t = useTableParams({ sort: 'startedAt,desc' })
  const query = { q: t.get('q'), status: t.get('status'), page: t.page, size: 20, sort: t.get('sort') }
  const { data, isLoading, isFetching, error, refetch } = useQuery({
    queryKey: ['subscriptions', session?.organization?.id, query],
    queryFn: () => api<Page<Subscription>>('/api/subscriptions', { query }),
    placeholderData: keepPreviousData,
  })
  const columns: Column<Subscription>[] = [
    {
      key: 'customer',
      header: 'Customer',
      cell: (s) => (
        <Link to={`/customers/${s.customerId}`} className="font-medium hover:underline">
          {s.customerName}
        </Link>
      ),
    },
    { key: 'plan', header: 'Plan', sort: 'planName', cell: (s) => s.planName },
    { key: 'status', header: 'Status', sort: 'status', cell: (s) => <StatusBadge status={s.status} /> },
    { key: 'mrr', header: 'MRR', sort: 'mrrCents', align: 'right', cell: (s) => money(s.mrrCents) },
    { key: 'started', header: 'Started', sort: 'startedAt', align: 'right', cell: (s) => date(s.startedAt), className: 'hidden sm:table-cell' },
    ...(can('CUSTOMERS_WRITE') ? [{ key: 'actions', header: '', align: 'right' as const, cell: (s: Subscription) => <SubscriptionActions subscription={s} /> }] : []),
  ]
  return (
    <div className="space-y-6">
      <PageHeader title="Subscriptions" description="Recurring plans across all customers. Open a customer to add a new subscription." />
      <div className="flex flex-col gap-2 sm:flex-row" role="search">
        <SearchInput label="Search subscriptions" placeholder="Search plan or customer" value={query.q} onChange={(q) => t.set({ q })} />
        <FilterSelect
          label="Statuses"
          value={query.status}
          onChange={(status) => t.set({ status })}
          options={[
            { value: 'ACTIVE', label: 'Active' },
            { value: 'TRIALING', label: 'Trialing' },
            { value: 'PAST_DUE', label: 'Past due' },
            { value: 'CANCELED', label: 'Canceled' },
          ]}
        />
      </div>
      <DataTable
        caption="Subscriptions"
        columns={columns}
        data={data}
        isLoading={isLoading || isFetching}
        error={error}
        onRetry={() => refetch()}
        rowKey={(s) => s.id}
        sort={query.sort}
        onSortChange={(sort) => t.set({ sort })}
        onPageChange={(page) => t.set({ page }, false)}
        empty={<EmptyState title="No subscriptions match" description="Try a different search or status." />}
      />
    </div>
  )
}
