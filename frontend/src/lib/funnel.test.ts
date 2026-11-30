import { describe, expect, it } from 'vitest'
import { biggestDrop, formatHours, funnelStages } from './funnel'
import type { FunnelCohort } from './types'

const cohort: FunnelCohort = {
  week: '2026-11-23',
  signedUp: 10,
  linkedTelegram: 8,
  finishedOnboarding: 4,
  firstTransaction: 3,
  returnedNextWeek: 1,
  returnEligible: 4,
  medianHoursToFirstTransaction: 2.5,
}

describe('funnelStages', () => {
  it('uses signups as base, and eligible signups for the return stage', () => {
    const stages = funnelStages(cohort)
    expect(stages.map((s) => s.count)).toEqual([10, 8, 4, 3, 1])
    expect(stages[2].rate).toBeCloseTo(0.4)
    expect(stages[4].base).toBe(4)
    expect(stages[4].rate).toBeCloseTo(0.25)
  })

  it('has no rate when the base is empty', () => {
    const stages = funnelStages({ ...cohort, signedUp: 0, returnEligible: 0 })
    expect(stages.every((s) => s.rate === null)).toBe(true)
    expect(biggestDrop(stages)).toBeNull()
  })
})

describe('biggestDrop', () => {
  it('finds the stage that loses the most percentage points', () => {
    const drop = biggestDrop(funnelStages(cohort))
    expect(drop?.stage.key).toBe('finishedOnboarding')
    expect(drop?.drop).toBeCloseTo(0.4)
  })
})

describe('formatHours', () => {
  it('picks a readable unit', () => {
    expect(formatHours(null)).toBe('—')
    expect(formatHours(0.5)).toBe('30 min')
    expect(formatHours(5.25)).toBe('5,3 h')
    expect(formatHours(72)).toBe('3 dias')
  })
})
