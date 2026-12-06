import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { X } from 'lucide-react'
import { ApiError, categoriesApi, transactionsApi } from '@/lib/api'
import { useLanguage } from '@/lib/i18n'
import { accountCurrencies, buildManualEntry, todayIso, type ManualEntryError } from '@/lib/manualEntry'
import type { Account, Category, CategoryType, Currency } from '@/lib/types'
import { CURRENCIES, cn } from '@/lib/utils'

interface NewTransactionDialogProps {
  accounts: Account[]
  /** Moeda e conta que o dashboard está mostrando: viram o ponto de partida do formulário. */
  initialCurrency: Currency
  initialAccountId: number | null
  onClose: () => void
  /** Chamado depois que o backend gravou o lançamento (saldo já ajustado). */
  onSaved: () => void
}

const UI = {
  pt: {
    eyebrow: 'Lançamento manual',
    title: 'Nova operação',
    close: 'Fechar',
    expense: 'Gasto',
    income: 'Entrada',
    currency: 'Moeda',
    account: 'Conta',
    category: 'Categoria',
    amount: 'Valor',
    date: 'Data',
    description: 'Descrição',
    optional: 'opcional',
    descriptionPlaceholder: 'Ex.: almoço com o time',
    descriptionHint: 'Em branco, usamos o nome da categoria.',
    loadingCategories: 'Carregando…',
    newCategory: '+ Nova categoria',
    newCategoryPlaceholder: 'Nome da nova categoria',
    pickExisting: 'Escolher existente',
    categoryConflict: 'Já existe uma categoria com esse nome do outro tipo.',
    noAccounts: 'Você ainda não tem contas. Crie uma em Contas para lançar operações.',
    cancel: 'Cancelar',
    save: 'Adicionar',
    saving: 'Salvando…',
    categoriesError: 'Não foi possível carregar as categorias.',
    saveError: 'Não foi possível salvar. Tente novamente.',
    errors: {
      account: 'Escolha uma conta.',
      category: 'Escolha uma categoria.',
      amount: 'Valor inválido. Use o formato 1.250,90.',
      date: 'A data não pode ser no futuro.',
      description: 'A descrição pode ter no máximo 255 caracteres.',
    } satisfies Record<ManualEntryError, string>,
  },
  en: {
    eyebrow: 'Manual entry',
    title: 'New transaction',
    close: 'Close',
    expense: 'Expense',
    income: 'Income',
    currency: 'Currency',
    account: 'Account',
    category: 'Category',
    amount: 'Amount',
    date: 'Date',
    description: 'Description',
    optional: 'optional',
    descriptionPlaceholder: 'E.g. lunch with the team',
    descriptionHint: 'Left blank, we use the category name.',
    loadingCategories: 'Loading…',
    newCategory: '+ New category',
    newCategoryPlaceholder: 'New category name',
    pickExisting: 'Pick an existing one',
    categoryConflict: 'A category with that name already exists for the other type.',
    noAccounts: "You don't have any accounts yet. Create one in Accounts first.",
    cancel: 'Cancel',
    save: 'Add',
    saving: 'Saving…',
    categoriesError: "Couldn't load your categories.",
    saveError: "Couldn't save. Please try again.",
    errors: {
      account: 'Pick an account.',
      category: 'Pick a category.',
      amount: 'Invalid amount. Use 1250.90 or 1.250,90.',
      date: "The date can't be in the future.",
      description: 'The description can have at most 255 characters.',
    } satisfies Record<ManualEntryError, string>,
  },
}

const fieldClass =
  'w-full border border-edge bg-surface-raised px-3.5 py-3 text-sm text-fg outline-none transition-colors duration-150 placeholder:text-fg-subtle focus:border-brand/60 disabled:opacity-50'

/** Botão "+" do dashboard: registra gasto ou entrada à mão, sem passar pela IA. */
export function NewTransactionDialog({
  accounts,
  initialCurrency,
  initialAccountId,
  onClose,
  onSaved,
}: NewTransactionDialogProps) {
  const { lang } = useLanguage()
  const ui = UI[lang]
  const today = useMemo(() => todayIso(), [])
  const currencies = useMemo(() => accountCurrencies(accounts), [accounts])

  const [type, setType] = useState<CategoryType>('EXPENSE')
  const [currency, setCurrency] = useState<Currency>(
    currencies.includes(initialCurrency) ? initialCurrency : (currencies[0] ?? initialCurrency),
  )
  const currencyAccounts = useMemo(() => accounts.filter((a) => a.currency === currency), [accounts, currency])
  const [accountId, setAccountId] = useState<number | null>(
    currencyAccounts.some((a) => a.accountId === initialAccountId)
      ? initialAccountId
      : (currencyAccounts[0]?.accountId ?? null),
  )
  const [categories, setCategories] = useState<Category[] | null>(null)
  const [categoryId, setCategoryId] = useState<number | null>(null)
  // Texto = criando categoria nova ali mesmo; null = escolhendo uma existente.
  const [newCategory, setNewCategory] = useState<string | null>(null)
  const [amount, setAmount] = useState('')
  const [date, setDate] = useState(today)
  const [description, setDescription] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const amountRef = useRef<HTMLInputElement>(null)

  // Enquanto salva, o diálogo não fecha: o POST já foi e o resultado precisa chegar.
  const savingRef = useRef(false)
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })
  const requestClose = () => {
    if (!savingRef.current) onCloseRef.current()
  }

  const options = useMemo(() => (categories ?? []).filter((c) => c.type === type), [categories, type])
  // Categoria escolhida que não é do tipo atual (trocou gasto ↔ entrada) cai para a primeira do tipo.
  const activeCategoryId = options.some((c) => c.categoryId === categoryId)
    ? categoryId
    : (options[0]?.categoryId ?? null)
  // Sem nenhuma categoria do tipo, o campo já abre no modo "nova".
  const creatingCategory = newCategory != null || (categories != null && options.length === 0)

  useEffect(() => {
    let active = true
    categoriesApi
      .list()
      .then((list) => {
        if (active) setCategories(list)
      })
      .catch(() => {
        if (active) setError(UI[lang].categoriesError)
      })
    return () => {
      active = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    amountRef.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !savingRef.current) onCloseRef.current()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  function changeCurrency(next: Currency) {
    setCurrency(next)
    setAccountId(accounts.find((a) => a.currency === next)?.accountId ?? null)
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    const categoryName = (newCategory ?? '').trim()
    // Valida tudo antes de criar a categoria nova: id provisório só para a checagem.
    const built = buildManualEntry(
      { type, accountId, categoryId: creatingCategory ? (categoryName ? -1 : null) : activeCategoryId, amount, date, description },
      todayIso(),
    )
    if (!built.ok) return setError(ui.errors[built.error])

    savingRef.current = true
    setSaving(true)
    setError(null)
    try {
      let body = built.body
      if (creatingCategory) {
        // 201 criada ou 200 já existia com o mesmo tipo: em ambos os casos serve.
        const created = await categoriesApi.create(categoryName, type)
        setCategories((list) =>
          list && !list.some((c) => c.categoryId === created.categoryId) ? [...list, created] : list,
        )
        setCategoryId(created.categoryId)
        setNewCategory(null)
        body = { ...body, categoryId: created.categoryId }
      }
      await transactionsApi.create(body)
      onSaved()
    } catch (err) {
      setError(err instanceof ApiError && err.status === 409 ? ui.categoryConflict : ui.saveError)
    } finally {
      savingRef.current = false
      setSaving(false)
    }
  }

  const symbol = CURRENCIES.find((c) => c.code === currency)?.symbol ?? currency
  const noAccounts = accounts.length === 0
  const canSubmit = !saving && !noAccounts && categories != null

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/70" onClick={requestClose} aria-hidden />
      <form
        role="dialog"
        aria-modal="true"
        aria-labelledby="new-transaction-title"
        onSubmit={handleSubmit}
        noValidate
        className="relative flex max-h-full w-full max-w-md flex-col gap-5 overflow-y-auto border border-edge bg-surface p-6"
      >
        <div className="flex items-start justify-between gap-4">
          <div className="flex flex-col gap-1.5">
            <span className="eyebrow">{ui.eyebrow}</span>
            <h2 id="new-transaction-title" className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">
              {ui.title}
            </h2>
          </div>
          <button
            type="button"
            onClick={requestClose}
            disabled={saving}
            className="flex size-8 shrink-0 items-center justify-center border border-edge text-fg-muted transition-colors duration-150 hover:border-white/30 hover:text-fg disabled:opacity-50"
            aria-label={ui.close}
          >
            <X className="size-4" strokeWidth={1.8} />
          </button>
        </div>

        {/* Gasto | Entrada */}
        <div role="radiogroup" className="grid grid-cols-2 border border-edge">
          {(['EXPENSE', 'INCOME'] as const).map((t) => (
            <button
              key={t}
              type="button"
              role="radio"
              aria-checked={type === t}
              onClick={() => setType(t)}
              className={cn(
                'py-2.5 text-sm font-semibold uppercase tracking-[0.04em] transition-colors duration-150',
                type === t
                  ? t === 'EXPENSE'
                    ? 'bg-negative/15 text-negative'
                    : 'bg-data/15 text-data'
                  : 'text-fg-muted hover:text-fg',
              )}
            >
              {t === 'EXPENSE' ? ui.expense : ui.income}
            </button>
          ))}
        </div>

        {noAccounts ? (
          <div className="border border-edge bg-surface-raised px-4 py-3 text-sm text-fg-muted">{ui.noAccounts}</div>
        ) : (
          <div className="grid grid-cols-[110px_1fr] gap-3">
            <label className="flex flex-col gap-2">
              <span className="label-mono text-[11px] text-fg-muted">{ui.currency}</span>
              <select
                value={currency}
                onChange={(e) => changeCurrency(e.target.value as Currency)}
                disabled={currencies.length < 2}
                className={cn(fieldClass, 'appearance-none')}
              >
                {currencies.map((c) => (
                  <option key={c} value={c}>
                    {c}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-2">
              <span className="label-mono text-[11px] text-fg-muted">{ui.account}</span>
              <select
                value={accountId ?? ''}
                onChange={(e) => setAccountId(Number(e.target.value))}
                className={cn(fieldClass, 'appearance-none')}
              >
                {currencyAccounts.map((a) => (
                  <option key={a.accountId} value={a.accountId}>
                    {a.description}
                  </option>
                ))}
              </select>
            </label>
          </div>
        )}

        <label className="flex flex-col gap-2">
          <span className="flex items-center justify-between label-mono text-[11px] text-fg-muted">
            {ui.category}
            {newCategory != null && options.length > 0 && (
              <button
                type="button"
                onClick={() => setNewCategory(null)}
                className="normal-case text-fg-subtle underline-offset-2 hover:text-fg hover:underline"
              >
                {ui.pickExisting}
              </button>
            )}
          </span>
          {creatingCategory ? (
            <input
              value={newCategory ?? ''}
              onChange={(e) => setNewCategory(e.target.value)}
              maxLength={50}
              placeholder={ui.newCategoryPlaceholder}
              className={fieldClass}
            />
          ) : (
            <select
              value={activeCategoryId ?? ''}
              onChange={(e) => {
                if (e.target.value === 'new') setNewCategory('')
                else setCategoryId(Number(e.target.value))
              }}
              disabled={categories == null}
              className={cn(fieldClass, 'appearance-none')}
            >
              {categories == null && <option value="">{ui.loadingCategories}</option>}
              {options.map((c) => (
                <option key={c.categoryId} value={c.categoryId}>
                  {c.categoryDescription}
                </option>
              ))}
              {categories != null && <option value="new">{ui.newCategory}</option>}
            </select>
          )}
        </label>

        <div className="grid grid-cols-[1fr_150px] gap-3">
          <label className="flex flex-col gap-2">
            <span className="label-mono text-[11px] text-fg-muted">{ui.amount}</span>
            <div className="flex items-stretch border border-edge bg-surface-raised focus-within:border-brand/60">
              <span className="flex items-center border-r border-edge px-3.5 font-mono text-sm text-fg-muted">
                {symbol}
              </span>
              <input
                ref={amountRef}
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                inputMode="decimal"
                autoComplete="off"
                placeholder="0,00"
                className="w-full min-w-0 bg-transparent px-3.5 py-3 font-display text-sm tabular-nums text-fg outline-none placeholder:text-fg-subtle"
              />
            </div>
          </label>
          <label className="flex flex-col gap-2">
            <span className="label-mono text-[11px] text-fg-muted">{ui.date}</span>
            <input
              type="date"
              value={date}
              max={today}
              min="2000-01-01"
              onChange={(e) => setDate(e.target.value)}
              className={cn(fieldClass, '[color-scheme:dark]')}
            />
          </label>
        </div>

        <label className="flex flex-col gap-2">
          <span className="label-mono text-[11px] text-fg-muted">
            {ui.description} <span className="text-fg-subtle">({ui.optional})</span>
          </span>
          <input
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            maxLength={255}
            placeholder={ui.descriptionPlaceholder}
            className={fieldClass}
          />
          <span className="font-mono text-[11px] text-fg-subtle">{ui.descriptionHint}</span>
        </label>

        {error && (
          <div className="border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">{error}</div>
        )}

        <div className="flex justify-end gap-3">
          <button
            type="button"
            onClick={requestClose}
            disabled={saving}
            className="border border-edge px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-fg-muted transition-colors duration-150 hover:border-fg-subtle hover:text-fg disabled:opacity-50"
          >
            {ui.cancel}
          </button>
          <button
            type="submit"
            disabled={!canSubmit}
            className="bg-brand px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-black transition-opacity duration-150 hover:opacity-90 disabled:opacity-50"
          >
            {saving ? ui.saving : ui.save}
          </button>
        </div>
      </form>
    </div>
  )
}
