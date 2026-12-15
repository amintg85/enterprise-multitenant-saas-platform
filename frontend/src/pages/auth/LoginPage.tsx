import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useLocation, useNavigate } from 'react-router'
import { z } from 'zod'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { AuthLayout } from './AuthLayout'
import { FormField } from './FormField'

const schema = z.object({
  email: z.email('Enter a valid email address'),
  password: z.string().min(1, 'Enter your password'),
})
type Values = z.infer<typeof schema>

const DEMO_ACCOUNTS = [
  { email: 'owner@lumen.example', label: 'Owner · Lumen Health' },
  { email: 'admin@lumen.example', label: 'Admin · Lumen Health' },
  { email: 'member@lumen.example', label: 'Member · Lumen Health' },
  { email: 'viewer@lumen.example', label: 'Viewer · Lumen Health' },
  { email: 'superadmin@nimbus.dev', label: 'Platform super admin' },
]
const DEMO_PASSWORD = 'Nimbus-demo-2026!'

export function LoginPage() {
  const { login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [error, setError] = useState<string | null>(null)
  const form = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { email: '', password: '' } })
  const from = (location.state as { from?: string } | null)?.from

  const onSubmit = form.handleSubmit(async (values) => {
    setError(null)
    try {
      const session = await login(values.email, values.password)
      navigate(from ?? (session.organization ? '/' : '/admin'), { replace: true })
    } catch (e) {
      setError(errorMessage(e))
    }
  })

  return (
    <AuthLayout
      title="Sign in"
      subtitle="Welcome back. Sign in to your workspace."
      footer={
        <>
          New to Nimbus?{' '}
          <Link to="/register" className="font-medium text-primary underline-offset-4 hover:underline">
            Create an organization
          </Link>
        </>
      }
    >
      <form onSubmit={onSubmit} className="space-y-4" noValidate>
        {error ? (
          <Alert variant="destructive" role="alert">
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        ) : null}
        <FormField label="Email" type="email" autoComplete="email" error={form.formState.errors.email?.message} {...form.register('email')} />
        <FormField
          label="Password"
          type="password"
          autoComplete="current-password"
          error={form.formState.errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" className="w-full" disabled={form.formState.isSubmitting}>
          {form.formState.isSubmitting ? 'Signing in…' : 'Sign in'}
        </Button>
      </form>
      {import.meta.env.VITE_DEMO_SEED !== 'false' && (
        <div className="rounded-lg border bg-muted/40 p-3 text-xs">
          <p className="mb-2 font-medium">Demo accounts (password {DEMO_PASSWORD})</p>
          <div className="flex flex-wrap gap-1.5">
            {DEMO_ACCOUNTS.map((a) => (
              <button
                key={a.email}
                type="button"
                className="rounded-md border bg-background px-2 py-1 hover:bg-accent"
                onClick={() => {
                  form.setValue('email', a.email)
                  form.setValue('password', DEMO_PASSWORD)
                }}
              >
                {a.label}
              </button>
            ))}
          </div>
        </div>
      )}
    </AuthLayout>
  )
}
