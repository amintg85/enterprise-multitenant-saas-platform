import { ArrowDown, ArrowUp, ChevronLeft, ChevronRight, ChevronsUpDown } from 'lucide-react'
import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { num } from '@/lib/format'
import { cn } from '@/lib/utils'
import type { Page } from '@/lib/types'
import { EmptyState, ErrorState, TableSkeleton } from './States'

export interface Column<T> {
  key: string
  header: string
  cell: (row: T) => ReactNode
  /** API sort field; omit for non-sortable columns. */
  sort?: string
  align?: 'left' | 'right'
  className?: string
}

interface Props<T> {
  columns: Column<T>[]
  data: Page<T> | T[] | undefined
  isLoading: boolean
  error?: unknown
  onRetry?: () => void
  rowKey: (row: T) => string
  sort?: string
  onSortChange?: (sort: string) => void
  onPageChange?: (page: number) => void
  onRowClick?: (row: T) => void
  empty?: ReactNode
  caption: string
}

/** Server-driven table: sorting and paging are API parameters, so it scales to any row count. */
export function DataTable<T>({ columns, data, isLoading, error, onRetry, rowKey, sort, onSortChange, onPageChange, onRowClick, empty, caption }: Props<T>) {
  if (error) return <ErrorState error={error} onRetry={onRetry} />
  if (isLoading && !data) return <TableSkeleton cols={Math.min(columns.length, 6)} />
  const rows = Array.isArray(data) ? data : (data?.items ?? [])
  const page = Array.isArray(data) ? null : data
  const [sortField, sortDir] = (sort ?? '').split(',')

  if (rows.length === 0) return <>{empty ?? <EmptyState title="Nothing here yet" />}</>

  return (
    <div className="space-y-3">
      <div className={cn('overflow-hidden rounded-lg border bg-card', isLoading && 'opacity-70 transition-opacity')}>
        <Table>
          <caption className="sr-only">{caption}</caption>
          <TableHeader>
            <TableRow className="bg-muted/40 hover:bg-muted/40">
              {columns.map((c) => {
                const active = c.sort && sortField === c.sort
                const nextSort = c.sort ? `${c.sort},${active && sortDir !== 'asc' ? 'asc' : 'desc'}` : ''
                return (
                  <TableHead
                    key={c.key}
                    className={cn(c.align === 'right' && 'text-right', c.className)}
                    aria-sort={active ? (sortDir === 'asc' ? 'ascending' : 'descending') : undefined}
                  >
                    {c.sort && onSortChange ? (
                      <button
                        type="button"
                        className={cn('-mx-1 inline-flex items-center gap-1 rounded px-1 hover:text-foreground', c.align === 'right' && 'flex-row-reverse')}
                        onClick={() => onSortChange(nextSort)}
                      >
                        {c.header}
                        {active ? (
                          sortDir === 'asc' ? <ArrowUp className="size-3.5" aria-hidden /> : <ArrowDown className="size-3.5" aria-hidden />
                        ) : (
                          <ChevronsUpDown className="size-3.5 opacity-40" aria-hidden />
                        )}
                      </button>
                    ) : (
                      c.header
                    )}
                  </TableHead>
                )
              })}
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row) => (
              <TableRow
                key={rowKey(row)}
                className={cn(onRowClick && 'cursor-pointer')}
                onClick={onRowClick ? () => onRowClick(row) : undefined}
              >
                {columns.map((c) => (
                  <TableCell key={c.key} className={cn(c.align === 'right' && 'text-right tabular', c.className)}>
                    {c.cell(row)}
                  </TableCell>
                ))}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      {page && onPageChange ? (
        <div className="flex flex-col items-center justify-between gap-2 text-sm text-muted-foreground sm:flex-row">
          <span>
            {num(page.page * page.size + 1)}–{num(page.page * page.size + rows.length)} of {num(page.totalElements)}
          </span>
          <div className="flex items-center gap-2">
            <Button variant="outline" size="sm" disabled={page.page === 0} onClick={() => onPageChange(page.page - 1)} aria-label="Previous page">
              <ChevronLeft aria-hidden /> Previous
            </Button>
            <span aria-live="polite">
              Page {page.page + 1} of {Math.max(1, page.totalPages)}
            </span>
            <Button
              variant="outline"
              size="sm"
              disabled={page.page + 1 >= page.totalPages}
              onClick={() => onPageChange(page.page + 1)}
              aria-label="Next page"
            >
              Next <ChevronRight aria-hidden />
            </Button>
          </div>
        </div>
      ) : null}
    </div>
  )
}
