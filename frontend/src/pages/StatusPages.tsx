import { Compass, Lock } from 'lucide-react'
import { Link } from 'react-router'
import { Button } from '@/components/ui/button'
import { useDocumentTitle } from '@/lib/hooks'

function StatusPage({ icon, title, body }: { icon: React.ReactNode; title: string; body: string }) {
  useDocumentTitle(title)
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-24 text-center">
      <div className="rounded-full bg-muted p-4 text-muted-foreground [&_svg]:size-8" aria-hidden>
        {icon}
      </div>
      <h1 className="text-xl font-semibold">{title}</h1>
      <p className="max-w-md text-sm text-muted-foreground">{body}</p>
      <Button asChild variant="outline" className="mt-2">
        <Link to="/">Back to dashboard</Link>
      </Button>
    </div>
  )
}

export function NotFoundPage() {
  return <StatusPage icon={<Compass />} title="Page not found" body="The page you were looking for doesn't exist or has moved." />
}

export function ForbiddenPage() {
  return (
    <StatusPage
      icon={<Lock />}
      title="You don't have access to this page"
      body="Your role in this organization doesn't include this area. Ask an owner or admin if you need access."
    />
  )
}
