import { parseBalanceInput } from './onboarding'
import type { Account, CategoryType, Currency, TransactionCreate } from './types'

/** Dia de hoje no fuso de quem usa (yyyy-mm-dd); `toISOString` cairia no dia seguinte à noite no Brasil. */
export function todayIso(now: Date = new Date()): string {
  const m = String(now.getMonth() + 1).padStart(2, '0')
  const d = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${m}-${d}`
}

/** Moedas em que a pessoa tem conta, na ordem em que as contas aparecem. */
export function accountCurrencies(accounts: Account[]): Currency[] {
  const seen: Currency[] = []
  for (const a of accounts) if (!seen.includes(a.currency)) seen.push(a.currency)
  return seen
}

export interface ManualEntryForm {
  type: CategoryType
  accountId: number | null
  categoryId: number | null
  amount: string
  date: string
  description: string
}

export type ManualEntryError = 'account' | 'category' | 'amount' | 'date' | 'description'

/**
 * Valida o formulário do lançamento manual e monta o corpo do `POST /api/transactions`.
 * Valor aceita `1.250,90` e `1250.90`; data não pode passar de hoje.
 */
export function buildManualEntry(
  form: ManualEntryForm,
  today: string = todayIso(),
): { ok: true; body: TransactionCreate } | { ok: false; error: ManualEntryError } {
  if (form.accountId == null) return { ok: false, error: 'account' }
  if (form.categoryId == null) return { ok: false, error: 'category' }
  const amount = parseBalanceInput(form.amount)
  if (amount == null || amount <= 0) return { ok: false, error: 'amount' }
  if (!/^\d{4}-\d{2}-\d{2}$/.test(form.date) || form.date > today || form.date < '2000-01-01')
    return { ok: false, error: 'date' }
  const description = form.description.trim()
  if (description.length > 255) return { ok: false, error: 'description' }
  return {
    ok: true,
    body: {
      operationType: form.type,
      accountId: form.accountId,
      categoryId: form.categoryId,
      amount,
      date: form.date,
      description,
    },
  }
}
