import { Table as TableIcon, BarChart3 } from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { Area, AreaChart, Bar, BarChart, CartesianGrid, XAxis, YAxis } from 'recharts'
import { Button } from '@/components/ui/button'
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import {
  ChartContainer,
  ChartLegend,
  ChartLegendContent,
  ChartTooltip,
  ChartTooltipContent,
  type ChartConfig,
} from '@/components/ui/chart'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { money, moneyCompact, monthLabel, num, numCompact } from '@/lib/format'

/** Axis and grid stay recessive; series colours come from the validated categorical slots (--chart-1..5). */
const axisProps = {
  tickLine: false,
  axisLine: false,
  tickMargin: 8,
  tick: { fill: 'var(--chart-axis)', fontSize: 12 },
} as const

export interface TableColumn<T> {
  header: string
  value: (row: T) => ReactNode
  align?: 'right'
}

/** Card with a chart and an accessible table view of the same data. */
export function ChartCard<T>({
  title,
  description,
  children,
  rows,
  columns,
  className,
}: {
  title: string
  description?: string
  children: ReactNode
  rows: T[]
  columns: TableColumn<T>[]
  className?: string
}) {
  const [asTable, setAsTable] = useState(false)
  return (
    <Card className={className}>
      <CardHeader>
        <CardTitle>{title}</CardTitle>
        {description ? <CardDescription>{description}</CardDescription> : null}
        <CardAction>
          <Button
            variant="ghost"
            size="icon"
            className="size-8"
            onClick={() => setAsTable((t) => !t)}
            aria-label={asTable ? `Show ${title} as chart` : `Show ${title} as table`}
            aria-pressed={asTable}
          >
            {asTable ? <BarChart3 aria-hidden /> : <TableIcon aria-hidden />}
          </Button>
        </CardAction>
      </CardHeader>
      <CardContent>
        {asTable ? (
          <div className="max-h-72 overflow-auto rounded-md border">
            <Table>
              <TableHeader>
                <TableRow>
                  {columns.map((c) => (
                    <TableHead key={c.header} className={c.align === 'right' ? 'text-right' : undefined}>
                      {c.header}
                    </TableHead>
                  ))}
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((r, i) => (
                  <TableRow key={i}>
                    {columns.map((c) => (
                      <TableCell key={c.header} className={c.align === 'right' ? 'text-right tabular' : undefined}>
                        {c.value(r)}
                      </TableCell>
                    ))}
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        ) : (
          children
        )}
      </CardContent>
    </Card>
  )
}

// ------------------------------------------------------------------ MRR trend (single series: no legend)

export function MrrAreaChart({ data, height = 260 }: { data: { month: string; mrrCents: number }[]; height?: number }) {
  const config = { mrrCents: { label: 'MRR', color: 'var(--chart-1)' } } satisfies ChartConfig
  return (
    <ChartContainer config={config} className="w-full" style={{ height }}>
      <AreaChart data={data} margin={{ left: 4, right: 28, top: 8 }}>
        <defs>
          <linearGradient id="mrrFill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="var(--color-mrrCents)" stopOpacity={0.28} />
            <stop offset="100%" stopColor="var(--color-mrrCents)" stopOpacity={0.02} />
          </linearGradient>
        </defs>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="month" {...axisProps} tickFormatter={(m: string) => monthLabel(m)} minTickGap={16} />
        <YAxis {...axisProps} width={56} tickFormatter={(v: number) => moneyCompact(v)} />
        <ChartTooltip
          cursor={{ stroke: 'var(--chart-axis)', strokeDasharray: '3 3' }}
          content={<ChartTooltipContent labelFormatter={(m) => monthLabel(String(m), true)} formatter={(v) => <TooltipValue label="MRR" value={money(Number(v))} />} />}
        />
        <Area dataKey="mrrCents" type="monotone" stroke="var(--color-mrrCents)" strokeWidth={2} fill="url(#mrrFill)" activeDot={{ r: 4 }} />
      </AreaChart>
    </ChartContainer>
  )
}

// ------------------------------------------------------------------ customer movement (two series: legend)

export function CustomerMovementChart({ data, height = 240 }: { data: { month: string; newCustomers: number; churnedCustomers: number }[]; height?: number }) {
  const config = {
    newCustomers: { label: 'New customers', color: 'var(--chart-1)' },
    churnedCustomers: { label: 'Churned customers', color: 'var(--chart-2)' },
  } satisfies ChartConfig
  return (
    <ChartContainer config={config} className="w-full" style={{ height }}>
      <BarChart data={data} margin={{ left: -8, right: 8, top: 8 }} barGap={2}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="month" {...axisProps} tickFormatter={(m: string) => monthLabel(m)} minTickGap={16} />
        <YAxis {...axisProps} width={40} allowDecimals={false} />
        <ChartTooltip cursor={{ fill: 'var(--muted)', opacity: 0.5 }} content={<ChartTooltipContent labelFormatter={(m) => monthLabel(String(m), true)} />} />
        <ChartLegend content={<ChartLegendContent />} itemSorter={(item) => (item.dataKey === 'newCustomers' ? 0 : 1)} />
        <Bar dataKey="newCustomers" fill="var(--color-newCustomers)" radius={[4, 4, 0, 0]} maxBarSize={18} />
        <Bar dataKey="churnedCustomers" fill="var(--color-churnedCustomers)" radius={[4, 4, 0, 0]} maxBarSize={18} />
      </BarChart>
    </ChartContainer>
  )
}

// ------------------------------------------------------------------ money per month (single series)

export function MonthlyMoneyBarChart({
  data,
  dataKey,
  label,
  height = 240,
  color = 'var(--chart-3)',
}: {
  data: Record<string, string | number>[]
  dataKey: string
  label: string
  height?: number
  color?: string
}) {
  const config = { [dataKey]: { label, color } } satisfies ChartConfig
  return (
    <ChartContainer config={config} className="w-full" style={{ height }}>
      <BarChart data={data} margin={{ left: 4, right: 8, top: 8 }}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="month" {...axisProps} tickFormatter={(m: string) => monthLabel(m)} minTickGap={16} />
        <YAxis {...axisProps} width={56} tickFormatter={(v: number) => moneyCompact(v)} />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)', opacity: 0.5 }}
          content={<ChartTooltipContent labelFormatter={(m) => monthLabel(String(m), true)} formatter={(v) => <TooltipValue label={label} value={money(Number(v))} />} />}
        />
        <Bar dataKey={dataKey} fill={`var(--color-${dataKey})`} radius={[4, 4, 0, 0]} maxBarSize={28} />
      </BarChart>
    </ChartContainer>
  )
}

// ------------------------------------------------------------------ horizontal ranking (magnitude; one hue)

export function HorizontalBarChart({
  data,
  labelKey,
  valueKey,
  label,
  money: isMoney = true,
  height,
}: {
  data: Record<string, string | number>[]
  labelKey: string
  valueKey: string
  label: string
  money?: boolean
  height?: number
}) {
  const config = { [valueKey]: { label, color: 'var(--chart-1)' } } satisfies ChartConfig
  const format = (v: number) => (isMoney ? money(v) : num(v))
  return (
    <ChartContainer config={config} className="w-full" style={{ height: height ?? Math.max(160, data.length * 36 + 24) }}>
      <BarChart data={data} layout="vertical" margin={{ left: 0, right: 56, top: 4, bottom: 4 }}>
        <XAxis type="number" hide />
        <YAxis type="category" dataKey={labelKey} {...axisProps} width={110} tickFormatter={(v: string) => (v.length > 16 ? `${v.slice(0, 15)}…` : v)} />
        <ChartTooltip cursor={{ fill: 'var(--muted)', opacity: 0.5 }} content={<ChartTooltipContent formatter={(v) => <TooltipValue label={label} value={format(Number(v))} />} />} />
        <Bar
          dataKey={valueKey}
          fill={`var(--color-${valueKey})`}
          radius={[0, 4, 4, 0]}
          maxBarSize={20}
          label={{ position: 'right', fill: 'var(--foreground)', fontSize: 12, formatter: (v: unknown) => (isMoney ? moneyCompact(Number(v)) : numCompact(Number(v))) }}
        />
      </BarChart>
    </ChartContainer>
  )
}

function TooltipValue({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex w-full items-center justify-between gap-4">
      <span className="text-muted-foreground">{label}</span>
      <span className="font-medium tabular text-foreground">{value}</span>
    </div>
  )
}

// ------------------------------------------------------------------ daily counts (single series)

const dayLabel = (d: string) => new Date(`${d}T00:00:00Z`).toLocaleDateString('en-US', { month: 'short', day: 'numeric', timeZone: 'UTC' })

export function DailyCountChart({ data, label, height = 220 }: { data: { day: string; apiCalls: number }[]; label: string; height?: number }) {
  const config = { apiCalls: { label, color: 'var(--chart-1)' } } satisfies ChartConfig
  return (
    <ChartContainer config={config} className="w-full" style={{ height }}>
      <BarChart data={data} margin={{ left: -8, right: 8, top: 8 }}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="day" {...axisProps} tickFormatter={dayLabel} minTickGap={24} />
        <YAxis {...axisProps} width={48} allowDecimals={false} tickFormatter={(v: number) => numCompact(v)} />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)', opacity: 0.5 }}
          content={<ChartTooltipContent labelFormatter={(d) => dayLabel(String(d))} formatter={(v) => <TooltipValue label={label} value={num(Number(v))} />} />}
        />
        <Bar dataKey="apiCalls" fill="var(--color-apiCalls)" radius={[3, 3, 0, 0]} maxBarSize={16} />
      </BarChart>
    </ChartContainer>
  )
}
