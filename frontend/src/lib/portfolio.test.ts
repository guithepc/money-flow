import { describe, expect, it } from 'vitest'
import { describePricedAt, formatPercent, parseBtcQuantity } from './portfolio'

describe('parseBtcQuantity', () => {
  it('aceita vírgula ou ponto e até 8 casas', () => {
    expect(parseBtcQuantity('0,0025')).toBe(0.0025)
    expect(parseBtcQuantity('0.00000001')).toBe(0.00000001)
    expect(parseBtcQuantity(' 1 ')).toBe(1)
  })

  it('recusa zero, negativo, mais de 8 casas e texto', () => {
    expect(parseBtcQuantity('0')).toBeNull()
    expect(parseBtcQuantity('-1')).toBeNull()
    expect(parseBtcQuantity('0.000000001')).toBeNull()
    expect(parseBtcQuantity('abc')).toBeNull()
  })
})

describe('formatPercent', () => {
  it('mostra sinal e vírgula', () => {
    expect(formatPercent(12.345)).toBe('+12,35%')
    expect(formatPercent(-3.1)).toBe('-3,10%')
    expect(formatPercent(0)).toBe('0,00%')
    expect(formatPercent(null)).toBe('—')
  })
})

describe('describePricedAt', () => {
  const now = new Date('2026-12-05T12:00:00Z')
  it('diz de quando é a cotação', () => {
    expect(describePricedAt(null, now)).toBe('sem cotação ainda')
    expect(describePricedAt('2026-12-05T11:55:00Z', now)).toBe('há 5 min')
    expect(describePricedAt('2026-12-05T09:00:00Z', now)).toBe('há 3 h')
    expect(describePricedAt('2026-12-02T12:00:00Z', now)).toMatch(/^em \d{2}\/12$/)
  })
})
