import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { Page } from '@/lib/types'
import { DataTable, type Column } from './DataTable'
import { KpiCard } from './KpiCard'
import { StatusBadge } from './StatusBadge'

interface Row {
  id: string
  name: string
  amount: number
}
const columns: Column<Row>[] = [
  { key: 'name', header: 'Name', sort: 'name', cell: (r) => r.name },
  { key: 'amount', header: 'Amount', sort: 'amount', align: 'right', cell: (r) => r.amount },
]
const page = (items: Row[], p = 0, total = items.length): Page<Row> => ({ items, page: p, size: 2, totalElements: total, totalPages: Math.ceil(total / 2) })

describe('StatusBadge', () => {
  it('always pairs the status colour with a text label', () => {
    render(<StatusBadge status="PAST_DUE" />)
    expect(screen.getByText('Past due')).toBeInTheDocument()
  })
})

describe('KpiCard', () => {
  it('shows value and a signed delta', () => {
    render(<KpiCard label="MRR" value="$1,000" delta={{ value: '4.2%', positive: false }} hint="vs. last month" />)
    expect(screen.getByText('$1,000')).toBeInTheDocument()
    expect(screen.getByText('4.2%')).toBeInTheDocument()
    expect(screen.getByText('vs. last month')).toBeInTheDocument()
  })
})

describe('DataTable', () => {
  it('renders rows with an accessible caption and sort state', () => {
    render(<DataTable caption="People" columns={columns} data={page([{ id: '1', name: 'Ada', amount: 5 }])} isLoading={false} rowKey={(r) => r.id} sort="name,asc" onSortChange={() => {}} />)
    const table = screen.getByRole('table', { name: 'People' })
    expect(within(table).getByText('Ada')).toBeInTheDocument()
    expect(within(table).getByRole('columnheader', { name: /name/i })).toHaveAttribute('aria-sort', 'ascending')
  })

  it('toggles sort direction and starts new columns descending', async () => {
    const onSortChange = vi.fn()
    render(<DataTable caption="People" columns={columns} data={page([{ id: '1', name: 'Ada', amount: 5 }])} isLoading={false} rowKey={(r) => r.id} sort="name,asc" onSortChange={onSortChange} />)
    await userEvent.click(screen.getByRole('button', { name: /name/i }))
    expect(onSortChange).toHaveBeenLastCalledWith('name,desc')
    await userEvent.click(screen.getByRole('button', { name: /amount/i }))
    expect(onSortChange).toHaveBeenLastCalledWith('amount,desc')
  })

  it('pages through results', async () => {
    const onPageChange = vi.fn()
    const rows = [
      { id: '1', name: 'Ada', amount: 5 },
      { id: '2', name: 'Grace', amount: 7 },
    ]
    render(<DataTable caption="People" columns={columns} data={page(rows, 0, 5)} isLoading={false} rowKey={(r) => r.id} onPageChange={onPageChange} />)
    expect(screen.getByText('1–2 of 5')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(onPageChange).toHaveBeenCalledWith(1)
  })

  it('shows the empty state and the error state', async () => {
    const { rerender } = render(<DataTable caption="People" columns={columns} data={page([])} isLoading={false} rowKey={(r) => r.id} />)
    expect(screen.getByText('Nothing here yet')).toBeInTheDocument()
    const onRetry = vi.fn()
    rerender(<DataTable caption="People" columns={columns} data={undefined} isLoading={false} error={new Error('Boom')} onRetry={onRetry} rowKey={(r) => r.id} />)
    expect(screen.getByRole('alert')).toHaveTextContent('Boom')
    await userEvent.click(screen.getByRole('button', { name: /try again/i }))
    expect(onRetry).toHaveBeenCalled()
  })
})
