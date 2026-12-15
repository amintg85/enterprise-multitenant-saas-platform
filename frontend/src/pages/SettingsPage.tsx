import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Monitor, Moon, Sun } from 'lucide-react'
import { useTheme } from 'next-themes'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { z } from 'zod'
import { PageHeader } from '@/components/common/PageHeader'
import { ErrorState } from '@/components/common/States'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from '@/components/ui/card'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/skeleton'
import { ToggleGroupLite } from '@/components/common/ToggleGroupLite'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date } from '@/lib/format'
import { applyFieldErrors } from '@/lib/hooks'
import type { OrganizationDetail, UserView } from '@/lib/types'
import { FormField } from './auth/FormField'
import { passwordSchema } from '@/lib/validation'

export default function SettingsPage() {
  const { session, can } = useAuth()
  return (
    <div className="space-y-6">
      <PageHeader title="Settings" description="Your profile and security, and this organization's details." />
      <div className="grid gap-6 lg:grid-cols-2">
        <ProfileCard />
        <AppearanceCard />
        <PasswordCard />
        {session?.organization && can('ORG_MANAGE') ? <OrganizationCard /> : null}
      </div>
      {session?.organization && can('ORG_DELETE') ? <DangerZone /> : null}
    </div>
  )
}

const profileSchema = z.object({ fullName: z.string().trim().min(2, 'Enter your name').max(120) })

function ProfileCard() {
  const { session, reload } = useAuth()
  const form = useForm<z.infer<typeof profileSchema>>({ resolver: zodResolver(profileSchema), defaultValues: { fullName: session?.user.fullName ?? '' } })
  const mutation = useMutation({
    mutationFn: (v: z.infer<typeof profileSchema>) => api<UserView>('/api/account/profile', { method: 'PUT', body: v }),
    onSuccess: async (u) => {
      toast.success('Profile saved')
      form.reset({ fullName: u.fullName })
      await reload()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Card>
      <CardHeader>
        <CardTitle>Profile</CardTitle>
        <CardDescription>How teammates see you across organizations.</CardDescription>
      </CardHeader>
      <form className="flex flex-1 flex-col gap-6" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
        <CardContent className="space-y-4">
          <FormField label="Full name" autoComplete="name" error={form.formState.errors.fullName?.message} {...form.register('fullName')} />
          <FormField label="Email" value={session?.user.email ?? ''} readOnly disabled hint="Email changes aren't supported in this version." />
        </CardContent>
        <CardFooter>
          <Button type="submit" disabled={mutation.isPending || !form.formState.isDirty}>
            {mutation.isPending ? 'Saving…' : 'Save profile'}
          </Button>
        </CardFooter>
      </form>
    </Card>
  )
}

function AppearanceCard() {
  const { theme, setTheme } = useTheme()
  return (
    <Card>
      <CardHeader>
        <CardTitle>Appearance</CardTitle>
        <CardDescription>Stored on this device.</CardDescription>
      </CardHeader>
      <CardContent>
        <ToggleGroupLite
          label="Theme"
          value={theme ?? 'system'}
          onChange={setTheme}
          options={[
            { value: 'light', label: 'Light', icon: <Sun aria-hidden /> },
            { value: 'dark', label: 'Dark', icon: <Moon aria-hidden /> },
            { value: 'system', label: 'System', icon: <Monitor aria-hidden /> },
          ]}
        />
      </CardContent>
    </Card>
  )
}

const passwordForm = z
  .object({ currentPassword: z.string().min(1, 'Enter your current password'), newPassword: passwordSchema, confirm: z.string() })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: "Passwords don't match" })

function PasswordCard() {
  const [error, setError] = useState<string | null>(null)
  const form = useForm<z.infer<typeof passwordForm>>({ resolver: zodResolver(passwordForm), defaultValues: { currentPassword: '', newPassword: '', confirm: '' } })
  const mutation = useMutation({
    mutationFn: (v: z.infer<typeof passwordForm>) =>
      api('/api/auth/password', { method: 'POST', body: { currentPassword: v.currentPassword, newPassword: v.newPassword } }),
    onSuccess: () => {
      toast.success('Password changed. Other devices have been signed out.')
      form.reset()
      setError(null)
    },
    onError: (e) => {
      if (!applyFieldErrors(e, form.setError as never, ['currentPassword', 'newPassword'])) setError(errorMessage(e))
    },
  })
  const { errors } = form.formState
  return (
    <Card>
      <CardHeader>
        <CardTitle>Password</CardTitle>
        <CardDescription>Changing it signs you out everywhere else.</CardDescription>
      </CardHeader>
      <form className="flex flex-1 flex-col gap-6" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
        <CardContent className="space-y-4">
          {error ? (
            <Alert variant="destructive">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          ) : null}
          <FormField label="Current password" type="password" autoComplete="current-password" error={errors.currentPassword?.message} {...form.register('currentPassword')} />
          <FormField
            label="New password"
            type="password"
            autoComplete="new-password"
            hint="12 or more characters, mixing letters with numbers or symbols"
            error={errors.newPassword?.message}
            {...form.register('newPassword')}
          />
          <FormField label="Confirm new password" type="password" autoComplete="new-password" error={errors.confirm?.message} {...form.register('confirm')} />
        </CardContent>
        <CardFooter>
          <Button type="submit" disabled={mutation.isPending}>
            {mutation.isPending ? 'Updating…' : 'Change password'}
          </Button>
        </CardFooter>
      </form>
    </Card>
  )
}

const orgSchema = z.object({
  name: z.string().trim().min(2, 'Enter a name').max(120),
  billingEmail: z.union([z.literal(''), z.email('Enter a valid email address')]),
})

function OrganizationCard() {
  const { session, reload } = useAuth()
  const queryClient = useQueryClient()
  const orgId = session?.organization?.id
  const { data, error, refetch } = useQuery({ queryKey: ['organization', orgId], queryFn: () => api<OrganizationDetail>('/api/organization') })
  const form = useForm<z.infer<typeof orgSchema>>({
    resolver: zodResolver(orgSchema),
    values: data ? { name: data.name, billingEmail: data.billingEmail ?? '' } : undefined,
  })
  const mutation = useMutation({
    mutationFn: (v: z.infer<typeof orgSchema>) => api<OrganizationDetail>('/api/organization', { method: 'PUT', body: { name: v.name, billingEmail: v.billingEmail || null } }),
    onSuccess: async (o) => {
      toast.success('Organization updated')
      queryClient.setQueryData(['organization', orgId], o)
      await reload()
    },
    onError: (e) => {
      if (!applyFieldErrors(e, form.setError as never, ['name', 'billingEmail'])) toast.error(errorMessage(e))
    },
  })
  return (
    <Card>
      <CardHeader>
        <CardTitle>Organization</CardTitle>
        <CardDescription>{data ? `Workspace ID ${data.slug} · created ${date(data.createdAt)}` : 'Loading…'}</CardDescription>
      </CardHeader>
      {error ? (
        <CardContent>
          <ErrorState error={error} onRetry={() => refetch()} />
        </CardContent>
      ) : !data ? (
        <CardContent className="space-y-3">
          <Skeleton className="h-9" />
          <Skeleton className="h-9" />
        </CardContent>
      ) : (
        <form className="flex flex-1 flex-col gap-6" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
          <CardContent className="space-y-4">
            <FormField label="Organization name" error={form.formState.errors.name?.message} {...form.register('name')} />
            <FormField
              label="Billing email"
              type="email"
              hint="Receipts and billing notices go here"
              error={form.formState.errors.billingEmail?.message}
              {...form.register('billingEmail')}
            />
          </CardContent>
          <CardFooter>
            <Button type="submit" disabled={mutation.isPending || !form.formState.isDirty}>
              {mutation.isPending ? 'Saving…' : 'Save organization'}
            </Button>
          </CardFooter>
        </form>
      )}
    </Card>
  )
}

function DangerZone() {
  const { session, logout } = useAuth()
  const navigate = useNavigate()
  const [confirm, setConfirm] = useState('')
  const name = session?.organization?.name ?? ''
  const demo = session?.organization?.demo
  const mutation = useMutation({
    mutationFn: () => api('/api/organization', { method: 'DELETE', body: { confirmName: confirm } }),
    onSuccess: async () => {
      toast.success(`${name} was deleted`)
      await logout()
      navigate('/login', { replace: true })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Card className="border-destructive/40">
      <CardHeader>
        <CardTitle className="text-destructive">Delete organization</CardTitle>
        <CardDescription>
          Permanently deletes {name} with all customers, subscriptions, invoices and member access. This can't be undone.
          {demo ? ' Demo organizations are protected and cannot be deleted.' : ''}
        </CardDescription>
      </CardHeader>
      <CardFooter>
        <Dialog onOpenChange={() => setConfirm('')}>
          <DialogTrigger asChild>
            <Button variant="destructive" disabled={demo}>
              Delete organization
            </Button>
          </DialogTrigger>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>Delete {name}?</DialogTitle>
              <DialogDescription>Type the organization's name to confirm.</DialogDescription>
            </DialogHeader>
            <FormField label="Organization name" value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="off" placeholder={name} />
            <DialogFooter>
              <Button variant="destructive" disabled={confirm !== name || mutation.isPending} onClick={() => mutation.mutate()}>
                {mutation.isPending ? 'Deleting…' : 'Delete permanently'}
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      </CardFooter>
    </Card>
  )
}
