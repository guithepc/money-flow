import { useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Bitcoin, ImageUp, Plus, Trash2, TrendingUp, Wallet, X } from 'lucide-react'
import { KpiStrip, type KpiItem } from '@/components/KpiStrip'
import { ApiError, portfolioApi } from '@/lib/api'
import {
  appliedValue,
  describePricedAt,
  formatBtc,
  formatPercent,
  parseBtcQuantity,
  toLocalInput,
  type BtcReceipt,
  type OperationKind,
  type PortfolioOperation,
  type PortfolioPosition,
  type PortfolioSummary,
} from '@/lib/portfolio'
import { cn, formatAmountInput, formatCurrency, parseAmountInput, type Currency } from '@/lib/utils'

function errorText(e: unknown): string {
  if (e instanceof ApiError && e.status === 422) return 'Essa imagem não parece um comprovante de compra ou venda de Bitcoin.'
  if (e instanceof ApiError && e.status === 429) return 'Limite diário de leituras atingido. Preencha à mão ou tente amanhã.'
  return e instanceof Error ? e.message : 'erro inesperado'
}

/** Investimentos (PCT-117): só Bitcoin. Cada compra ou venda entra pelo print do comprovante ou à mão. */
export function Investments() {
  const [summary, setSummary] = useState<PortfolioSummary | null>(null)
  const [operations, setOperations] = useState<PortfolioOperation[]>([])
  const [error, setError] = useState<string | null>(null)
  const [creating, setCreating] = useState(false)

  const load = useCallback(() => {
    Promise.all([portfolioApi.summary(), portfolioApi.operations()])
      .then(([s, ops]) => {
        setSummary(s)
        setOperations(ops)
        setError(null)
      })
      .catch((e) => setError(errorText(e)))
  }, [])
  useEffect(load, [load])

  const loading = summary === null && error === null
  const positions = summary?.positions ?? []
  const kpis: KpiItem[] = [
    { label: 'Valor hoje · BRL', value: summary?.totalBrl ?? 0, currency: 'BRL', icon: TrendingUp, tone: 'neutral' },
    { label: 'Valor hoje · EUR', value: summary?.totalEur ?? 0, currency: 'EUR', icon: Wallet, tone: 'neutral' },
  ]

  async function remove(op: PortfolioOperation) {
    const what = op.kind === 'CONTRIBUTION' ? 'a compra' : 'a venda'
    if (!window.confirm(`Excluir ${what} de ${formatBtc(op.btcQuantity)} BTC?`)) return
    try {
      await portfolioApi.removeOperation(op.operationId)
      load()
    } catch (e) {
      setError(errorText(e))
    }
  }

  return (
    <main className="bg-page-grid flex-1 overflow-y-auto px-10 pt-9 pb-10">
      <header className="mb-7 flex flex-col gap-2.5">
        <span className="eyebrow">Carteira</span>
        <h1 className="font-display text-5xl leading-[52px] font-normal tracking-[-0.02em] text-fg">Investimentos</h1>
        <p className="text-[15px] text-fg-muted">
          Seu Bitcoin pela cotação do momento. Lance cada compra ou venda pelo print do comprovante ou à mão.
        </p>
      </header>

      {error && (
        <div className="mb-6 border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">{error}</div>
      )}

      <div className="mb-7 max-w-5xl">
        <KpiStrip loading={loading} items={kpis} />
      </div>

      <section className="mb-7 flex flex-col border border-edge bg-surface">
        <div className="flex items-end justify-between gap-4 px-6 pt-6 pb-4">
          <div className="flex flex-col gap-1.5">
            <span className="eyebrow">Bitcoin</span>
            <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Quanto rendeu</h2>
          </div>
          <button
            type="button"
            onClick={() => setCreating(true)}
            className="flex items-center gap-2 border border-edge px-3 py-2 text-xs text-fg transition-colors duration-150 hover:border-brand/60"
          >
            <Plus className="size-4" strokeWidth={2} /> Nova operação
          </button>
        </div>
        {loading ? (
          <div className="px-6 pb-6">
            <div className="h-20 animate-pulse bg-surface-raised" />
          </div>
        ) : positions.length === 0 ? (
          <div className="flex flex-col items-center gap-2 px-6 py-10 text-center">
            <p className="text-sm text-fg-muted">Nenhuma operação de Bitcoin ainda.</p>
            <p className="font-mono text-xs text-fg-subtle">
              Use “Nova operação” e envie o print do comprovante da corretora, ou preencha os valores.
            </p>
          </div>
        ) : (
          <ul className="flex flex-col border-t border-white/8">
            {positions.map((p) => (
              <PositionRow key={p.positionId} position={p} />
            ))}
          </ul>
        )}
      </section>

      {operations.length > 0 && (
        <section className="flex flex-col border border-edge bg-surface">
          <div className="flex flex-col gap-1.5 px-6 pt-6 pb-4">
            <span className="eyebrow">Histórico</span>
            <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Compras e vendas</h2>
          </div>
          <ul className="flex flex-col border-t border-white/8">
            {operations.map((op) => (
              <OperationRow key={op.operationId} op={op} onRemove={() => remove(op)} />
            ))}
          </ul>
        </section>
      )}

      {creating && (
        <OperationDialog
          onClose={() => setCreating(false)}
          onSaved={() => {
            setCreating(false)
            load()
          }}
        />
      )}
    </main>
  )
}

function PositionRow({ position: p }: { position: PortfolioPosition }) {
  const profitTone = p.profit === null ? 'text-fg-subtle' : p.profit < 0 ? 'text-negative' : 'text-data'
  return (
    <li className="flex min-h-20 flex-wrap items-center gap-4 border-b border-white/8 px-6 py-3 last:border-b-0">
      <span className="flex size-8 shrink-0 items-center justify-center border border-edge">
        <Bitcoin className="size-4 text-fg-muted" strokeWidth={1.8} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="truncate text-sm font-semibold text-fg">{formatBtc(p.quantity)} BTC</span>
        <span className="font-mono text-[11px] text-fg-subtle">
          {p.label}
          {p.averagePrice !== null ? ` · preço médio ${formatCurrency(p.averagePrice, p.currency)}` : ''}
        </span>
        <span className={cn('font-mono text-[11px]', p.stale ? 'text-negative' : 'text-fg-subtle')}>
          {p.quote !== null ? `1 BTC = ${formatCurrency(p.quote, p.currency)} · ` : ''}cotação {describePricedAt(p.pricedAt)}
          {p.stale ? ' · desatualizada' : ''}
        </span>
      </div>
      <div className="flex w-40 shrink-0 flex-col items-end gap-0.5">
        <span className="font-display text-[15px] font-medium tabular-nums text-fg">
          {p.currentValue === null ? '—' : formatCurrency(p.currentValue, p.currency)}
        </span>
        <span className="font-mono text-[11px] text-fg-subtle">investido {formatCurrency(p.invested, p.currency)}</span>
      </div>
      <div className={cn('flex w-28 shrink-0 flex-col items-end gap-0.5 font-mono text-xs', profitTone)}>
        <span>{p.profit === null ? '—' : formatCurrency(p.profit, p.currency)}</span>
        <span>{formatPercent(p.profitPercent)}</span>
      </div>
    </li>
  )
}

function OperationRow({ op, onRemove }: { op: PortfolioOperation; onRemove: () => void }) {
  const buy = op.kind === 'CONTRIBUTION'
  const when = new Date(op.executedAt).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
  return (
    <li className="group flex min-h-16 flex-wrap items-center gap-4 border-b border-white/8 px-6 py-3 last:border-b-0 hover:bg-white/[0.03]">
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="text-sm font-semibold text-fg">
          {buy ? 'Compra' : 'Venda'} · {formatBtc(op.btcQuantity)} BTC
        </span>
        <span className="font-mono text-[11px] text-fg-subtle">
          {when}
          {op.price !== null ? ` · 1 BTC = ${formatCurrency(op.price, op.currency)}` : ''}
          {op.source === 'RECEIPT' ? ' · do comprovante' : ''}
        </span>
      </div>
      <div className="flex w-60 shrink-0 flex-col items-end gap-0.5">
        <span className={cn('font-display text-[15px] font-medium tabular-nums', buy ? 'text-fg' : 'text-data')}>
          {buy ? '-' : '+'}
          {formatCurrency(op.total, op.currency)}
        </span>
        <span className="font-mono text-[11px] text-fg-subtle">
          aplicado {formatCurrency(op.applied, op.currency)} · taxa {formatCurrency(op.fee, op.currency)}
        </span>
      </div>
      <button
        type="button"
        onClick={onRemove}
        aria-label="Excluir operação"
        className="flex size-8 shrink-0 items-center justify-center border border-edge text-fg-muted opacity-0 transition-all duration-150 hover:border-negative/60 hover:text-negative group-hover:opacity-100 focus-visible:opacity-100"
      >
        <Trash2 className="size-4" strokeWidth={1.8} />
      </button>
    </li>
  )
}

function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/70" onClick={onClose} aria-hidden />
      <div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className="relative flex max-h-[92dvh] w-full max-w-md flex-col gap-5 overflow-y-auto border border-edge bg-surface p-6"
      >
        <div className="flex items-start justify-between gap-4">
          <div className="flex flex-col gap-1.5">
            <span className="eyebrow">Bitcoin</span>
            <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">{title}</h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Fechar"
            className="flex size-8 shrink-0 items-center justify-center border border-edge text-fg-muted transition-colors duration-150 hover:border-white/30 hover:text-fg"
          >
            <X className="size-4" strokeWidth={1.8} />
          </button>
        </div>
        {children}
      </div>
    </div>
  )
}

const inputClass = 'w-full border border-edge bg-background px-3 py-2 text-sm text-fg outline-none focus:border-brand/60'
const labelClass = 'flex flex-col gap-1.5 text-xs text-fg-muted'

function Choice<T extends string>({ value, options, onChange }: { value: T; options: [T, string][]; onChange: (v: T) => void }) {
  return (
    <div className="flex gap-2">
      {options.map(([v, label]) => (
        <button
          key={v}
          type="button"
          onClick={() => onChange(v)}
          aria-pressed={value === v}
          className={cn(
            'flex-1 border px-3 py-2 text-xs transition-colors duration-150',
            value === v ? 'border-brand bg-brand-soft text-brand' : 'border-edge text-fg-muted hover:text-fg',
          )}
        >
          {label}
        </button>
      ))}
    </div>
  )
}

const money = (n: number | null) => (n === null ? '' : formatAmountInput(n))

/** Nova operação: o print do comprovante preenche o formulário; a pessoa confere e salva. Ou preenche à mão. */
function OperationDialog({ onClose, onSaved }: { onClose: () => void; onSaved: () => void }) {
  const fileRef = useRef<HTMLInputElement>(null)
  const [kind, setKind] = useState<OperationKind>('CONTRIBUTION')
  const [currency, setCurrency] = useState<Currency>('BRL')
  const [executedAt, setExecutedAt] = useState(() => toLocalInput(new Date()))
  const [total, setTotal] = useState('')
  const [fee, setFee] = useState('0,00')
  const [quantity, setQuantity] = useState('')
  const [price, setPrice] = useState('')
  const [fromReceipt, setFromReceipt] = useState(false)
  const [reading, setReading] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  function fill(r: BtcReceipt) {
    if (r.kind) setKind(r.kind)
    if (r.currency) setCurrency(r.currency)
    if (r.executedAt) setExecutedAt(r.executedAt.slice(0, 16))
    // Sem total no print, o valor aplicado + taxa dá o mesmo número.
    const t = r.total ?? (r.applied !== null ? r.applied + (r.fee ?? 0) : null)
    setTotal(money(t))
    setFee(money(r.fee ?? 0))
    setQuantity(r.btcQuantity === null ? '' : formatBtc(r.btcQuantity))
    setPrice(money(r.price))
    setFromReceipt(true)
    const missing = [!r.executedAt && 'data', t === null && 'valor', r.btcQuantity === null && 'quantidade'].filter(Boolean)
    setNotice(
      missing.length > 0
        ? `Li o comprovante, mas não achei: ${missing.join(', ')}. Complete antes de salvar.`
        : 'Li o comprovante. Confira os valores antes de salvar.',
    )
  }

  async function onFile(file: File | undefined) {
    if (!file) return
    setReading(true)
    setError(null)
    setNotice(null)
    try {
      fill(await portfolioApi.readReceipt(file))
    } catch (e) {
      setError(errorText(e))
    } finally {
      setReading(false)
      if (fileRef.current) fileRef.current.value = ''
    }
  }

  const totalValue = parseAmountInput(total)
  const feeValue = fee.trim() === '' ? 0 : parseAmountInput(fee)
  const applied = totalValue !== null && feeValue !== null ? appliedValue(kind, totalValue, feeValue) : null

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (totalValue === null || totalValue <= 0) return setError('Valor total inválido. Use o formato 20.000,00.')
    if (feeValue === null) return setError('Taxa inválida. Use o formato 120,00 (ou 0).')
    const btcQuantity = parseBtcQuantity(quantity)
    if (btcQuantity === null) return setError('Quantidade de BTC inválida (até 8 casas, ex.: 0,05397513).')
    const priceValue = price.trim() === '' ? undefined : parseAmountInput(price)
    if (priceValue === null) return setError('Preço inválido. Use o formato 368.317,77 ou deixe em branco.')
    const when = new Date(executedAt)
    if (Number.isNaN(when.getTime())) return setError('Informe a data e a hora da operação.')
    setSaving(true)
    setError(null)
    try {
      await portfolioApi.addOperation({
        kind,
        currency,
        executedAt: when.toISOString(),
        total: totalValue,
        fee: feeValue,
        btcQuantity,
        price: priceValue,
        source: fromReceipt ? 'RECEIPT' : 'MANUAL',
      })
      onSaved()
    } catch (err) {
      setError(errorText(err))
      setSaving(false)
    }
  }

  const symbol = currency === 'EUR' ? '€' : 'R$'
  return (
    <Dialog title="Nova operação" onClose={onClose}>
      <input
        ref={fileRef}
        type="file"
        accept="image/png,image/jpeg,image/webp"
        className="hidden"
        onChange={(e) => onFile(e.target.files?.[0])}
      />
      <button
        type="button"
        disabled={reading}
        onClick={() => fileRef.current?.click()}
        className="flex items-center justify-center gap-2 border border-dashed border-brand/60 px-4 py-4 text-sm text-brand transition-colors duration-150 hover:bg-brand-soft disabled:opacity-60"
      >
        <ImageUp className="size-4" strokeWidth={1.8} />
        {reading ? 'Lendo o comprovante…' : 'Enviar print do comprovante'}
      </button>
      {notice && <p className="text-xs text-fg-muted">{notice}</p>}
      <div className="flex items-center gap-3 font-mono text-[11px] text-fg-subtle">
        <span className="h-px flex-1 bg-edge" /> ou preencha <span className="h-px flex-1 bg-edge" />
      </div>

      <form onSubmit={submit} className="flex flex-col gap-4">
        <Choice value={kind} options={[['CONTRIBUTION', 'Compra'], ['WITHDRAWAL', 'Venda']]} onChange={setKind} />
        <Choice value={currency} options={[['BRL', 'Real (R$)'], ['EUR', 'Euro (€)']]} onChange={setCurrency} />
        <label className={labelClass}>
          Data e hora
          <input type="datetime-local" className={inputClass} value={executedAt} onChange={(e) => setExecutedAt(e.target.value)} />
        </label>
        <div className="grid grid-cols-2 gap-3">
          <label className={labelClass}>
            Total da transação ({symbol})
            <input className={inputClass} inputMode="decimal" value={total} onChange={(e) => setTotal(e.target.value)} placeholder="20.000,00" />
          </label>
          <label className={labelClass}>
            Taxa ({symbol})
            <input className={inputClass} inputMode="decimal" value={fee} onChange={(e) => setFee(e.target.value)} placeholder="120,00" />
          </label>
        </div>
        <p className="font-mono text-[11px] text-fg-subtle">
          Valor aplicado: {applied === null ? '—' : formatCurrency(applied, currency)}
        </p>
        <div className="grid grid-cols-2 gap-3">
          <label className={labelClass}>
            Quantidade de BTC
            <input className={inputClass} inputMode="decimal" value={quantity} onChange={(e) => setQuantity(e.target.value)} placeholder="0,05397513" />
          </label>
          <label className={labelClass}>
            Preço de 1 BTC ({symbol})
            <input className={inputClass} inputMode="decimal" value={price} onChange={(e) => setPrice(e.target.value)} placeholder="opcional" />
          </label>
        </div>
        {error && <p className="text-xs text-negative">{error}</p>}
        <button type="submit" disabled={saving || reading} className="bg-brand px-4 py-2.5 text-sm font-semibold text-background disabled:opacity-60">
          {saving ? 'Salvando…' : kind === 'CONTRIBUTION' ? 'Salvar compra' : 'Salvar venda'}
        </button>
      </form>
    </Dialog>
  )
}
