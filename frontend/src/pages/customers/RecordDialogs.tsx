import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { MoreHorizontal } from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { SelectField } from '@/components/common/FormControls'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { api, errorMessage } from '@/lib/api'
import { money } from '@/lib/format'
import { applyFieldErrors } from '@/lib/hooks'
import type { Invoice, Subscription, SubscriptionStatus } from '@/lib/types'
import { FormField } from '@/pages/auth/FormField'

const today = () => new Date().toISOString().slice(0, 10)
const plusDays = (iso: string, days: number) => {
  const d = new Date(`${iso}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + days)
  return d.toISOString().slice(0, 10)
}
const dollars = z
  .string()
  .trim()
  .regex(/^\d+(\.\d{1,2})?$/, 'Enter an amount like 49 or 49.99')

/** Records change revenue figures everywhere, so every write refreshes the lists, the customer and analytics. */
function useInvalidateRecords() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all(['customers', 'customer', 'subscriptions', 'invoices', 'analytics'].map((k) => queryClient.invalidateQueries({ queryKey: [k] })))
}

// ------------------------------------------------------------------ subscriptions

const subSchema = z.object({
  planName: z.string().trim().min(1, 'Enter a plan name').max(80),
  mrr: dollars.refine((v) => Number(v) <= 1_000_000, 'Too large'),
  status: z.enum(['ACTIVE', 'TRIALING', 'PAST_DUE']),
  startedOn: z.string().refine((v) => v <= today(), "Start date can't be in the future"),
})
type SubValues = z.infer<typeof subSchema>

export function SubscriptionFormDialog({ customerId, trigger }: { customerId: string; trigger: ReactNode }) {
  const [open, setOpen] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const invalidate = useInvalidateRecords()
  const form = useForm<SubValues>({
    resolver: zodResolver(subSchema),
    defaultValues: { planName: '', mrr: '', status: 'ACTIVE', startedOn: today() },
  })
  const mutation = useMutation({
    mutationFn: (v: SubValues) =>
      api<Subscription>('/api/subscriptions', {
        method: 'POST',
        body: { customerId, planName: v.planName, mrrCents: Math.round(Number(v.mrr) * 100), status: v.status, startedOn: v.startedOn },
      }),
    onSuccess: async (s) => {
      toast.success(`${s.planName} subscription started`)
      setOpen(false)
      form.reset()
      await invalidate()
    },
    onError: (e) => {
      if (!applyFieldErrors(e, form.setError as never, ['planName', 'status', 'startedOn'])) setFormError(errorMessage(e))
    },
  })
  const { errors } = form.formState
  return (
    <Dialog open={open} onOpenChange={(o) => (setOpen(o), setFormError(null))}>
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Add subscription</DialogTitle>
          <DialogDescription>Recurring revenue from this customer, billed monthly.</DialogDescription>
        </DialogHeader>
        <form id="sub-form" className="space-y-4" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
          {formError ? (
            <Alert variant="destructive">
              <AlertDescription>{formError}</AlertDescription>
            </Alert>
          ) : null}
          <FormField label="Plan name" placeholder="e.g. Pro annual" error={errors.planName?.message} {...form.register('planName')} />
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Monthly amount (USD)" inputMode="decimal" placeholder="149.00" error={errors.mrr?.message} {...form.register('mrr')} />
            <FormField label="Start date" type="date" max={today()} error={errors.startedOn?.message} {...form.register('startedOn')} />
          </div>
          <Controller
            control={form.control}
            name="status"
            render={({ field }) => (
              <SelectField
                label="Status"
                value={field.value}
                onChange={field.onChange}
                options={[
                  { value: 'ACTIVE', label: 'Active' },
                  { value: 'TRIALING', label: 'Trialing' },
                  { value: 'PAST_DUE', label: 'Past due' },
                ]}
              />
            )}
          />
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => setOpen(false)}>
            Cancel
          </Button>
          <Button type="submit" form="sub-form" disabled={mutation.isPending}>
            {mutation.isPending ? 'Saving…' : 'Add subscription'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

const NEXT: Record<SubscriptionStatus, { status: SubscriptionStatus; label: string }[]> = {
  TRIALING: [
    { status: 'ACTIVE', label: 'Convert to active' },
    { status: 'CANCELED', label: 'Cancel subscription' },
  ],
  ACTIVE: [
    { status: 'PAST_DUE', label: 'Mark past due' },
    { status: 'CANCELED', label: 'Cancel subscription' },
  ],
  PAST_DUE: [
    { status: 'ACTIVE', label: 'Mark active (recovered)' },
    { status: 'CANCELED', label: 'Cancel subscription' },
  ],
  CANCELED: [],
}

export function SubscriptionActions({ subscription }: { subscription: Subscription }) {
  const invalidate = useInvalidateRecords()
  const mutation = useMutation({
    mutationFn: (status: SubscriptionStatus) => api<Subscription>(`/api/subscriptions/${subscription.id}`, { method: 'PATCH', body: { status } }),
    onSuccess: async (s) => {
      toast.success(`${s.planName} is now ${s.status.toLowerCase().replace('_', ' ')}`)
      await invalidate()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const options = NEXT[subscription.status]
  if (options.length === 0) return null
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" className="size-8" aria-label={`Actions for ${subscription.planName}`} disabled={mutation.isPending} onClick={(e) => e.stopPropagation()}>
          <MoreHorizontal aria-hidden />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuLabel>Change status</DropdownMenuLabel>
        <DropdownMenuSeparator />
        {options.map((o) => (
          <DropdownMenuItem key={o.status} variant={o.status === 'CANCELED' ? 'destructive' : 'default'} onSelect={() => mutation.mutate(o.status)}>
            {o.label}
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

// ------------------------------------------------------------------ invoices

const invSchema = z
  .object({
    subscriptionId: z.string(),
    amount: dollars.refine((v) => Number(v) >= 0.01, 'Enter at least $0.01').refine((v) => Number(v) <= 1_000_000, 'Too large'),
    issuedOn: z.string().min(1, 'Required'),
    dueOn: z.string().min(1, 'Required'),
  })
  .refine((v) => v.dueOn >= v.issuedOn, { path: ['dueOn'], message: "Due date can't be before the issue date" })
type InvValues = z.infer<typeof invSchema>

export function InvoiceFormDialog({ customerId, subscriptions, trigger }: { customerId: string; subscriptions: Subscription[]; trigger: ReactNode }) {
  const [open, setOpen] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const invalidate = useInvalidateRecords()
  const live = subscriptions.filter((s) => s.status !== 'CANCELED')
  const defaults = (): InvValues => ({
    subscriptionId: live[0]?.id ?? 'none',
    amount: live[0] ? (live[0].mrrCents / 100).toFixed(2) : '',
    issuedOn: today(),
    dueOn: plusDays(today(), 14),
  })
  const form = useForm<InvValues>({ resolver: zodResolver(invSchema), defaultValues: defaults() })
  const mutation = useMutation({
    mutationFn: (v: InvValues) =>
      api<Invoice>('/api/invoices', {
        method: 'POST',
        body: {
          customerId,
          subscriptionId: v.subscriptionId === 'none' ? null : v.subscriptionId,
          amountCents: Math.round(Number(v.amount) * 100),
          issuedOn: v.issuedOn,
          dueOn: v.dueOn,
        },
      }),
    onSuccess: async (inv) => {
      toast.success(`Invoice ${inv.number} created for ${money(inv.amountCents)}`)
      setOpen(false)
      await invalidate()
    },
    onError: (e) => {
      if (!applyFieldErrors(e, form.setError as never, ['issuedOn', 'dueOn'])) setFormError(errorMessage(e))
    },
  })
  const { errors } = form.formState
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o)
        setFormError(null)
        if (o) form.reset(defaults())
      }}
    >
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Create invoice</DialogTitle>
          <DialogDescription>Invoice numbers are assigned automatically and never reused.</DialogDescription>
        </DialogHeader>
        <form id="inv-form" className="space-y-4" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
          {formError ? (
            <Alert variant="destructive">
              <AlertDescription>{formError}</AlertDescription>
            </Alert>
          ) : null}
          <Controller
            control={form.control}
            name="subscriptionId"
            render={({ field }) => (
              <SelectField
                label="Subscription"
                value={field.value}
                onChange={(v) => {
                  field.onChange(v)
                  const s = live.find((x) => x.id === v)
                  if (s) form.setValue('amount', (s.mrrCents / 100).toFixed(2))
                }}
                options={[
                  ...live.map((s) => ({ value: s.id, label: `${s.planName} · ${money(s.mrrCents)}/mo` })),
                  { value: 'none', label: 'One-off charge (no subscription)' },
                ]}
              />
            )}
          />
          <FormField label="Amount (USD)" inputMode="decimal" error={errors.amount?.message} {...form.register('amount')} />
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Issue date" type="date" error={errors.issuedOn?.message} {...form.register('issuedOn')} />
            <FormField label="Due date" type="date" error={errors.dueOn?.message} {...form.register('dueOn')} />
          </div>
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => setOpen(false)}>
            Cancel
          </Button>
          <Button type="submit" form="inv-form" disabled={mutation.isPending}>
            {mutation.isPending ? 'Creating…' : 'Create invoice'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

export function InvoiceActions({ invoice }: { invoice: Invoice }) {
  const invalidate = useInvalidateRecords()
  const mutation = useMutation({
    mutationFn: (action: 'pay' | 'void') => api<Invoice>(`/api/invoices/${invoice.id}/${action}`, { method: 'POST' }),
    onSuccess: async (inv) => {
      toast.success(inv.status === 'PAID' ? `${inv.number} marked as paid` : `${inv.number} voided`)
      await invalidate()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  if (invoice.status !== 'OPEN') return null
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" className="size-8" aria-label={`Actions for invoice ${invoice.number}`} disabled={mutation.isPending} onClick={(e) => e.stopPropagation()}>
          <MoreHorizontal aria-hidden />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuItem onSelect={() => mutation.mutate('pay')}>Mark as paid</DropdownMenuItem>
        <DropdownMenuItem variant="destructive" onSelect={() => mutation.mutate('void')}>
          Void invoice
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
