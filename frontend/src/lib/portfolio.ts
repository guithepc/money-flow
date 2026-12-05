import type { Currency } from './utils'

/** Carteira de investimentos (PCT-117): o formato que o backend devolve em `/api/portfolio`. */
export type AssetType = 'BTC' | 'CDI'
export type MovementKind = 'CONTRIBUTION' | 'WITHDRAWAL'

export interface PortfolioPosition {
  positionId: number
  assetType: AssetType
  label: string
  currency: Currency
  cdiPercent: number | null
  taxExempt: boolean
  quantity: number | null
  invested: number
  /** null quando nunca houve cotação. */
  currentValue: number | null
  profit: number | null
  profitPercent: number | null
  incomeTax: number
  netValue: number | null
  currentValueBrl: number | null
  currentValueEur: number | null
  /** Quando a cotação (BTC) ou o último CDI usado foi publicado. */
  pricedAt: string | null
  stale: boolean
}

export interface PortfolioSummary {
  positions: PortfolioPosition[]
  totalBrl: number
  totalEur: number
  eurBrl: number | null
  eurBrlAt: string | null
}

export interface NewPosition {
  assetType: AssetType
  label?: string
  currency?: Currency
  cdiPercent?: number
  taxExempt?: boolean
}

export interface NewMovement {
  kind: MovementKind
  date: string
  amount: number
  btcQuantity?: number
}

/** BTC com até 8 casas; aceita vírgula ou ponto como decimal (`0,0025` · `0.0025`). null se inválido. */
export function parseBtcQuantity(raw: string): number | null {
  const value = raw.trim().replace(',', '.')
  if (!/^\d+(\.\d{1,8})?$/.test(value)) return null
  const n = Number(value)
  return n > 0 ? n : null
}

/** `+12,34%` / `-3,10%`; traço quando não há rendimento calculável. */
export function formatPercent(value: number | null): string {
  if (value === null || !Number.isFinite(value)) return '—'
  const sign = value > 0 ? '+' : value < 0 ? '-' : ''
  return `${sign}${Math.abs(value).toFixed(2).replace('.', ',')}%`
}

/** "há 5 min", "há 3 h", "em 02/12" — de quando é a cotação/CDI mostrado. */
export function describePricedAt(pricedAt: string | null, now: Date = new Date()): string {
  if (!pricedAt) return 'sem cotação ainda'
  const at = new Date(pricedAt)
  const minutes = Math.round((now.getTime() - at.getTime()) / 60000)
  if (minutes < 1) return 'agora'
  if (minutes < 60) return `há ${minutes} min`
  if (minutes < 24 * 60) return `há ${Math.round(minutes / 60)} h`
  return `em ${String(at.getDate()).padStart(2, '0')}/${String(at.getMonth() + 1).padStart(2, '0')}`
}
