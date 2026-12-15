import { useQuery } from '@tanstack/react-query'
import { api } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import type { Overview } from '@/lib/types'

export function useOverview(months = 12) {
  const { session } = useAuth()
  return useQuery({
    queryKey: ['analytics', session?.organization?.id, months],
    queryFn: () => api<Overview>('/api/analytics/overview', { query: { months } }),
  })
}
