import { describe, expect, it } from 'vitest'
import { appliedValue, describePricedAt, formatBtc, formatPercent, parseBtcQuantity, toLocalInput } from './portfolio'

describe('parseBtcQuantity', () => {
  it('aceita vírgula ou ponto e até 8 casas', () => {
    expect(parseBtcQuantity('0,05397513')).toBe(0.05397513)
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

describe('appliedValue', () => {
  it('é o valor aplicado do comprovante', () => {
    expect(appliedValue('CONTRIBUTION', 20000, 120)).toBe(19880)
    expect(appliedValue('WITHDRAWAL', 9900, 100)).toBe(10000)
  })
})

describe('formatação', () => {
  it('BTC e percentuais em pt-BR', () => {
    expect(formatBtc(0.05397513)).toBe('0,05397513')
    expect(formatPercent(12.345)).toBe('+12,35%')
    expect(formatPercent(-3.1)).toBe('-3,10%')
    expect(formatPercent(null)).toBe('—')
  })

  it('diz de quando é a cotação', () => {
    const now = new Date('2026-12-05T12:00:00Z')
    expect(describePricedAt(null, now)).toBe('sem cotação ainda')
    expect(describePricedAt('2026-12-05T11:55:00Z', now)).toBe('há 5 min')
    expect(describePricedAt('2026-12-05T09:00:00Z', now)).toBe('há 3 h')
  })

  it('monta o valor do campo de data e hora', () => {
    expect(toLocalInput(new Date(2026, 10, 23, 15, 48))).toBe('2026-11-23T15:48')
  })
})
