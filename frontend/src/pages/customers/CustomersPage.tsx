import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Plus, Users } from 'lucide-react'
import { Link, useNavigate } from 'react-router'
import { DataTable, type Column } from '@/components/common/DataTable'
import { FilterSelect } from '@/components/common/FormControls'
import { PageHeader } from '@/components/common/PageHeader'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Button } from '@/components/ui/button'
import { api } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { countryName, date, money } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { Customer, Page } from '@/lib/types'
import { CustomerFormDialog } from './CustomerFormDialog'

const columns: Column<Customer>[] = [
  {
    key: 'name',
    header: 'Customer',
    sort: 'name',
    cell: (c) => (
      <div className="min-w-0">
        <Link to={`/customers/${c.id}`} className="font-medium hover:underline" onClick={(e) => e.stopPropagation()}>
          {c.name}
        </Link>
        <div className="truncate text-xs text-muted-foreground">{c.email}</div>
      </div>
    ),
  },
  { key: 'company', header: 'Company', sort: 'company', cell: (c) => c.company ?? '—', className: 'hidden md:table-cell' },
  { key: 'country', header: 'Country', sort: 'country', cell: (c) => countryName(c.country), className: 'hidden lg:table-cell' },
  { key: 'status', header: 'Status', sort: 'status', cell: (c) => <StatusBadge status={c.status} /> },
  { key: 'mrr', header: 'MRR', sort: 'mrrCents', align: 'right', cell: (c) => money(c.mrrCents) },
  { key: 'created', header: 'Added', sort: 'createdAt', align: 'right', cell: (c) => date(c.createdAt), className: 'hidden sm:table-cell' },
]

export default function CustomersPage() {
  const { can, session } = useAuth()
  const navigate = useNavigate()
  const t = useTableParams({ sort: 'mrrCents,desc' })
  const query = { q: t.get('q'), status: t.get('status'), page: t.page, size: 20, sort: t.get('sort') }
  const { data, isLoading, error, refetch, isFetching } = useQuery({
    queryKey: ['customers', session?.organization?.id, query],
    queryFn: () => api<Page<Customer>>('/api/customers', { query }),
    placeholderData: keepPreviousData,
  })
  const filtered = Boolean(query.q || query.status)

  return (
    <div className="space-y-6">
      <PageHeader
        title="Customers"
        description="Every account your organization bills, with lifecycle status and recurring revenue."
        actions={
          can('CUSTOMERS_WRITE') ? (
            <CustomerFormDialog
              trigger={
                <Button>
                  <Plus aria-hidden /> Add customer
                </Button>
              }
              onSaved={(c) => navigate(`/customers/${c.id}`)}
            />
          ) : null
        }
      />
      <div className="flex flex-col gap-2 sm:flex-row" role="search">
        <SearchInput label="Search customers" placeholder="Search name, email or company" value={query.q} onChange={(q) => t.set({ q })} />
        <FilterSelect
          label="Statuses"
          value={query.status}
          onChange={(status) => t.set({ status })}
          options={[
            { value: 'ACTIVE', label: 'Active' },
            { value: 'TRIAL', label: 'Trial' },
            { value: 'CHURNED', label: 'Churned' },
          ]}
        />
      </div>
      <DataTable
        caption="Customers"
        columns={columns}
        data={data}
        isLoading={isLoading || isFetching}
        error={error}
        onRetry={() => refetch()}
        rowKey={(c) => c.id}
        sort={query.sort}
        onSortChange={(sort) => t.set({ sort })}
        onPageChange={(page) => t.set({ page }, false)}
        onRowClick={(c) => navigate(`/customers/${c.id}`)}
        empty={
          <EmptyState
            icon={<Users className="size-8" aria-hidden />}
            title={filtered ? 'No customers match these filters' : 'No customers yet'}
            description={filtered ? 'Try a different search or clear the filters.' : 'Add your first customer to start tracking revenue.'}
            action={
              filtered ? (
                <Button variant="outline" size="sm" onClick={() => t.set({ q: '', status: '' })}>
                  Clear filters
                </Button>
              ) : null
            }
          />
        }
      />
    </div>
  )
}
