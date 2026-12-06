import { describe, expect, it } from 'vitest'
import { canConfirm, categoriesFor, cleanCategoryName, importErrorMessage, readByAi, suggestionButtons, IMPORT_TEXTS } from './statementImport'
import type { Category, StatementImport } from './types'

const categories: Category[] = [
  { categoryId: 1, categoryDescription: 'Mercado', type: 'EXPENSE' },
  { categoryId: 2, categoryDescription: 'Transporte', type: 'EXPENSE' },
  { categoryId: 9, categoryDescription: 'Salário', type: 'INCOME' },
]

function review(partial: Partial<StatementImport> = {}, summary: Partial<StatementImport['summary']> = {}): StatementImport {
  return {
    importId: 1, accountId: 1, accountName: 'Revolut', currency: 'EUR', format: 'REVOLUT_CSV', status: 'PENDING', reconciliation: 'OK',
    openingBalance: null, closingBalance: null, canAlignBalance: false, periodStart: null, periodEnd: null, questions: [], rows: [],
    summary: { total: 3, toImport: 3, categorized: 3, needsAnswer: 0, duplicates: 0, transfers: 0, ignored: 0, skippedOtherCurrency: 0, ...summary },
    ...partial,
  }
}

describe('canConfirm', () => {
  it('needs every question answered', () => {
    expect(canConfirm(review({}, { needsAnswer: 2, categorized: 1 }), false)).toBe(false)
    expect(canConfirm(review(), false)).toBe(true)
  })

  it('needs consent when the balance does not add up', () => {
    expect(canConfirm(review({ reconciliation: 'MISMATCH' }), false)).toBe(false)
    expect(canConfirm(review({ reconciliation: 'MISMATCH' }), true)).toBe(true)
  })

  it('has nothing to import when everything was skipped', () => {
    expect(canConfirm(review({}, { toImport: 0, categorized: 0, duplicates: 3 }), false)).toBe(false)
  })
})

describe('suggestionButtons', () => {
  it('keeps the backend order and drops categories of the other type or unknown ids', () => {
    expect(suggestionButtons([2, 9, 42, 1], categories, 'EXPENSE').map((c) => c.categoryId)).toEqual([2, 1])
    expect(categoriesFor({ operationType: 'INCOME' }, categories).map((c) => c.categoryId)).toEqual([9])
  })
})

describe('import texts', () => {
  it('translates backend error codes and falls back to a generic message', () => {
    expect(importErrorMessage('CURRENCY_MISMATCH', 'pt')).toContain('outra moeda')
    expect(importErrorMessage('LIMIT_REACHED', 'en')).toContain('limit')
    expect(importErrorMessage(undefined, 'pt')).toBe(IMPORT_TEXTS.pt.errors.generic)
    expect(importErrorMessage('SOMETHING_NEW', 'en')).toBe(IMPORT_TEXTS.en.errors.generic)
  })

  it('summarises like the issue asks', () => {
    expect(IMPORT_TEXTS.pt.summary(review({}, { total: 84, categorized: 71, needsAnswer: 13 }).summary)).toBe('84 linhas: 71 categorizadas, 13 precisam de você.')
    expect(IMPORT_TEXTS.pt.skipped(review({}, { duplicates: 2, transfers: 1 }).summary)).toBe('2 já registradas · 1 transferência entre contas suas')
  })

  it('knows which files go through the AI', () => {
    expect(readByAi({ name: 'extrato.pdf', type: 'application/pdf' })).toBe(true)
    expect(readByAi({ name: 'IMG_0001.HEIC.jpg', type: '' })).toBe(true)
    expect(readByAi({ name: 'revolut.csv', type: 'text/csv' })).toBe(false)
  })
})

describe('cleanCategoryName', () => {
  it('trims and collapses spaces, refuses empty or too long names', () => {
    expect(cleanCategoryName('  Farmácia   e  saúde ')).toBe('Farmácia e saúde')
    expect(cleanCategoryName('   ')).toBeNull()
    expect(cleanCategoryName('x'.repeat(51))).toBeNull()
  })
})
