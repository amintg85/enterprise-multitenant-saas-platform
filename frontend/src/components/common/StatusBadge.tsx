import { AlertTriangle, CheckCircle2, CircleDashed, Clock, MinusCircle, PauseCircle, XCircle } from 'lucide-react'
import { cn } from '@/lib/utils'
import { humanize } from '@/lib/format'

type Tone = 'good' | 'warning' | 'serious' | 'critical' | 'neutral' | 'info'

const TONES: Record<string, Tone> = {
  ACTIVE: 'good',
  PAID: 'good',
  ACCEPTED: 'good',
  TRIAL: 'info',
  TRIALING: 'info',
  PENDING: 'info',
  OPEN: 'neutral',
  PAST_DUE: 'serious',
  OVERDUE: 'critical',
  CHURNED: 'neutral',
  CANCELED: 'neutral',
  VOID: 'neutral',
  REVOKED: 'neutral',
  UNCOLLECTIBLE: 'critical',
  SUSPENDED: 'critical',
}

const ICONS = { good: CheckCircle2, warning: AlertTriangle, serious: Clock, critical: XCircle, neutral: MinusCircle, info: CircleDashed }

const STYLES: Record<Tone, string> = {
  good: 'border-[color-mix(in_oklab,var(--status-good)_35%,transparent)] text-[var(--success-text)] bg-[color-mix(in_oklab,var(--status-good)_10%,transparent)]',
  warning: 'border-[color-mix(in_oklab,var(--status-warning)_45%,transparent)] text-foreground bg-[color-mix(in_oklab,var(--status-warning)_14%,transparent)]',
  serious: 'border-[color-mix(in_oklab,var(--status-serious)_45%,transparent)] text-foreground bg-[color-mix(in_oklab,var(--status-serious)_14%,transparent)]',
  critical: 'border-[color-mix(in_oklab,var(--status-critical)_40%,transparent)] text-[var(--status-critical)] bg-[color-mix(in_oklab,var(--status-critical)_10%,transparent)]',
  neutral: 'border-border text-muted-foreground bg-muted/60',
  info: 'border-[color-mix(in_oklab,var(--primary)_35%,transparent)] text-primary bg-[color-mix(in_oklab,var(--primary)_8%,transparent)]',
}

/** Status is always icon + label, never colour alone. */
export function StatusBadge({ status, label, className }: { status: string; label?: string; className?: string }) {
  const tone = TONES[status] ?? 'neutral'
  const Icon = status === 'SUSPENDED' ? PauseCircle : ICONS[tone]
  return (
    <span
      className={cn('inline-flex h-6 items-center gap-1 rounded-full border px-2 text-xs font-medium whitespace-nowrap', STYLES[tone], className)}
    >
      <Icon className="size-3.5" aria-hidden />
      {label ?? humanize(status)}
    </span>
  )
}
