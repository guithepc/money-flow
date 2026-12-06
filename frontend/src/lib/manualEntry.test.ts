import { describe, expect, it } from 'vitest'
import { accountCurrencies, buildManualEntry, todayIso, type ManualEntryForm } from './manualEntry'
import type { Account } from './types'

const base: ManualEntryForm = {
  type: 'EXPENSE',
  accountId: 1,
  categoryId: 2,
  amount: '1.250,90',
  date: '2026-12-01',
  description: '  mercado  ',
}

describe('buildManualEntry', () => {
  it('builds the request body', () => {
    expect(buildManualEntry(base, '2026-12-06')).toEqual({
      ok: true,
      body: { operationType: 'EXPENSE', accountId: 1, categoryId: 2, amount: 1250.9, date: '2026-12-01', description: 'mercado' },
    })
  })

  it('accepts the dot decimal and an empty description', () => {
    const r = buildManualEntry({ ...base, type: 'INCOME', amount: '1250.90', description: ' ' }, '2026-12-06')
    expect(r).toMatchObject({ ok: true, body: { operationType: 'INCOME', amount: 1250.9, description: '' } })
  })

  it('accepts today', () => {
    expect(buildManualEntry({ ...base, date: '2026-12-06' }, '2026-12-06').ok).toBe(true)
  })

  it('names the first invalid field', () => {
    const today = '2026-12-06'
    expect(buildManualEntry({ ...base, accountId: null }, today)).toEqual({ ok: false, error: 'account' })
    expect(buildManualEntry({ ...base, categoryId: null }, today)).toEqual({ ok: false, error: 'category' })
    for (const amount of ['', '0', '-5', 'abc', '1,2345', '1.2.3,4'])
      expect(buildManualEntry({ ...base, amount }, today), amount).toEqual({ ok: false, error: 'amount' })
    for (const date of ['', '2026-12-07', '1999-12-31', '06/12/2026'])
      expect(buildManualEntry({ ...base, date }, today), date).toEqual({ ok: false, error: 'date' })
    expect(buildManualEntry({ ...base, description: 'x'.repeat(256) }, today)).toEqual({ ok: false, error: 'description' })
  })
})

describe('todayIso', () => {
  it('uses the local day, not UTC', () => {
    expect(todayIso(new Date(2026, 11, 6, 23, 30))).toBe('2026-12-06')
    expect(todayIso(new Date(2026, 0, 2, 0, 5))).toBe('2026-01-02')
  })
})

describe('accountCurrencies', () => {
  it('lists each currency once, in account order', () => {
    const acc = (accountId: number, currency: Account['currency']): Account => ({
      accountId,
      description: `a${accountId}`,
      amount: 0,
      currency,
      transactionCount: 0,
    })
    expect(accountCurrencies([acc(1, 'EUR'), acc(2, 'BRL'), acc(3, 'EUR')])).toEqual(['EUR', 'BRL'])
  })
})
