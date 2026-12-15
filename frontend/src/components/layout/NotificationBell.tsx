import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, CheckCheck } from 'lucide-react'
import { useNavigate } from 'react-router'
import { Button } from '@/components/ui/button'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { api } from '@/lib/api'
import { relative } from '@/lib/format'
import type { Notification, Page } from '@/lib/types'
import { cn } from '@/lib/utils'

export function NotificationBell() {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const unread = useQuery({
    queryKey: ['notifications', 'unread'],
    queryFn: () => api<{ unread: number }>('/api/notifications/unread-count'),
    refetchInterval: 60_000,
  })
  const list = useQuery({
    queryKey: ['notifications', 'recent'],
    queryFn: () => api<Page<Notification>>('/api/notifications', { query: { size: 8 } }),
  })
  const markRead = useMutation({
    mutationFn: (id: string) => api(`/api/notifications/${id}/read`, { method: 'POST' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['notifications'] }),
  })
  const markAll = useMutation({
    mutationFn: () => api('/api/notifications/read-all', { method: 'POST' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['notifications'] }),
  })
  const count = unread.data?.unread ?? 0

  return (
    <Popover>
      <PopoverTrigger asChild>
        <Button variant="ghost" size="icon" className="relative" aria-label={count ? `Notifications, ${count} unread` : 'Notifications'}>
          <Bell aria-hidden />
          {count > 0 ? (
            <span className="absolute -top-0.5 -right-0.5 flex min-w-4 items-center justify-center rounded-full bg-primary px-1 text-[10px] leading-4 font-semibold text-primary-foreground">
              {count > 9 ? '9+' : count}
            </span>
          ) : null}
        </Button>
      </PopoverTrigger>
      <PopoverContent align="end" className="w-80 p-0">
        <div className="flex items-center justify-between border-b px-3 py-2">
          <span className="text-sm font-medium">Notifications</span>
          <Button variant="ghost" size="sm" disabled={count === 0 || markAll.isPending} onClick={() => markAll.mutate()}>
            <CheckCheck aria-hidden /> Mark all read
          </Button>
        </div>
        <ul className="max-h-96 overflow-auto">
          {list.data?.items.length === 0 ? <li className="px-3 py-6 text-center text-sm text-muted-foreground">You're all caught up.</li> : null}
          {list.data?.items.map((n) => (
            <li key={n.id}>
              <button
                type="button"
                className={cn('flex w-full gap-2 px-3 py-2.5 text-left hover:bg-muted/60', !n.read && 'bg-accent/40')}
                onClick={() => {
                  if (!n.read) markRead.mutate(n.id)
                  if (n.link) navigate(n.link)
                }}
              >
                <span className={cn('mt-1.5 size-2 shrink-0 rounded-full', n.read ? 'bg-transparent' : 'bg-primary')} aria-hidden />
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-medium">{n.title}</span>
                  <span className="block text-xs text-muted-foreground">{n.body}</span>
                  <span className="mt-0.5 block text-[11px] text-muted-foreground">{relative(n.createdAt)}</span>
                </span>
                {!n.read ? <span className="sr-only">Unread</span> : null}
              </button>
            </li>
          ))}
        </ul>
        <div className="border-t p-1">
          <Button variant="ghost" size="sm" className="w-full" onClick={() => navigate('/notifications')}>
            View all
          </Button>
        </div>
      </PopoverContent>
    </Popover>
  )
}
