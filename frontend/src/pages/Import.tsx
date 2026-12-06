import { useEffect, useMemo, useRef, useState } from 'react'
import { AlertTriangle, Check, FileUp, Loader2, X } from 'lucide-react'
import { useCurrency } from '@/contexts/CurrencyContext'
import { ApiError, categoriesApi, importsApi } from '@/lib/api'
import { useLanguage } from '@/lib/i18n'
import {
  ACCEPTED_FILES,
  IMPORT_TEXTS,
  MAX_CATEGORY_NAME,
  NEW_CATEGORY,
  canConfirm,
  categoriesFor,
  cleanCategoryName,
  importErrorMessage,
  readByAi,
  suggestionButtons,
} from '@/lib/statementImport'
import type { Category, StatementImport, StatementImportQuestion, StatementImportResult, StatementImportRow } from '@/lib/types'
import { cn, formatCurrency } from '@/lib/utils'

const primary =
  'bg-brand px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-black transition-opacity duration-150 hover:opacity-90 disabled:opacity-50'
const ghost = 'border border-edge px-3 py-2 text-xs text-fg-muted transition-colors hover:text-fg disabled:opacity-50'
const chip = 'border border-edge px-3 py-1.5 text-xs text-fg transition-colors hover:border-brand hover:text-brand disabled:opacity-50'

/**
 * Importar extrato (PCT-118): escolhe a conta, sobe o arquivo, responde só o que a IA não soube
 * (agrupado por comerciante) e confirma. Cada resposta vira regra para os próximos extratos.
 */
export function Import() {
  const { lang } = useLanguage()
  const t = IMPORT_TEXTS[lang]
  const { accounts, refreshAccounts } = useCurrency()
  useEffect(() => refreshAccounts(), [refreshAccounts])

  const [accountId, setAccountId] = useState<number | null>(null)
  const [categories, setCategories] = useState<Category[]>([])
  const [review, setReview] = useState<StatementImport | null>(null)
  const [result, setResult] = useState<StatementImportResult | null>(null)
  const [busy, setBusy] = useState<'reading' | 'readingAi' | 'saving' | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [remember, setRemember] = useState(true)
  const [acceptMismatch, setAcceptMismatch] = useState(false)
  const [alignBalance, setAlignBalance] = useState(false)
  const fileInput = useRef<HTMLInputElement>(null)
  // Nova categoria pedida de uma pergunta ou de uma linha: ao criar, já aplica nela.
  const [creating, setCreating] = useState<{ operation: 'EXPENSE' | 'INCOME'; use: (categoryId: number) => void } | null>(null)

  useEffect(() => {
    categoriesApi.list().then(setCategories).catch(() => setCategories([]))
  }, [])
  useEffect(() => {
    if (accountId === null && accounts.length > 0) setAccountId(accounts[0].accountId)
  }, [accounts, accountId])

  const categoryName = useMemo(() => new Map(categories.map((c) => [c.categoryId, c.categoryDescription])), [categories])

  function fail(e: unknown) {
    setError(importErrorMessage(e instanceof ApiError ? e.code : undefined, lang))
  }

  async function upload(file: File) {
    if (accountId === null) return
    setError(null)
    setResult(null)
    setBusy(readByAi(file) ? 'readingAi' : 'reading')
    try {
      const next = await importsApi.upload(file, accountId)
      setReview(next)
      setAcceptMismatch(false)
      setAlignBalance(false)
    } catch (e) {
      fail(e)
    } finally {
      setBusy(null)
      if (fileInput.current) fileInput.current.value = ''
    }
  }

  async function run(action: () => Promise<StatementImport>) {
    setBusy('saving')
    setError(null)
    try {
      setReview(await action())
    } catch (e) {
      fail(e)
    } finally {
      setBusy(null)
    }
  }

  const answer = (q: StatementImportQuestion, categoryId?: number) =>
    review && run(() => importsApi.answer(review.importId, { merchantKey: q.merchantKey, operationType: q.operationType, categoryId, skip: categoryId === undefined, remember }))

  const editRow = (row: StatementImportRow, edit: { categoryId?: number; skip?: boolean; include?: boolean }) =>
    review && run(() => importsApi.editRow(review.importId, row.rowId, { ...edit, remember }))

  async function createCategory(name: string) {
    if (!creating) return
    const target = creating
    const created = await categoriesApi.create(name, target.operation)
    setCategories((current) => (current.some((c) => c.categoryId === created.categoryId) ? current : [...current, created]))
    setCreating(null)
    target.use(created.categoryId)
  }

  async function confirm() {
    if (!review) return
    setBusy('saving')
    setError(null)
    try {
      setResult(await importsApi.confirm(review.importId, { acceptMismatch, alignBalance }))
      setReview(null)
      refreshAccounts()
    } catch (e) {
      fail(e)
    } finally {
      setBusy(null)
    }
  }

  async function discard() {
    if (!review) return
    setBusy('saving')
    try {
      await importsApi.discard(review.importId)
      setReview(null)
    } catch (e) {
      fail(e)
    } finally {
      setBusy(null)
    }
  }

  return (
    <main className="bg-page-grid flex-1 overflow-y-auto px-5 pt-9 pb-10 md:px-10">
      <header className="mb-7 flex flex-col gap-2.5">
        <span className="eyebrow">{t.eyebrow}</span>
        <h1 className="font-display text-4xl leading-[44px] font-normal tracking-[-0.02em] text-fg md:text-5xl md:leading-[52px]">{t.title}</h1>
        <p className="max-w-2xl text-[15px] text-fg-muted">{t.intro}</p>
      </header>

      {error && (
        <div role="alert" className="mb-6 border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">
          {error}
        </div>
      )}

      {result && (
        <section className="mb-8 flex flex-col gap-3 border border-edge bg-surface p-6">
          <p className="flex items-center gap-2 text-lg text-fg">
            <Check className="size-5 text-brand" /> {t.done(result.imported)}
          </p>
          <p className="text-sm text-fg-muted">{t.learned(result.autoCategorized, result.userCategorized)}</p>
          <p className="font-mono text-xs text-fg-subtle">{formatCurrency(result.newBalance, result.currency)}</p>
        </section>
      )}

      {!review && (
        <section className="flex max-w-xl flex-col gap-4 border border-edge bg-surface p-6">
          <label className="flex flex-col gap-2 text-sm text-fg-muted">
            {t.account}
            <select
              value={accountId ?? ''}
              onChange={(e) => setAccountId(Number(e.target.value))}
              className="border border-edge bg-background px-3 py-2.5 text-fg"
            >
              {accounts.map((a) => (
                <option key={a.accountId} value={a.accountId}>
                  {a.description} · {a.currency}
                </option>
              ))}
            </select>
          </label>
          <input
            ref={fileInput}
            type="file"
            accept={ACCEPTED_FILES}
            className="hidden"
            onChange={(e) => {
              const file = e.target.files?.[0]
              if (file) void upload(file)
            }}
          />
          <button type="button" className={cn(primary, 'flex items-center justify-center gap-2')} disabled={busy !== null || accountId === null} onClick={() => fileInput.current?.click()}>
            {busy ? <Loader2 className="size-4 animate-spin" /> : <FileUp className="size-4" />}
            {result ? t.another : t.choose}
          </button>
          {(busy === 'reading' || busy === 'readingAi') && (
            <p className="font-mono text-xs text-fg-subtle" aria-live="polite">
              {busy === 'readingAi' ? t.readingAi : t.reading}
            </p>
          )}
        </section>
      )}

      {review && (
        <div className="flex flex-col gap-8">
          <section className="flex flex-col gap-2 border border-edge bg-surface p-6">
            <p className="text-lg text-fg">{t.summary(review.summary)}</p>
            {t.skipped(review.summary) && <p className="text-sm text-fg-muted">{t.skipped(review.summary)}</p>}
            {review.reconciliation === 'MISMATCH' && (
              <p className="mt-2 flex items-start gap-2 text-sm text-negative">
                <AlertTriangle className="mt-0.5 size-4 shrink-0" /> {t.mismatch}
              </p>
            )}
            {review.reconciliation === 'OK' && <p className="mt-1 font-mono text-xs text-fg-subtle">{t.reconciled}</p>}
          </section>

          {review.questions.length > 0 && (
            <section className="flex flex-col gap-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h2 className="font-display text-2xl font-normal text-fg">{t.questions}</h2>
                <label className="flex items-center gap-2 text-xs text-fg-muted">
                  <input type="checkbox" checked={remember} onChange={(e) => setRemember(e.target.checked)} />
                  {t.remember}
                </label>
              </div>
              {review.questions.map((q) => (
                <QuestionCard
                  key={`${q.operationType}|${q.merchantKey}`}
                  question={q}
                  categories={categories}
                  currency={review.currency}
                  disabled={busy !== null}
                  texts={t}
                  onAnswer={(categoryId) => void answer(q, categoryId)}
                  onNewCategory={() => setCreating({ operation: q.operationType, use: (categoryId) => void answer(q, categoryId) })}
                />
              ))}
            </section>
          )}

          <section className="flex flex-col gap-3">
            <h2 className="font-display text-2xl font-normal text-fg">{t.allRows}</h2>
            <ul className="flex flex-col divide-y divide-edge border border-edge bg-surface">
              {review.rows.map((row) => (
                <li key={row.rowId} className={cn('flex flex-wrap items-center gap-3 px-4 py-3 text-sm', row.action === 'SKIP' && 'opacity-60')}>
                  <span className="w-20 shrink-0 font-mono text-xs text-fg-subtle">{row.date}</span>
                  <span className="min-w-0 flex-1 truncate text-fg" title={row.description}>
                    {row.description}
                  </span>
                  <span className={cn('font-mono text-xs', row.operationType === 'INCOME' ? 'text-brand' : 'text-fg')}>
                    {row.operationType === 'EXPENSE' ? '-' : '+'}
                    {formatCurrency(row.amount, review.currency)}
                  </span>
                  {row.action === 'SKIP' ? (
                    <span className="flex items-center gap-2">
                      <span className="font-mono text-[11px] text-fg-subtle">
                        {row.skipReason === 'DUPLICATE' ? t.duplicate : row.skipReason === 'TRANSFER' ? t.transfer : t.ignored}
                      </span>
                      <button type="button" className={ghost} disabled={busy !== null} onClick={() => void editRow(row, { include: true })}>
                        {t.include}
                      </button>
                    </span>
                  ) : (
                    <span className="flex items-center gap-2">
                      <select
                        aria-label={row.description}
                        value={row.categoryId ?? ''}
                        disabled={busy !== null}
                        onChange={(e) =>
                          e.target.value === NEW_CATEGORY
                            ? setCreating({ operation: row.operationType, use: (categoryId) => void editRow(row, { categoryId }) })
                            : void editRow(row, { categoryId: Number(e.target.value) })
                        }
                        className={cn('border bg-background px-2 py-1.5 text-xs', row.categoryId ? 'border-edge text-fg' : 'border-brand text-brand')}
                      >
                        <option value="" disabled>
                          ?
                        </option>
                        {categoriesFor(row, categories).map((c) => (
                          <option key={c.categoryId} value={c.categoryId}>
                            {c.categoryDescription}
                          </option>
                        ))}
                        <option value={NEW_CATEGORY}>{t.newCategory}</option>
                      </select>
                      {row.categorySource && row.categorySource !== 'USER' && (
                        <span className="font-mono text-[10px] uppercase text-fg-subtle">{t.auto[row.categorySource]}</span>
                      )}
                      <button type="button" aria-label={t.skip} title={t.skip} className="text-fg-subtle hover:text-negative" disabled={busy !== null} onClick={() => void editRow(row, { skip: true })}>
                        <X className="size-4" />
                      </button>
                    </span>
                  )}
                  {row.action === 'SKIP' && row.categoryId && categoryName.get(row.categoryId) && (
                    <span className="hidden font-mono text-[10px] text-fg-subtle md:inline">{categoryName.get(row.categoryId)}</span>
                  )}
                </li>
              ))}
            </ul>
          </section>

          <section className="flex flex-col gap-3 border border-edge bg-surface p-6">
            {review.canAlignBalance && review.closingBalance !== null && (
              <label className="flex items-center gap-2 text-sm text-fg-muted">
                <input type="checkbox" checked={alignBalance} onChange={(e) => setAlignBalance(e.target.checked)} />
                {t.align(formatCurrency(review.closingBalance, review.currency))}
              </label>
            )}
            {review.reconciliation === 'MISMATCH' && (
              <label className="flex items-center gap-2 text-sm text-negative">
                <input type="checkbox" checked={acceptMismatch} onChange={(e) => setAcceptMismatch(e.target.checked)} />
                {t.acceptMismatch}
              </label>
            )}
            {review.summary.needsAnswer > 0 && <p className="text-sm text-fg-muted">{t.pending(review.questions.length)}</p>}
            <div className="flex flex-wrap gap-3">
              <button type="button" className={primary} disabled={busy !== null || !canConfirm(review, acceptMismatch)} onClick={() => void confirm()}>
                {t.confirm(review.summary.toImport)}
              </button>
              <button type="button" className={ghost} disabled={busy !== null} onClick={() => void discard()}>
                {t.discard}
              </button>
            </div>
          </section>
        </div>
      )}

      {creating && (
        <NewCategoryDialog
          title={t.newCategoryTitle(creating.operation)}
          texts={t}
          onCancel={() => setCreating(null)}
          onCreate={createCategory}
        />
      )}
    </main>
  )
}

function NewCategoryDialog({
  title,
  texts,
  onCancel,
  onCreate,
}: {
  title: string
  texts: (typeof IMPORT_TEXTS)['pt'] | (typeof IMPORT_TEXTS)['en']
  onCancel: () => void
  onCreate: (name: string) => Promise<void>
}) {
  const [name, setName] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const clean = cleanCategoryName(name)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    if (!clean) return
    setSaving(true)
    setError(null)
    try {
      await onCreate(clean)
    } catch (err) {
      setError(err instanceof ApiError && err.status === 409 ? texts.categoryOtherType : texts.errors.generic)
      setSaving(false)
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/70" onClick={onCancel} aria-hidden />
      <form role="dialog" aria-modal="true" aria-label={title} onSubmit={submit} className="relative flex w-full max-w-sm flex-col gap-4 border border-edge bg-surface p-6">
        <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">{title}</h2>
        <label className="flex flex-col gap-2 text-sm text-fg-muted">
          {texts.newCategoryName}
          <input
            autoFocus
            value={name}
            maxLength={MAX_CATEGORY_NAME}
            onChange={(e) => setName(e.target.value)}
            className="border border-edge bg-background px-3 py-2.5 text-fg"
          />
        </label>
        {error && <p className="text-sm text-negative">{error}</p>}
        <div className="flex gap-3">
          <button type="submit" className={primary} disabled={!clean || saving}>
            {texts.create}
          </button>
          <button type="button" className={ghost} onClick={onCancel}>
            {texts.cancel}
          </button>
        </div>
      </form>
    </div>
  )
}

function QuestionCard({
  question,
  categories,
  currency,
  disabled,
  texts,
  onAnswer,
  onNewCategory,
}: {
  question: StatementImportQuestion
  categories: Category[]
  currency: StatementImport['currency']
  disabled: boolean
  texts: (typeof IMPORT_TEXTS)['pt'] | (typeof IMPORT_TEXTS)['en']
  onAnswer: (categoryId?: number) => void
  onNewCategory: () => void
}) {
  const buttons = suggestionButtons(question.suggestions, categories, question.operationType)
  const others = categoriesFor(question, categories).filter((c) => !buttons.some((b) => b.categoryId === c.categoryId))
  return (
    <article className="flex flex-col gap-3 border border-edge bg-surface p-5">
      <p className="text-sm text-fg">
        <span className="font-semibold">{question.description}</span>
        <span className="text-fg-muted">
          {' — '}
          {texts.times(question.count)}, {formatCurrency(question.total, currency)}
        </span>
      </p>
      <div className="flex flex-wrap items-center gap-2">
        {buttons.map((c) => (
          <button key={c.categoryId} type="button" className={chip} disabled={disabled} onClick={() => onAnswer(c.categoryId)}>
            {c.categoryDescription}
          </button>
        ))}
        {others.length > 0 && (
          <select
            aria-label={texts.other}
            value=""
            disabled={disabled}
            onChange={(e) => onAnswer(Number(e.target.value))}
            className="border border-edge bg-background px-2 py-1.5 text-xs text-fg-muted"
          >
            <option value="" disabled>
              {texts.other}
            </option>
            {others.map((c) => (
              <option key={c.categoryId} value={c.categoryId}>
                {c.categoryDescription}
              </option>
            ))}
          </select>
        )}
        <button type="button" className={chip} disabled={disabled} onClick={onNewCategory}>
          {texts.newCategory}
        </button>
        <button type="button" className={cn(chip, 'text-fg-muted')} title={texts.skipHint} disabled={disabled} onClick={() => onAnswer(undefined)}>
          {texts.skip}
        </button>
      </div>
    </article>
  )
}
