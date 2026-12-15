import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { SelectField, TextareaField } from '@/components/common/FormControls'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { api, errorMessage } from '@/lib/api'
import { applyFieldErrors } from '@/lib/hooks'
import type { Customer } from '@/lib/types'
import { FormField } from '@/pages/auth/FormField'

const schema = z.object({
  name: z.string().trim().min(1, 'Enter a name').max(160),
  email: z.email('Enter a valid email address').max(254),
  company: z.string().trim().max(160),
  country: z
    .string()
    .trim()
    .toUpperCase()
    .refine((v) => v === '' || /^[A-Z]{2}$/.test(v), 'Use a two-letter country code, e.g. US'),
  status: z.enum(['ACTIVE', 'TRIAL', 'CHURNED']),
  notes: z.string().max(2000),
})
type Values = z.infer<typeof schema>
const FIELDS = ['name', 'email', 'company', 'country', 'status', 'notes'] as const

export function CustomerFormDialog({ customer, trigger, onSaved }: { customer?: Customer; trigger: ReactNode; onSaved?: (c: Customer) => void }) {
  const [open, setOpen] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const form = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: {
      name: customer?.name ?? '',
      email: customer?.email ?? '',
      company: customer?.company ?? '',
      country: customer?.country ?? '',
      status: customer?.status ?? 'TRIAL',
      notes: customer?.notes ?? '',
    },
  })
  const mutation = useMutation({
    mutationFn: (v: Values) => {
      const body = { ...v, company: v.company || null, country: v.country || null, notes: v.notes || null }
      return customer
        ? api<Customer>(`/api/customers/${customer.id}`, { method: 'PUT', body })
        : api<Customer>('/api/customers', { method: 'POST', body })
    },
    onSuccess: (saved) => {
      toast.success(customer ? 'Customer updated' : `${saved.name} added`)
      queryClient.invalidateQueries({ queryKey: ['customers'] })
      queryClient.invalidateQueries({ queryKey: ['customer', saved.id] })
      queryClient.invalidateQueries({ queryKey: ['analytics'] })
      setOpen(false)
      if (!customer) form.reset()
      onSaved?.(saved)
    },
    onError: (e) => {
      if (!applyFieldErrors(e, form.setError as never, FIELDS)) setFormError(errorMessage(e))
    },
  })
  const { errors } = form.formState

  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o)
        setFormError(null)
        if (o && customer) form.reset({ ...form.getValues(), ...{ name: customer.name, email: customer.email, company: customer.company ?? '', country: customer.country ?? '', status: customer.status, notes: customer.notes ?? '' } })
      }}
    >
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{customer ? 'Edit customer' : 'Add customer'}</DialogTitle>
          <DialogDescription>{customer ? 'Update contact details and lifecycle status.' : 'Customers belong to this organization only.'}</DialogDescription>
        </DialogHeader>
        <form id="customer-form" className="space-y-4" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
          {formError ? (
            <Alert variant="destructive">
              <AlertDescription>{formError}</AlertDescription>
            </Alert>
          ) : null}
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="Name" autoComplete="off" error={errors.name?.message} {...form.register('name')} />
            <FormField label="Email" type="email" autoComplete="off" error={errors.email?.message} {...form.register('email')} />
            <FormField label="Company" autoComplete="off" error={errors.company?.message} {...form.register('company')} />
            <FormField label="Country" placeholder="US" maxLength={2} error={errors.country?.message} hint="ISO code" {...form.register('country')} />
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
                  { value: 'TRIAL', label: 'Trial' },
                  { value: 'ACTIVE', label: 'Active' },
                  { value: 'CHURNED', label: 'Churned' },
                ]}
              />
            )}
          />
          <TextareaField label="Notes" rows={3} error={errors.notes?.message} {...form.register('notes')} />
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => setOpen(false)}>
            Cancel
          </Button>
          <Button type="submit" form="customer-form" disabled={mutation.isPending}>
            {mutation.isPending ? 'Saving…' : customer ? 'Save changes' : 'Add customer'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
