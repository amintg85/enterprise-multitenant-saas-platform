import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Building2 } from 'lucide-react'
import { Link, useNavigate } from 'react-router'
import { DataTable, type Column } from '@/components/common/DataTable'
import { FilterSelect } from '@/components/common/FormControls'
import { PageHeader } from '@/components/common/PageHeader'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/States'
import { StatusBadge } from '@/components/common/StatusBadge'
import { Badge } from '@/components/ui/badge'
import { api } from '@/lib/api'
import { date, humanize, num } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { Page, TenantRow } from '@/lib/types'

const columns: Column<TenantRow>[] = [
  {
    key: 'name',
    header: 'Tenant',
    sort: 'name',
    cell: (r) => (
      <div>
        <Link to={`/admin/tenants/${r.id}`} className="font-medium hover:underline" onClick={(e) => e.stopPropagation()}>
          {r.name}
        </Link>
        <div className="text-xs text-muted-foreground">
          {r.slug}
          {r.demo ? (
            <Badge variant="outline" className="ml-2 h-4 px-1 text-[10px]">
              demo
            </Badge>
          ) : null}
        </div>
      </div>
    ),
  },
  { key: 'plan', header: 'Plan', cell: (r) => humanize(r.planCode) },
  { key: 'status', header: 'Status', cell: (r) => <StatusBadge status={r.status === 'SUSPENDED' ? 'SUSPENDED' : r.subscriptionStatus} /> },
  { key: 'members', header: 'Members', sort: 'members', align: 'right', cell: (r) => num(r.members), className: 'hidden md:table-cell' },
  { key: 'customers', header: 'Customers', sort: 'customers', align: 'right', cell: (r) => num(r.customers), className: 'hidden md:table-cell' },
  { key: 'api', header: 'API calls (30d)', sort: 'apiCalls30d', align: 'right', cell: (r) => num(r.apiCalls30d), className: 'hidden lg:table-cell' },
  { key: 'created', header: 'Created', sort: 'createdAt', align: 'right', cell: (r) => date(r.createdAt), className: 'hidden sm:table-cell' },
]

export default function TenantsPage() {
  const navigate = useNavigate()
  const t = useTableParams({ sort: 'createdAt,desc' })
  const query = { q: t.get('q'), status: t.get('status'), plan: t.get('plan'), page: t.page, size: 20, sort: t.get('sort') }
  const { data, isLoading, isFetching, error, refetch } = useQuery({
    queryKey: ['admin', 'tenants', query],
    queryFn: () => api<Page<TenantRow>>('/api/admin/tenants', { query }),
    placeholderData: keepPreviousData,
  })
  return (
    <div className="space-y-6">
      <PageHeader title="Tenants" description="Every organization on Nimbus. Open one to review usage or suspend access." />
      <div className="flex flex-col gap-2 sm:flex-row" role="search">
        <SearchInput label="Search tenants" placeholder="Search name or slug" value={query.q} onChange={(q) => t.set({ q })} />
        <FilterSelect
          label="Statuses"
          value={query.status}
          onChange={(status) => t.set({ status })}
          options={[
            { value: 'ACTIVE', label: 'Active' },
            { value: 'TRIALING', label: 'Trialing' },
            { value: 'PAST_DUE', label: 'Past due' },
            { value: 'CANCELED', label: 'Canceled' },
            { value: 'SUSPENDED', label: 'Suspended' },
          ]}
        />
        <FilterSelect
          label="Plans"
          value={query.plan}
          onChange={(plan) => t.set({ plan })}
          options={[
            { value: 'STARTER', label: 'Starter' },
            { value: 'GROWTH', label: 'Growth' },
            { value: 'ENTERPRISE', label: 'Enterprise' },
          ]}
        />
      </div>
      <DataTable
        caption="Tenants"
        columns={columns}
        data={data}
        isLoading={isLoading || isFetching}
        error={error}
        onRetry={() => refetch()}
        rowKey={(r) => r.id}
        sort={query.sort}
        onSortChange={(sort) => t.set({ sort })}
        onPageChange={(page) => t.set({ page }, false)}
        onRowClick={(r) => navigate(`/admin/tenants/${r.id}`)}
        empty={<EmptyState icon={<Building2 className="size-8" aria-hidden />} title="No tenants match" />}
      />
    </div>
  )
}
