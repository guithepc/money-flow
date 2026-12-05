import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { Bitcoin, Landmark, Plus, Trash2, TrendingUp, X } from 'lucide-react'
import { KpiStrip, type KpiItem } from '@/components/KpiStrip'
import { ApiError, portfolioApi } from '@/lib/api'
import {
  describePricedAt,
  formatPercent,
  parseBtcQuantity,
  type AssetType,
  type MovementKind,
  type PortfolioPosition,
  type PortfolioSummary,
} from '@/lib/portfolio'
import { cn, formatCurrency, parseAmountInput, type Currency } from '@/lib/utils'

const today = () => new Date().toISOString().slice(0, 10)

function errorText(e: unknown): string {
  return e instanceof ApiError || e instanceof Error ? e.message : 'erro inesperado'
}

/** Investimentos (PCT-117): Bitcoin e CDI, com valor atual e rendimento calculados no backend. */
export function Investments() {
  const [data, setData] = useState<PortfolioSummary | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [creating, setCreating] = useState(false)
  const [moving, setMoving] = useState<PortfolioPosition | null>(null)

  const load = useCallback(() => {
    portfolioApi
      .summary()
      .then((s) => {
        setData(s)
        setError(null)
      })
      .catch((e) => setError(errorText(e)))
  }, [])
  useEffect(load, [load])

  const loading = data === null && error === null
  const kpis: KpiItem[] = [
    { label: 'Valor hoje · BRL', value: data?.totalBrl ?? 0, currency: 'BRL', icon: TrendingUp, tone: 'neutral' },
    { label: 'Valor hoje · EUR', value: data?.totalEur ?? 0, currency: 'EUR', icon: TrendingUp, tone: 'neutral' },
  ]

  async function remove(position: PortfolioPosition) {
    if (!window.confirm(`Excluir "${position.label}" e todos os lançamentos dela?`)) return
    try {
      await portfolioApi.removePosition(position.positionId)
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
          Bitcoin pela cotação do momento e renda fixa pelo CDI do Banco Central.
          {data?.eurBrl ? ` Câmbio PTAX: € 1 = ${formatCurrency(data.eurBrl, 'BRL')}.` : ''}
        </p>
      </header>

      {error && (
        <div className="mb-6 border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">
          Não foi possível carregar a carteira: {error}
        </div>
      )}

      <div className="mb-7 max-w-5xl">
        <KpiStrip loading={loading} items={kpis} />
      </div>

      <section className="flex flex-col border border-edge bg-surface">
        <div className="flex items-end justify-between gap-4 px-6 pt-6 pb-4">
          <div className="flex flex-col gap-1.5">
            <span className="eyebrow">Suas posições</span>
            <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Quanto rendeu</h2>
          </div>
          <button
            type="button"
            onClick={() => setCreating(true)}
            className="flex items-center gap-2 border border-edge px-3 py-2 text-xs text-fg transition-colors duration-150 hover:border-brand/60"
          >
            <Plus className="size-4" strokeWidth={2} /> Nova posição
          </button>
        </div>

        {loading ? (
          <div className="flex flex-col gap-px px-6 pb-6">
            {Array.from({ length: 2 }).map((_, i) => (
              <div key={i} className="h-20 animate-pulse bg-surface-raised" />
            ))}
          </div>
        ) : !data || data.positions.length === 0 ? (
          <div className="flex flex-col items-center gap-2 px-6 py-10 text-center">
            <p className="text-sm text-fg-muted">Nenhum investimento cadastrado ainda.</p>
            <p className="font-mono text-xs text-fg-subtle">
              Crie uma posição (Bitcoin ou CDI) e lance o primeiro aporte. Já tem dinheiro aplicado? Lance o saldo de hoje.
            </p>
          </div>
        ) : (
          <ul className="flex flex-col border-t border-white/8">
            {data.positions.map((p) => (
              <PositionRow key={p.positionId} position={p} onMove={() => setMoving(p)} onRemove={() => remove(p)} />
            ))}
          </ul>
        )}
      </section>

      {creating && (
        <NewPositionDialog
          onClose={() => setCreating(false)}
          onCreated={(position) => {
            setCreating(false)
            load()
            setMoving(position)
          }}
        />
      )}
      {moving && (
        <MovementDialog
          position={moving}
          onClose={() => setMoving(null)}
          onSaved={() => {
            setMoving(null)
            load()
          }}
        />
      )}
    </main>
  )
}

function PositionRow({ position: p, onMove, onRemove }: { position: PortfolioPosition; onMove: () => void; onRemove: () => void }) {
  const Icon = p.assetType === 'BTC' ? Bitcoin : Landmark
  const detail =
    p.assetType === 'BTC'
      ? `${(p.quantity ?? 0).toLocaleString('pt-BR', { maximumFractionDigits: 8 })} BTC · ${p.currency}`
      : `${p.cdiPercent}% do CDI · ${p.taxExempt ? 'isento de IR' : 'com IR'}`
  const profitTone = p.profit === null ? 'text-fg-subtle' : p.profit < 0 ? 'text-negative' : 'text-data'
  return (
    <li className="group flex min-h-20 flex-wrap items-center gap-4 border-b border-white/8 px-6 py-3 last:border-b-0 hover:bg-white/[0.03]">
      <span className="flex size-8 shrink-0 items-center justify-center border border-edge">
        <Icon className="size-4 text-fg-muted" strokeWidth={1.8} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="truncate text-sm font-semibold text-fg">{p.label}</span>
        <span className="font-mono text-[11px] text-fg-subtle">{detail}</span>
        <span className={cn('font-mono text-[11px]', p.stale ? 'text-negative' : 'text-fg-subtle')}>
          {p.assetType === 'BTC' ? 'Cotação' : 'CDI'} {describePricedAt(p.pricedAt)}
          {p.stale ? ' · desatualizado' : ''}
        </span>
      </div>
      <div className="flex w-40 shrink-0 flex-col items-end gap-0.5">
        <span className="font-display text-[15px] font-medium tabular-nums text-fg">
          {p.currentValue === null ? '—' : formatCurrency(p.currentValue, p.currency)}
        </span>
        <span className="font-mono text-[11px] text-fg-subtle">investido {formatCurrency(p.invested, p.currency)}</span>
        {p.incomeTax > 0 && p.netValue !== null && (
          <span className="font-mono text-[11px] text-fg-subtle">líquido ~{formatCurrency(p.netValue, p.currency)}</span>
        )}
      </div>
      <div className={cn('flex w-28 shrink-0 flex-col items-end gap-0.5 font-mono text-xs', profitTone)}>
        <span>{p.profit === null ? '—' : formatCurrency(p.profit, p.currency)}</span>
        <span>{formatPercent(p.profitPercent)}</span>
      </div>
      <div className="flex shrink-0 gap-2">
        <button
          type="button"
          onClick={onMove}
          className="border border-edge px-3 py-2 text-xs text-fg transition-colors duration-150 hover:border-brand/60"
        >
          Lançar
        </button>
        <button
          type="button"
          onClick={onRemove}
          aria-label={`Excluir ${p.label}`}
          className="flex size-8 items-center justify-center border border-edge text-fg-muted transition-colors duration-150 hover:border-negative/60 hover:text-negative"
        >
          <Trash2 className="size-4" strokeWidth={1.8} />
        </button>
      </div>
    </li>
  )
}

function Dialog({ eyebrow, title, onClose, children }: { eyebrow: string; title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/70" onClick={onClose} aria-hidden />
      <div role="dialog" aria-modal="true" aria-label={title} className="relative flex w-full max-w-md flex-col gap-5 border border-edge bg-surface p-6">
        <div className="flex items-start justify-between gap-4">
          <div className="flex flex-col gap-1.5">
            <span className="eyebrow">{eyebrow}</span>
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

function NewPositionDialog({ onClose, onCreated }: { onClose: () => void; onCreated: (p: PortfolioPosition) => void }) {
  const [assetType, setAssetType] = useState<AssetType>('CDI')
  const [label, setLabel] = useState('')
  const [currency, setCurrency] = useState<Currency>('BRL')
  const [cdiPercent, setCdiPercent] = useState('100')
  const [taxExempt, setTaxExempt] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    const percent = Number(cdiPercent.replace(',', '.'))
    if (assetType === 'CDI' && !(percent > 0)) return setError('Informe o % do CDI (ex.: 100 ou 110).')
    setSaving(true)
    try {
      const created = await portfolioApi.createPosition(
        assetType === 'CDI'
          ? { assetType, label: label || undefined, cdiPercent: percent, taxExempt }
          : { assetType, label: label || undefined, currency },
      )
      onCreated(created)
    } catch (err) {
      setError(errorText(err))
      setSaving(false)
    }
  }

  return (
    <Dialog eyebrow="Investimento" title="Nova posição" onClose={onClose}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Choice value={assetType} options={[['CDI', 'Renda fixa (CDI)'], ['BTC', 'Bitcoin']]} onChange={setAssetType} />
        <label className={labelClass}>
          Nome
          <input className={inputClass} value={label} onChange={(e) => setLabel(e.target.value)} placeholder={assetType === 'BTC' ? 'Bitcoin' : 'CDB Inter 110%'} maxLength={80} />
        </label>
        {assetType === 'CDI' ? (
          <>
            <label className={labelClass}>
              % do CDI
              <input className={inputClass} inputMode="decimal" value={cdiPercent} onChange={(e) => setCdiPercent(e.target.value)} />
            </label>
            <Choice
              value={taxExempt ? 'yes' : 'no'}
              options={[['no', 'CDB / Tesouro (com IR)'], ['yes', 'LCI / LCA (isento)']]}
              onChange={(v) => setTaxExempt(v === 'yes')}
            />
          </>
        ) : (
          <label className={labelClass}>
            Moeda em que você compra
            <Choice value={currency} options={[['BRL', 'Real (R$)'], ['EUR', 'Euro (€)']]} onChange={setCurrency} />
          </label>
        )}
        {error && <p className="text-xs text-negative">{error}</p>}
        <button type="submit" disabled={saving} className="bg-brand px-4 py-2.5 text-sm font-semibold text-background disabled:opacity-60">
          {saving ? 'Criando…' : 'Criar e lançar aporte'}
        </button>
      </form>
    </Dialog>
  )
}

function MovementDialog({ position, onClose, onSaved }: { position: PortfolioPosition; onClose: () => void; onSaved: () => void }) {
  const [kind, setKind] = useState<MovementKind>('CONTRIBUTION')
  const [date, setDate] = useState(today)
  const [amount, setAmount] = useState('')
  const [quantity, setQuantity] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const btc = position.assetType === 'BTC'

  async function submit(e: FormEvent) {
    e.preventDefault()
    const value = parseAmountInput(amount)
    if (value === null || value <= 0) return setError('Valor inválido. Use o formato 1.250,90.')
    const btcQuantity = btc ? parseBtcQuantity(quantity) : null
    if (btc && btcQuantity === null) return setError('Quantidade de BTC inválida (até 8 casas, ex.: 0,0025).')
    setSaving(true)
    try {
      await portfolioApi.addMovement(position.positionId, { kind, date, amount: value, btcQuantity: btcQuantity ?? undefined })
      onSaved()
    } catch (err) {
      setError(errorText(err))
      setSaving(false)
    }
  }

  const symbol = position.currency === 'EUR' ? '€' : 'R$'
  return (
    <Dialog eyebrow={position.label} title="Lançar movimento" onClose={onClose}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Choice
          value={kind}
          options={btc ? [['CONTRIBUTION', 'Compra'], ['WITHDRAWAL', 'Venda']] : [['CONTRIBUTION', 'Aporte'], ['WITHDRAWAL', 'Resgate']]}
          onChange={setKind}
        />
        <label className={labelClass}>
          Data
          <input type="date" className={inputClass} value={date} max={today()} onChange={(e) => setDate(e.target.value)} />
        </label>
        <label className={labelClass}>
          {btc ? `Valor ${kind === 'CONTRIBUTION' ? 'pago, com taxas' : 'recebido'} (${symbol})` : `Valor (${symbol})`}
          <input className={inputClass} inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="1.000,00" />
        </label>
        {btc && (
          <label className={labelClass}>
            Quantidade de BTC
            <input className={inputClass} inputMode="decimal" value={quantity} onChange={(e) => setQuantity(e.target.value)} placeholder="0,0025" />
          </label>
        )}
        {error && <p className="text-xs text-negative">{error}</p>}
        <button type="submit" disabled={saving} className="bg-brand px-4 py-2.5 text-sm font-semibold text-background disabled:opacity-60">
          {saving ? 'Salvando…' : 'Salvar'}
        </button>
      </form>
    </Dialog>
  )
}
