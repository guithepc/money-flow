import type { Currency } from './utils'

/** Investimentos (PCT-117): só Bitcoin. O formato que o backend devolve em `/api/portfolio`. */
export type OperationKind = 'CONTRIBUTION' | 'WITHDRAWAL'
export type OperationSource = 'MANUAL' | 'RECEIPT'

/** O Bitcoin comprado numa moeda (BRL ou EUR), avaliado agora. */
export interface PortfolioPosition {
  positionId: number
  label: string
  currency: Currency
  quantity: number
  /** Quanto custaram as moedas que ainda estão na carteira, com taxas. */
  invested: number
  averagePrice: number | null
  /** null quando nunca houve cotação. */
  currentValue: number | null
  profit: number | null
  profitPercent: number | null
  currentValueBrl: number | null
  currentValueEur: number | null
  /** 1 BTC agora, na moeda da posição. */
  quote: number | null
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

export interface PortfolioOperation {
  operationId: number
  kind: OperationKind
  currency: Currency
  executedAt: string
  /** Dinheiro que saiu (compra) ou entrou (venda), com taxa. */
  total: number
  fee: number
  /** O que virou Bitcoin (compra: total − taxa) ou saiu dele (venda: total + taxa). */
  applied: number
  btcQuantity: number
  price: number | null
  source: OperationSource
}

export interface NewOperation {
  kind: OperationKind
  currency: Currency
  executedAt: string
  total: number
  fee: number
  btcQuantity: number
  price?: number
  source: OperationSource
}

/** O que foi lido do print do comprovante; qualquer campo pode faltar. */
export interface BtcReceipt {
  kind: OperationKind | null
  currency: Currency | null
  /** Data e hora impressas no comprovante, sem fuso: `2026-11-23T15:48`. */
  executedAt: string | null
  total: number | null
  applied: number | null
  fee: number | null
  btcQuantity: number | null
  price: number | null
}

/** BTC com até 8 casas; aceita vírgula ou ponto como decimal (`0,0025` · `0.0025`). null se inválido. */
export function parseBtcQuantity(raw: string): number | null {
  const value = raw.trim().replace(',', '.')
  if (!/^\d+(\.\d{1,8})?$/.test(value)) return null
  const n = Number(value)
  return n > 0 ? n : null
}

/** `0.05397513` → `0,05397513` (sem zeros à direita além do necessário). */
export function formatBtc(value: number): string {
  return value.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 8 })
}

/** O que virou Bitcoin: na compra a taxa sai do total; na venda ela foi descontada antes do dinheiro chegar. */
export function appliedValue(kind: OperationKind, total: number, fee: number): number {
  return Math.round((kind === 'CONTRIBUTION' ? total - fee : total + fee) * 100) / 100
}

/** `+12,34%` / `-3,10%`; traço quando não há rendimento calculável. */
export function formatPercent(value: number | null): string {
  if (value === null || !Number.isFinite(value)) return '—'
  const sign = value > 0 ? '+' : value < 0 ? '-' : ''
  return `${sign}${Math.abs(value).toFixed(2).replace('.', ',')}%`
}

/** "há 5 min", "há 3 h", "em 02/12" — de quando é a cotação mostrada. */
export function describePricedAt(pricedAt: string | null, now: Date = new Date()): string {
  if (!pricedAt) return 'sem cotação ainda'
  const at = new Date(pricedAt)
  const minutes = Math.round((now.getTime() - at.getTime()) / 60000)
  if (minutes < 1) return 'agora'
  if (minutes < 60) return `há ${minutes} min`
  if (minutes < 24 * 60) return `há ${Math.round(minutes / 60)} h`
  return `em ${String(at.getDate()).padStart(2, '0')}/${String(at.getMonth() + 1).padStart(2, '0')}`
}

/** Valor para `<input type="datetime-local">` no fuso do aparelho: `2026-12-06T19:05`. */
export function toLocalInput(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}
