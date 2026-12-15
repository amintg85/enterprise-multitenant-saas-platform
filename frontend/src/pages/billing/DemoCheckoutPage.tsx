import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Check, FlaskConical, Lock } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { ErrorState } from '@/components/common/States'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from '@/components/ui/card'
import { Separator } from '@/components/ui/separator'
import { Skeleton } from '@/components/ui/skeleton'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { money } from '@/lib/format'
import type { DemoCheckout, SubscriptionSummary } from '@/lib/types'

/** Local stand-in for Stripe Checkout when no Stripe keys are configured. Nothing is charged. */
export default function DemoCheckoutPage() {
  const { id = '' } = useParams()
  const { reload } = useAuth()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { data, isLoading, error, refetch } = useQuery({ queryKey: ['demo-checkout', id], queryFn: () => api<DemoCheckout>(`/api/billing/demo-checkout/${id}`) })
  const complete = useMutation({
    mutationFn: () => api<SubscriptionSummary>(`/api/billing/demo-checkout/${id}/complete`, { method: 'POST' }),
    onSuccess: async (s) => {
      toast.success(`You're on ${s.plan.name}. A paid invoice was added to your billing history.`)
      await reload()
      await queryClient.invalidateQueries({ queryKey: ['billing'] })
      navigate('/billing', { replace: true })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <div className="mx-auto max-w-lg space-y-4">
      <Button asChild variant="ghost" size="sm" className="-ml-2">
        <Link to="/billing">
          <ArrowLeft aria-hidden /> Back to billing
        </Link>
      </Button>
      {error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : isLoading || !data ? (
        <Skeleton className="h-96 rounded-xl" />
      ) : (
        <Card>
          <CardHeader>
            <CardDescription>{data.organizationName}</CardDescription>
            <CardTitle className="text-xl">Subscribe to {data.plan.name}</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <Alert>
              <FlaskConical aria-hidden />
              <AlertDescription>
                Demo checkout: confirming sends signed <code>checkout.session.completed</code> and <code>invoice.paid</code> events through webhook
                verification. No payment is taken.
              </AlertDescription>
            </Alert>
            <ul className="space-y-1.5 text-sm">
              {data.plan.features.map((f) => (
                <li key={f} className="flex gap-2">
                  <Check className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
                  {f}
                </li>
              ))}
            </ul>
            <Separator />
            <div className="flex items-baseline justify-between">
              <span className="text-sm text-muted-foreground">Due today</span>
              <span className="text-2xl font-semibold tabular">{money(data.plan.monthlyPriceCents)}</span>
            </div>
            {data.status !== 'OPEN' ? (
              <Alert variant="destructive">
                <AlertDescription>This checkout is {data.status.toLowerCase()}. Start a new one from the billing page.</AlertDescription>
              </Alert>
            ) : null}
          </CardContent>
          <CardFooter className="flex-col gap-2">
            <Button className="w-full" size="lg" disabled={data.status !== 'OPEN' || complete.isPending} onClick={() => complete.mutate()}>
              <Lock aria-hidden /> {complete.isPending ? 'Processing…' : `Confirm demo payment of ${money(data.plan.monthlyPriceCents)}`}
            </Button>
            <Button asChild variant="ghost" className="w-full">
              <Link to="/billing">Cancel</Link>
            </Button>
          </CardFooter>
        </Card>
      )}
    </div>
  )
}
