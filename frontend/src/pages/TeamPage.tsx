import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Copy, LogOut, MailPlus, MoreHorizontal, RotateCw, UserMinus, X } from 'lucide-react'
import { useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { Link, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { z } from 'zod'
import { ConfirmDialog } from '@/components/common/ConfirmDialog'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SelectField } from '@/components/common/FormControls'
import { PageHeader } from '@/components/common/PageHeader'
import { EmptyState } from '@/components/common/States'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Avatar, AvatarFallback } from '@/components/ui/avatar'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Input } from '@/components/ui/input'
import { ApiError, api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { date, initials, relative } from '@/lib/format'
import type { Invitation, InvitationCreated, Member, Role } from '@/lib/types'
import { FormField } from './auth/FormField'

const ROLE_HELP: Record<Role, string> = {
  OWNER: 'Full control, including billing and deleting the organization',
  ADMIN: 'Manage members, settings and all data; no billing changes',
  MEMBER: 'Read everything; create and edit customers and invoices',
  VIEWER: 'Read-only access',
}

export default function TeamPage() {
  const { session, can, reload, logout } = useAuth()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const orgId = session?.organization?.id
  const manage = can('MEMBERS_MANAGE')
  const members = useQuery({ queryKey: ['members', orgId], queryFn: () => api<Member[]>('/api/team/members') })
  const invitations = useQuery({
    queryKey: ['invitations', orgId],
    queryFn: () => api<Invitation[]>('/api/team/invitations'),
    enabled: manage,
  })
  const refresh = () => Promise.all([queryClient.invalidateQueries({ queryKey: ['members'] }), queryClient.invalidateQueries({ queryKey: ['invitations'] })])

  const changeRole = useMutation({
    mutationFn: ({ id, role }: { id: string; role: Role }) => api<Member>(`/api/team/members/${id}`, { method: 'PATCH', body: { role } }),
    onSuccess: async (m) => {
      toast.success(`${m.fullName} is now ${m.role.toLowerCase()}`)
      await refresh()
      if (m.userId === session?.user.id) await reload()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const removeMember = useMutation({
    mutationFn: (id: string) => api(`/api/team/members/${id}`, { method: 'DELETE' }),
    onSuccess: async () => {
      toast.success('Member removed and signed out of this organization')
      await refresh()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const leave = useMutation({
    mutationFn: () => api('/api/team/leave', { method: 'POST' }),
    onSuccess: async () => {
      toast.success(`You left ${session?.organization?.name}`)
      // The session's organization is gone; sign in again to pick another one.
      await logout()
      navigate('/login', { replace: true })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const [removing, setRemoving] = useState<Member | null>(null)
  const isOwner = session?.role === 'OWNER'
  const assignable: Role[] = isOwner ? ['OWNER', 'ADMIN', 'MEMBER', 'VIEWER'] : ['ADMIN', 'MEMBER', 'VIEWER']

  const memberColumns: Column<Member>[] = [
    {
      key: 'name',
      header: 'Member',
      cell: (m) => (
        <div className="flex items-center gap-3">
          <Avatar className="size-8">
            <AvatarFallback className="text-xs">{initials(m.fullName)}</AvatarFallback>
          </Avatar>
          <div className="min-w-0">
            <div className="font-medium">
              {m.fullName}
              {m.userId === session?.user.id ? <span className="ml-1.5 text-xs text-muted-foreground">(you)</span> : null}
            </div>
            <div className="truncate text-xs text-muted-foreground">{m.email}</div>
          </div>
        </div>
      ),
    },
    { key: 'role', header: 'Role', cell: (m) => <Badge variant={m.role === 'OWNER' ? 'default' : 'secondary'}>{m.role.toLowerCase()}</Badge> },
    { key: 'joined', header: 'Joined', cell: (m) => date(m.joinedAt), className: 'hidden md:table-cell' },
    { key: 'last', header: 'Last sign-in', cell: (m) => relative(m.lastLoginAt), className: 'hidden sm:table-cell' },
    {
      key: 'actions',
      header: '',
      align: 'right',
      cell: (m) => {
        const self = m.userId === session?.user.id
        // Admins can't change owners; nobody edits themselves here (use "Leave" instead).
        if (!manage || self || (m.role === 'OWNER' && !isOwner)) return null
        return (
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="ghost" size="icon" className="size-8" aria-label={`Manage ${m.fullName}`}>
                <MoreHorizontal aria-hidden />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-64">
              <DropdownMenuLabel>Role</DropdownMenuLabel>
              <DropdownMenuRadioGroup value={m.role} onValueChange={(role) => changeRole.mutate({ id: m.id, role: role as Role })}>
                {assignable.map((r) => (
                  <DropdownMenuRadioItem key={r} value={r} className="flex-col items-start gap-0">
                    <span className="capitalize">{r.toLowerCase()}</span>
                    <span className="text-xs text-muted-foreground">{ROLE_HELP[r]}</span>
                  </DropdownMenuRadioItem>
                ))}
              </DropdownMenuRadioGroup>
              <DropdownMenuSeparator />
              <DropdownMenuItem
                variant="destructive"
                onSelect={() => setRemoving(m)}
              >
                <UserMinus aria-hidden /> Remove from organization
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        )
      },
    },
  ]

  return (
    <div className="space-y-6">
      <PageHeader
        title="Team"
        description="People with access to this organization and what they can do."
        actions={
          <>
            {manage ? <InviteDialog assignable={assignable.filter((r) => r !== 'OWNER')} onInvited={refresh} /> : null}
            <ConfirmDialog
              destructive
              title={`Leave ${session?.organization?.name}?`}
              description="You'll lose access to this organization's data straight away. An owner or admin would have to invite you again."
              confirmLabel="Leave organization"
              onConfirm={() => leave.mutateAsync()}
              trigger={
                <Button variant="outline">
                  <LogOut aria-hidden /> Leave
                </Button>
              }
            />
          </>
        }
      />
      <Card>
        <CardHeader>
          <CardTitle>Members</CardTitle>
          <CardDescription>{members.data ? `${members.data.length} people` : 'Loading…'}</CardDescription>
        </CardHeader>
        <CardContent>
          <DataTable
            caption="Members"
            columns={memberColumns}
            data={members.data}
            isLoading={members.isLoading}
            error={members.error}
            onRetry={() => members.refetch()}
            rowKey={(m) => m.id}
          />
        </CardContent>
      </Card>
      <ConfirmDialog
        destructive
        open={removing !== null}
        onOpenChange={(o) => !o && setRemoving(null)}
        title={`Remove ${removing?.fullName ?? 'member'}?`}
        description={`They lose access to ${session?.organization?.name} immediately and are signed out of it on every device.`}
        confirmLabel="Remove member"
        onConfirm={() => (removing ? removeMember.mutateAsync(removing.id) : undefined)}
      />
      {manage ? (
        <Card>
          <CardHeader>
            <CardTitle>Pending invitations</CardTitle>
            <CardDescription>Invitations expire after 7 days. Pending invitations count toward your plan's seat limit.</CardDescription>
          </CardHeader>
          <CardContent>
            <DataTable
              caption="Pending invitations"
              data={invitations.data}
              isLoading={invitations.isLoading}
              error={invitations.error}
              onRetry={() => invitations.refetch()}
              rowKey={(i) => i.id}
              empty={<EmptyState icon={<MailPlus className="size-8" aria-hidden />} title="No pending invitations" />}
              columns={[
                { key: 'email', header: 'Email', cell: (i) => <span className="font-medium">{i.email}</span> },
                { key: 'role', header: 'Role', cell: (i) => <Badge variant="secondary">{i.role.toLowerCase()}</Badge> },
                { key: 'by', header: 'Invited by', cell: (i) => i.invitedBy ?? '—', className: 'hidden md:table-cell' },
                { key: 'expires', header: 'Expires', cell: (i) => relative(i.expiresAt), className: 'hidden sm:table-cell' },
                { key: 'actions', header: '', align: 'right', cell: (i) => <InvitationActions invitation={i} onChange={refresh} /> },
              ]}
            />
          </CardContent>
        </Card>
      ) : null}
    </div>
  )
}

function InvitationActions({ invitation, onChange }: { invitation: Invitation; onChange: () => Promise<unknown> }) {
  const [link, setLink] = useState<InvitationCreated | null>(null)
  const resend = useMutation({
    mutationFn: () => api<InvitationCreated>(`/api/team/invitations/${invitation.id}/resend`, { method: 'POST' }),
    onSuccess: async (created) => {
      setLink(created)
      await onChange()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const revoke = useMutation({
    mutationFn: () => api(`/api/team/invitations/${invitation.id}`, { method: 'DELETE' }),
    onSuccess: async () => {
      toast.success(`Invitation for ${invitation.email} revoked`)
      await onChange()
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <>
      <div className="flex justify-end gap-1">
        <Button variant="ghost" size="sm" onClick={() => resend.mutate()} disabled={resend.isPending}>
          <RotateCw aria-hidden /> Resend
        </Button>
        <Button variant="ghost" size="sm" className="text-destructive hover:text-destructive" onClick={() => revoke.mutate()} disabled={revoke.isPending}>
          <X aria-hidden /> Revoke
        </Button>
      </div>
      <InviteLinkDialog created={link} onClose={() => setLink(null)} />
    </>
  )
}

const inviteSchema = z.object({ email: z.email('Enter a valid email address'), role: z.enum(['ADMIN', 'MEMBER', 'VIEWER']) })
type InviteValues = z.infer<typeof inviteSchema>

function InviteDialog({ assignable, onInvited }: { assignable: Role[]; onInvited: () => Promise<unknown> }) {
  const [open, setOpen] = useState(false)
  const [created, setCreated] = useState<InvitationCreated | null>(null)
  const [formError, setFormError] = useState<{ message: string; upgrade: boolean } | null>(null)
  const form = useForm<InviteValues>({ resolver: zodResolver(inviteSchema), defaultValues: { email: '', role: 'MEMBER' } })
  const mutation = useMutation({
    mutationFn: (v: InviteValues) => api<InvitationCreated>('/api/team/invitations', { method: 'POST', body: v }),
    onSuccess: async (c) => {
      setOpen(false)
      form.reset()
      setCreated(c)
      await onInvited()
    },
    onError: (e) => setFormError({ message: errorMessage(e), upgrade: e instanceof ApiError && e.code === 'plan_limit' }),
  })
  return (
    <>
      <Dialog open={open} onOpenChange={(o) => (setOpen(o), setFormError(null))}>
        <DialogTrigger asChild>
          <Button>
            <MailPlus aria-hidden /> Invite member
          </Button>
        </DialogTrigger>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle>Invite a teammate</DialogTitle>
            <DialogDescription>They'll get a link to join this organization with the role you choose.</DialogDescription>
          </DialogHeader>
          <form id="invite-form" className="space-y-4" noValidate onSubmit={form.handleSubmit((v) => mutation.mutate(v))}>
            {formError ? (
              <Alert variant="destructive">
                <AlertTitle>Couldn't send the invitation</AlertTitle>
                <AlertDescription>
                  {formError.message}
                  {formError.upgrade ? <Link to="/billing" className="mt-1 block font-medium underline">Compare plans</Link> : null}
                </AlertDescription>
              </Alert>
            ) : null}
            <FormField label="Email" type="email" autoComplete="off" error={form.formState.errors.email?.message} {...form.register('email')} />
            <Controller
              control={form.control}
              name="role"
              render={({ field }) => (
                <SelectField
                  label="Role"
                  value={field.value}
                  onChange={field.onChange}
                  options={assignable.map((r) => ({
                    value: r,
                    label: (
                      <span>
                        <span className="capitalize">{r.toLowerCase()}</span>
                        <span className="ml-2 text-xs text-muted-foreground">{ROLE_HELP[r]}</span>
                      </span>
                    ),
                  }))}
                />
              )}
            />
          </form>
          <DialogFooter>
            <Button variant="outline" onClick={() => setOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" form="invite-form" disabled={mutation.isPending}>
              {mutation.isPending ? 'Sending…' : 'Send invitation'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
      <InviteLinkDialog created={created} onClose={() => setCreated(null)} />
    </>
  )
}

/** Shows the accept link so invitations work even when no mail server is configured. */
function InviteLinkDialog({ created, onClose }: { created: InvitationCreated | null; onClose: () => void }) {
  return (
    <Dialog open={created !== null} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>Invitation ready</DialogTitle>
          <DialogDescription>
            {created?.emailSent
              ? `We emailed ${created.invitation.email}. You can also share this link directly.`
              : `Email delivery is off, so share this link with ${created?.invitation.email}.`}
          </DialogDescription>
        </DialogHeader>
        <div className="flex gap-2">
          <Input readOnly value={created?.acceptUrl ?? ''} aria-label="Invitation link" onFocus={(e) => e.currentTarget.select()} />
          <Button
            variant="outline"
            onClick={async () => {
              try {
                await navigator.clipboard.writeText(created?.acceptUrl ?? '')
                toast.success('Link copied')
              } catch {
                toast.error('Copy failed. Select the link and copy it manually.')
              }
            }}
          >
            <Copy aria-hidden /> Copy
          </Button>
        </div>
        <p className="text-xs text-muted-foreground">The link works once and expires in 7 days. Resending creates a new link and disables this one.</p>
        <DialogFooter>
          <Button onClick={onClose}>Done</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
