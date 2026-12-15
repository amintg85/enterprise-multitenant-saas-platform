import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ChevronDown, ScrollText } from 'lucide-react'
import { Fragment, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { api } from '@/lib/api'
import { dateTime, humanize, relative } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { AuditEvent, Page } from '@/lib/types'
import { cn } from '@/lib/utils'
import { DataTable } from './DataTable'
import { FilterSelect } from './FormControls'
import { SearchInput } from './SearchInput'
import { EmptyState } from './States'

const CATEGORIES = ['auth', 'customer', 'subscription', 'invoice', 'member', 'invitation', 'organization', 'billing', 'account', 'platform']

/** Searchable, filterable audit trail; used for one organization and (with extra params) platform-wide. */
export function AuditLog({ endpoint, queryKey, extraQuery = {}, showOrganization = false }: {
  endpoint: string
  queryKey: unknown[]
  extraQuery?: Record<string, string>
  showOrganization?: boolean
}) {
  const t = useTableParams()
  const [expanded, setExpanded] = useState<string | null>(null)
  const query = { q: t.get('q'), action: t.get('action'), from: t.get('from'), to: t.get('to'), page: t.page, size: 25, ...extraQuery }
  const { data, isLoading, isFetching, error, refetch } = useQuery({
    queryKey: [...queryKey, query],
    queryFn: () => api<Page<AuditEvent>>(endpoint, { query }),
    placeholderData: keepPreviousData,
  })
  const filtered = Boolean(query.q || query.action || query.from || query.to)

  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-2 lg:flex-row lg:items-end" role="search">
        <SearchInput label="Search audit log" placeholder="Search summary or actor email" value={query.q} onChange={(q) => t.set({ q })} />
        <FilterSelect
          label="Categories"
          value={query.action}
          onChange={(action) => t.set({ action })}
          options={CATEGORIES.map((c) => ({ value: c, label: humanize(c) }))}
        />
        <div className="flex gap-2">
          <div className="space-y-1">
            <Label htmlFor="audit-from" className="text-xs text-muted-foreground">
              From
            </Label>
            <Input id="audit-from" type="date" className="w-40" value={query.from} max={query.to || undefined} onChange={(e) => t.set({ from: e.target.value })} />
          </div>
          <div className="space-y-1">
            <Label htmlFor="audit-to" className="text-xs text-muted-foreground">
              To
            </Label>
            <Input id="audit-to" type="date" className="w-40" value={query.to} min={query.from || undefined} onChange={(e) => t.set({ to: e.target.value })} />
          </div>
        </div>
        {filtered ? (
          <Button variant="ghost" size="sm" onClick={() => t.set({ q: '', action: '', from: '', to: '' })}>
            Clear filters
          </Button>
        ) : null}
      </div>
      <DataTable
        caption="Audit events"
        data={data}
        isLoading={isLoading || isFetching}
        error={error}
        onRetry={() => refetch()}
        rowKey={(e) => e.id}
        onPageChange={(page) => t.set({ page }, false)}
        onRowClick={(e) => setExpanded((x) => (x === e.id ? null : e.id))}
        empty={<EmptyState icon={<ScrollText className="size-8" aria-hidden />} title={filtered ? 'No events match these filters' : 'No activity recorded yet'} />}
        columns={[
          {
            key: 'when',
            header: 'When',
            cell: (e) => (
              <time dateTime={e.createdAt} title={dateTime(e.createdAt)} className="whitespace-nowrap text-muted-foreground">
                {relative(e.createdAt)}
              </time>
            ),
          },
          {
            key: 'what',
            header: 'Event',
            cell: (e) => (
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <code className="rounded bg-muted px-1.5 py-0.5 text-xs">{e.action}</code>
                  <button
                    type="button"
                    className="text-muted-foreground hover:text-foreground"
                    aria-expanded={expanded === e.id}
                    aria-label={expanded === e.id ? 'Hide details' : 'Show details'}
                    onClick={(ev) => {
                      ev.stopPropagation()
                      setExpanded((x) => (x === e.id ? null : e.id))
                    }}
                  >
                    <ChevronDown className={cn('size-4 transition-transform', expanded === e.id && 'rotate-180')} aria-hidden />
                  </button>
                </div>
                <div className="mt-1 text-sm">{e.summary}</div>
                {expanded === e.id ? (
                  <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 rounded-md border bg-muted/30 p-3 text-xs">
                    {[
                      ['Time', dateTime(e.createdAt)],
                      ['Target', e.targetType ? `${e.targetType} ${e.targetId ?? ''}` : '—'],
                      ['IP address', e.ip ?? '—'],
                      ['Request ID', e.requestId ?? '—'],
                      ...Object.entries(e.metadata ?? {}).map(([k, v]) => [humanize(k), typeof v === 'string' ? v : JSON.stringify(v)]),
                    ].map(([k, v]) => (
                      <Fragment key={k}>
                        <dt className="text-muted-foreground">{k}</dt>
                        <dd className="font-mono break-all">{v}</dd>
                      </Fragment>
                    ))}
                  </dl>
                ) : null}
              </div>
            ),
          },
          ...(showOrganization
            ? [{ key: 'org', header: 'Organization', cell: (e: AuditEvent) => <span className="text-xs text-muted-foreground">{e.organizationId ? e.organizationId.slice(0, 8) : 'platform'}</span>, className: 'hidden xl:table-cell' }]
            : []),
          { key: 'actor', header: 'Actor', cell: (e) => <span className="text-muted-foreground">{e.actorEmail ?? 'system'}</span>, className: 'hidden md:table-cell' },
        ]}
      />
    </div>
  )
}
