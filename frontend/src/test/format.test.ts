import { describe, expect, it } from 'vitest'
import { addDays, formatINR, formatLocalDate, isoToZoned, parseRupeesToMinor, todayIn, zonedToIso } from '../lib/format'

describe('money', () => {
  it('formats paise as Indian rupees with lakh grouping', () => {
    expect(formatINR(12345650)).toBe('₹1,23,456.50')
    expect(formatINR(49900)).toBe('₹499')
    expect(formatINR(12345650, { whole: true })).toBe('₹1,23,457')
  })

  it('parses rupee input exactly, without floating point', () => {
    expect(parseRupeesToMinor('1,23,456.50')).toBe(12345650)
    expect(parseRupeesToMinor('₹499')).toBe(49900)
    expect(parseRupeesToMinor('0.1')).toBe(10)
    expect(parseRupeesToMinor('Rs. 1200')).toBe(120000)
    expect(parseRupeesToMinor('12.345')).toBeNull()
    expect(parseRupeesToMinor('abc')).toBeNull()
    expect(parseRupeesToMinor('-5')).toBeNull()
  })
})

describe('dates and timezones', () => {
  it('converts wall-clock time in a zone to UTC and back', () => {
    expect(zonedToIso('2027-01-12', '09:00', 'Asia/Kolkata')).toBe('2027-01-12T03:30:00.000Z')
    expect(isoToZoned('2027-01-12T03:30:00Z', 'Asia/Kolkata')).toEqual({ date: '2027-01-12', time: '09:00' })
    // DST zone: 09:00 New York is 14:00Z in winter and 13:00Z in summer.
    expect(zonedToIso('2027-01-12', '09:00', 'America/New_York')).toBe('2027-01-12T14:00:00.000Z')
    expect(zonedToIso('2027-07-12', '09:00', 'America/New_York')).toBe('2027-07-12T13:00:00.000Z')
  })

  it('computes calendar dates without timezone drift', () => {
    expect(todayIn('Asia/Kolkata', new Date('2026-12-20T20:00:00Z'))).toBe('2026-12-21')
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01')
    expect(formatLocalDate('2026-12-05')).toBe('5 Dec 2026')
  })
})
