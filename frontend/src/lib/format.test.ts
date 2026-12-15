import { countryName, humanize, initials, money, moneyCompact, monthLabel, pct, relative } from './format'

describe('format', () => {
  it('formats cents as US dollars', () => {
    expect(money(123456)).toBe('$1,234.56')
    expect(money(0)).toBe('$0.00')
    expect(moneyCompact(6_775_900)).toBe('$67.8K')
  })

  it('formats months and percentages', () => {
    expect(monthLabel('2026-03')).toMatch(/^Mar .?26$/) // ICU versions differ: "Mar 26" or "Mar ’26"
    expect(monthLabel('2026-03', true)).toBe('March 2026')
    expect(pct(4.123)).toBe('4.1%')
  })

  it('describes relative times', () => {
    const now = Date.parse('2026-12-14T12:00:00Z')
    expect(relative('2026-12-14T11:00:00Z', now)).toBe('1 hour ago')
    expect(relative('2026-12-21T12:00:00Z', now)).toBe('in 7 days')
    expect(relative(null, now)).toBe('never')
  })

  it('humanizes enum values and builds initials', () => {
    expect(humanize('PAST_DUE')).toBe('Past due')
    expect(initials('Maya  Chen')).toBe('MC')
    expect(countryName('DE')).toBe('Germany')
    expect(countryName(null)).toBe('Unknown')
  })
})
