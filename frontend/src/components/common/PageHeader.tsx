import type { ReactNode } from 'react'
import { useDocumentTitle } from '@/lib/hooks'

export function PageHeader({ title, documentTitle = title, description, actions }: { title: string; documentTitle?: string; description?: ReactNode; actions?: ReactNode }) {
  useDocumentTitle(documentTitle)
  return (
    <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="min-w-0">
        <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
        {description ? <p className="mt-1 text-sm text-muted-foreground">{description}</p> : null}
      </div>
      {actions ? <div className="flex flex-wrap items-center gap-2">{actions}</div> : null}
    </div>
  )
}
