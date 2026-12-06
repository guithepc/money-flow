import { describe, expect, it } from 'vitest'
import { splitAtToday } from './balanceSeries'
import { localIsoDate } from '@/lib/utils'

const day = (date: string, net: number) => ({ date, income: 0, expense: 0, net })
const month = ['2026-12-05', '2026-12-06', '2026-12-07', '2026-12-08'].map((d, i) => day(d, 100 - i))

describe('splitAtToday', () => {
  it('sólido até hoje, tracejado depois, e hoje nos dois trechos', () => {
    const { points, todayIndex } = splitAtToday(month, '2026-12-06')
    expect(todayIndex).toBe(1)
    expect(points.map((p) => p.past)).toEqual([100, 99, null, null])
    expect(points.map((p) => p.future)).toEqual([null, 99, 98, 97])
  })

  it('período que já acabou fica todo sólido com o quadradinho no último dia', () => {
    const { points, todayIndex } = splitAtToday(month, '2027-01-10')
    expect(todayIndex).toBe(3)
    expect(points.every((p) => p.future === null)).toBe(true)
  })

  it('período que ainda não começou fica todo tracejado e sem quadradinho', () => {
    const { points, todayIndex } = splitAtToday(month, '2026-11-30')
    expect(todayIndex).toBe(-1)
    expect(points.every((p) => p.past === null)).toBe(true)
  })

  it('último dia do período = hoje: nada tracejado', () => {
    const { points, todayIndex } = splitAtToday(month, '2026-12-08')
    expect(todayIndex).toBe(3)
    expect(points.filter((p) => p.future !== null)).toHaveLength(1)
  })
})

describe('localIsoDate', () => {
  it('usa o dia local, não o de UTC', () => {
    expect(localIsoDate(new Date(2026, 11, 1, 0, 30))).toBe('2026-12-01')
  })
})
