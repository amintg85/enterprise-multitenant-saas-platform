import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useNavigate } from 'react-router'
import { z } from 'zod'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { ApiError, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { AuthLayout } from './AuthLayout'
import { FormField } from './FormField'
import { passwordSchema } from '@/lib/validation'


const schema = z.object({
  fullName: z.string().trim().min(2, 'Enter your name').max(120),
  email: z.email('Enter a valid email address'),
  organizationName: z.string().trim().min(2, 'Enter your company name').max(120),
  password: passwordSchema,
})
type Values = z.infer<typeof schema>

export function RegisterPage() {
  const { register: signUp } = useAuth()
  const navigate = useNavigate()
  const [error, setError] = useState<string | null>(null)
  const form = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { fullName: '', email: '', organizationName: '', password: '' } })
  const { errors, isSubmitting } = form.formState

  const onSubmit = form.handleSubmit(async (values) => {
    setError(null)
    try {
      await signUp(values)
      navigate('/', { replace: true })
    } catch (e) {
      if (e instanceof ApiError) {
        for (const [field, message] of Object.entries(e.fieldErrors)) {
          form.setError(field as keyof Values, { message })
        }
      }
      setError(errorMessage(e))
    }
  })

  return (
    <AuthLayout
      title="Create your organization"
      subtitle="Start a 14-day Starter trial. No card required."
      footer={
        <>
          Already have an account?{' '}
          <Link to="/login" className="font-medium text-primary underline-offset-4 hover:underline">
            Sign in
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
        <FormField label="Your name" autoComplete="name" error={errors.fullName?.message} {...form.register('fullName')} />
        <FormField label="Work email" type="email" autoComplete="email" error={errors.email?.message} {...form.register('email')} />
        <FormField label="Organization name" autoComplete="organization" error={errors.organizationName?.message} {...form.register('organizationName')} />
        <FormField
          label="Password"
          type="password"
          autoComplete="new-password"
          hint="12+ characters, mixing letters with numbers or symbols."
          error={errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" className="w-full" disabled={isSubmitting}>
          {isSubmitting ? 'Creating…' : 'Create organization'}
        </Button>
      </form>
    </AuthLayout>
  )
}
