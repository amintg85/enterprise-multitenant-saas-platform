import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, CheckCheck } from 'lucide-react'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { PageHeader } from '@/components/common/PageHeader'
import { EmptyState, ErrorState, TableSkeleton } from '@/components/common/States'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { dateTime, relative } from '@/lib/format'
import { useTableParams } from '@/lib/hooks'
import type { Notification, Page } from '@/lib/types'
import { cn } from '@/lib/utils'

export default function NotificationsPage() {
  const { session } = useAuth()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const t = useTableParams({ view: 'all' })
  const unread = t.get('view') === 'unread'
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['notifications', session?.organization?.id, unread, t.page],
    queryFn: () => api<Page<Notification>>('/api/notifications', { query: { unread, page: t.page, size: 20 } }),
    placeholderData: keepPreviousData,
  })
  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['notifications'] })
  const markRead = useMutation({ mutationFn: (id: string) => api(`/api/notifications/${id}/read`, { method: 'POST' }), onSuccess: invalidate })
  const markAll = useMutation({
    mutationFn: () => api('/api/notifications/read-all', { method: 'POST' }),
    onSuccess: async () => {
      toast.success('All notifications marked as read')
      await invalidate()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title="Notifications"
        description="Updates about billing, your team and your account in this organization."
        actions={
          <Button variant="outline" onClick={() => markAll.mutate()} disabled={markAll.isPending}>
            <CheckCheck aria-hidden /> Mark all as read
          </Button>
        }
      />
      <Tabs value={unread ? 'unread' : 'all'} onValueChange={(view) => t.set({ view })}>
        <TabsList>
          <TabsTrigger value="all">All</TabsTrigger>
          <TabsTrigger value="unread">Unread</TabsTrigger>
        </TabsList>
      </Tabs>
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <TableSkeleton rows={5} cols={1} />
      ) : data.items.length === 0 ? (
        <EmptyState icon={<Bell className="size-8" aria-hidden />} title={unread ? "You're all caught up" : 'No notifications yet'} />
      ) : (
        <Card className="py-0">
          <CardContent className="px-0">
            <ul className="divide-y">
              {data.items.map((n) => (
                <li key={n.id} className={cn('flex gap-4 px-5 py-4', !n.read && 'bg-primary/[0.04]')}>
                  <span className={cn('mt-1.5 size-2 shrink-0 rounded-full', n.read ? 'bg-transparent' : 'bg-primary')} aria-hidden />
                  <div className="min-w-0 flex-1">
                    <p className="font-medium">
                      {n.title}
                      {!n.read ? <span className="sr-only"> (unread)</span> : null}
                    </p>
                    <p className="mt-0.5 text-sm text-muted-foreground">{n.body}</p>
                    <time dateTime={n.createdAt} title={dateTime(n.createdAt)} className="mt-1 block text-xs text-muted-foreground">
                      {relative(n.createdAt)}
                    </time>
                  </div>
                  <div className="flex shrink-0 flex-col items-end gap-1 sm:flex-row sm:items-start">
                    {n.link ? (
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => {
                          if (!n.read) markRead.mutate(n.id)
                          navigate(n.link!)
                        }}
                      >
                        Open
                      </Button>
                    ) : null}
                    {!n.read ? (
                      <Button variant="ghost" size="sm" onClick={() => markRead.mutate(n.id)}>
                        Mark read
                      </Button>
                    ) : null}
                  </div>
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
      {data && data.totalPages > 1 ? (
        <div className="flex items-center justify-end gap-2 text-sm">
          <Button variant="outline" size="sm" disabled={t.page === 0} onClick={() => t.set({ page: t.page - 1 }, false)}>
            Previous
          </Button>
          <span>
            Page {t.page + 1} of {data.totalPages}
          </span>
          <Button variant="outline" size="sm" disabled={t.page + 1 >= data.totalPages} onClick={() => t.set({ page: t.page + 1 }, false)}>
            Next
          </Button>
        </div>
      ) : null}
    </div>
  )
}
