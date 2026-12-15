import { ArrowDownRight, ArrowUpRight } from 'lucide-react'
import type { ReactNode } from 'react'
import { Card, CardContent } from '@/components/ui/card'
import { cn } from '@/lib/utils'

interface Props {
  label: string
  value: string
  hint?: ReactNode
  /** Signed change; positive is shown as good unless {@code invert}. */
  delta?: { value: string; positive: boolean; invert?: boolean }
  icon?: ReactNode
}

export function KpiCard({ label, value, hint, delta, icon }: Props) {
  const good = delta ? (delta.invert ? !delta.positive : delta.positive) : false
  return (
    <Card className="gap-2 py-4">
      <CardContent className="space-y-1.5 px-4">
        <div className="flex items-center justify-between gap-2 text-sm text-muted-foreground">
          <span>{label}</span>
          {icon ? <span aria-hidden className="text-muted-foreground/80 [&_svg]:size-4">{icon}</span> : null}
        </div>
        <div className="text-2xl font-semibold tracking-tight">{value}</div>
        <div className="flex min-h-5 items-center gap-2 text-xs text-muted-foreground">
          {delta ? (
            <span className={cn('inline-flex items-center gap-0.5 font-medium', good ? 'text-[var(--success-text)]' : 'text-[var(--status-critical)]')}>
              {delta.positive ? <ArrowUpRight className="size-3.5" aria-hidden /> : <ArrowDownRight className="size-3.5" aria-hidden />}
              {delta.value}
            </span>
          ) : null}
          {hint ? <span>{hint}</span> : null}
        </div>
      </CardContent>
    </Card>
  )
}
