import type { TimeSeriesPoint } from '@/lib/types'

export type BalancePoint = TimeSeriesPoint & {
  /** Saldo até hoje (inclusive); `null` nos dias futuros. Linha sólida + preenchimento. */
  past: number | null
  /** Saldo de hoje em diante; `null` nos dias passados. Linha tracejada. */
  future: number | null
}

/**
 * Divide a série (um ponto por dia) no dia de hoje: o trecho até hoje fica sólido e o resto do
 * período, tracejado. Hoje entra nos dois para as linhas se encontrarem.
 * Período todo no passado → tudo sólido; todo no futuro → tudo tracejado.
 * Retorna também o índice de hoje (onde vai o quadradinho), ou -1 se o
 * período começa depois de hoje.
 */
export function splitAtToday(points: TimeSeriesPoint[], today: string): { points: BalancePoint[]; todayIndex: number } {
  let todayIndex = -1
  const out = points.map((p, i) => {
    const isPastOrToday = p.date <= today
    if (isPastOrToday) todayIndex = i
    return {
      ...p,
      past: isPastOrToday ? p.net : null,
      future: p.date >= today ? p.net : null,
    }
  })
  return { points: out, todayIndex }
}
