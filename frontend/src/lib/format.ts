/** Formatting helpers. Money is integer minor units (paise); dates render in the user's timezone, en-IN. */

const inrFormatter = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2, minimumFractionDigits: 0 })
const inrWhole = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })

export function formatINR(minor: number, opts: { whole?: boolean } = {}): string {
  const rupees = minor / 100
  return (opts.whole || Number.isInteger(rupees) ? inrWhole : inrFormatter).format(rupees)
}

/** "1,23,456.50" / "₹499" / "1200" → paise; null when unreadable. */
export function parseRupeesToMinor(input: string): number | null {
  const cleaned = input.replace(/[₹,\s]/g, '').replace(/^rs\.?/i, '')
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return null
  const [whole, frac = ''] = cleaned.split('.')
  return Number(whole) * 100 + Number(frac.padEnd(2, '0'))
}

export function formatDate(iso: string | Date, timeZone?: string, opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' }) {
  return new Date(iso).toLocaleDateString('en-IN', { timeZone, ...opts })
}

export function formatTime(iso: string | Date, timeZone?: string) {
  return new Date(iso).toLocaleTimeString('en-IN', { timeZone, hour: 'numeric', minute: '2-digit' })
}

/** LocalDate strings ("2026-12-05") are calendar dates: never shift them through a timezone. */
export function formatLocalDate(date: string, opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short', year: 'numeric' }) {
  const [y, m, d] = date.split('-').map(Number)
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString('en-IN', { timeZone: 'UTC', ...opts })
}

/** Today's calendar date (YYYY-MM-DD) in a timezone. */
export function todayIn(timeZone: string, now = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now)
}

/** Offset (minutes) of `timeZone` from UTC at instant `at`. */
function offsetMinutes(timeZone: string, at: Date): number {
  const parts = new Intl.DateTimeFormat('en-US', { timeZone, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' })
    .formatToParts(at)
    .reduce<Record<string, number>>((acc, p) => (p.type !== 'literal' ? { ...acc, [p.type]: Number(p.value) } : acc), {})
  const asUtc = Date.UTC(parts.year, parts.month - 1, parts.day, parts.hour, parts.minute, parts.second)
  return Math.round((asUtc - at.getTime()) / 60000)
}

/** Converts a wall-clock date+time in `timeZone` to a UTC ISO instant. */
export function zonedToIso(date: string, time: string, timeZone: string): string {
  const [y, m, d] = date.split('-').map(Number)
  const [hh, mm] = time.split(':').map(Number)
  const guess = Date.UTC(y, m - 1, d, hh, mm)
  const off = offsetMinutes(timeZone, new Date(guess))
  const corrected = guess - off * 60000
  // Re-check once around DST transitions.
  const off2 = offsetMinutes(timeZone, new Date(corrected))
  return new Date(guess - off2 * 60000).toISOString()
}

/** Wall-clock parts of an instant in `timeZone`: { date: 'YYYY-MM-DD', time: 'HH:mm' }. */
export function isoToZoned(iso: string, timeZone: string): { date: string; time: string } {
  const at = new Date(iso)
  const date = todayIn(timeZone, at)
  const time = new Intl.DateTimeFormat('en-GB', { timeZone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(at)
  return { date, time }
}

export function addDays(date: string, days: number): string {
  const [y, m, d] = date.split('-').map(Number)
  const t = new Date(Date.UTC(y, m - 1, d + days))
  return t.toISOString().slice(0, 10)
}

export function relativeDue(iso: string, now = new Date()): { label: string; overdue: boolean } {
  const diff = new Date(iso).getTime() - now.getTime()
  const overdue = diff < 0
  const mins = Math.abs(diff) / 60000
  const label =
    mins < 60 ? `${Math.round(mins)}m` : mins < 60 * 24 ? `${Math.round(mins / 60)}h` : `${Math.round(mins / (60 * 24))}d`
  return { label: overdue ? `${label} overdue` : `in ${label}`, overdue }
}

export function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(0)} KB`
  return `${(n / (1024 * 1024)).toFixed(1)} MB`
}

/** Up to two initials for an avatar ("Aarav Mehta" → "AM"). */
export function initialsOf(name: string) {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .map((p) => p[0])
    .slice(0, 2)
    .join('')
    .toUpperCase()
}
