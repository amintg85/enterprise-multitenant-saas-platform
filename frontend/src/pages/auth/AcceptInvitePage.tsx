import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import type { InvitationPreview } from '@/lib/types'
import { AuthLayout } from './AuthLayout'
import { FormField } from './FormField'
import { passwordSchema } from '@/lib/validation'

export function AcceptInvitePage() {
  const { token = '' } = useParams()
  const { acceptInvitation } = useAuth()
  const navigate = useNavigate()
  const [fullName, setFullName] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [fieldError, setFieldError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const preview = useQuery({
    queryKey: ['invitation', token],
    queryFn: () => api<InvitationPreview>(`/api/invitations/${encodeURIComponent(token)}`),
    retry: false,
  })

  if (preview.isLoading) {
    return (
      <AuthLayout title="Join your team">
        <Skeleton className="h-40" />
      </AuthLayout>
    )
  }
  if (preview.error || !preview.data) {
    return (
      <AuthLayout title="Invitation not found" subtitle="This link is invalid or has been replaced by a newer invitation.">
        <Button asChild variant="outline" className="w-full">
          <Link to="/login">Go to sign in</Link>
        </Button>
      </AuthLayout>
    )
  }
  const inv = preview.data
  const unusable = inv.status !== 'PENDING' || inv.expired

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    setFieldError(null)
    if (!inv.accountExists) {
      const check = passwordSchema.safeParse(password)
      if (!check.success) return setFieldError(check.error.issues[0]?.message ?? 'Invalid password')
      if (fullName.trim().length < 2) return setError('Enter your full name.')
    }
    setBusy(true)
    try {
      await acceptInvitation(token, { fullName: inv.accountExists ? undefined : fullName.trim(), password })
      navigate('/', { replace: true })
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <AuthLayout
      title={`Join ${inv.organizationName}`}
      subtitle={
        <>
          You were invited as <strong>{inv.role.toLowerCase()}</strong> ({inv.email}).
        </>
      }
    >
      {unusable ? (
        <Alert variant="destructive">
          <AlertDescription>
            {inv.expired && inv.status === 'PENDING' ? 'This invitation has expired. Ask an admin to resend it.' : `This invitation was already ${inv.status.toLowerCase()}.`}
          </AlertDescription>
        </Alert>
      ) : (
        <form className="space-y-4" onSubmit={submit} noValidate>
          {error ? (
            <Alert variant="destructive" role="alert">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          ) : null}
          {inv.accountExists ? (
            <p className="text-sm text-muted-foreground">You already have a Nimbus account. Enter its password to join.</p>
          ) : (
            <FormField label="Your name" autoComplete="name" value={fullName} onChange={(e) => setFullName(e.target.value)} />
          )}
          <FormField
            label={inv.accountExists ? 'Password' : 'Choose a password'}
            type="password"
            autoComplete={inv.accountExists ? 'current-password' : 'new-password'}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            error={fieldError ?? undefined}
            hint={inv.accountExists ? undefined : '12+ characters, mixing letters with numbers or symbols.'}
          />
          <Button type="submit" className="w-full" disabled={busy || !password}>
            {busy ? 'Joining…' : 'Accept invitation'}
          </Button>
        </form>
      )}
    </AuthLayout>
  )
}
