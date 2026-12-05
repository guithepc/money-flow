import { useEffect, useState } from 'react'
import { adminApi } from '@/lib/api'
import { biggestDrop, formatHours, funnelStages } from '@/lib/funnel'
import type { AdminFunnel } from '@/lib/types'

const nf = new Intl.NumberFormat('pt-BR')
const pf = new Intl.NumberFormat('pt-BR', { style: 'percent', maximumFractionDigits: 0 })

/** "2026-11-23" → "23/11/2026", sem passar por Date (fuso). */
function weekLabel(week: string): string {
  const [y, m, d] = week.split('-')
  return `Semana de ${d}/${m}/${y}`
}

/** Funil de ativação (PCT-67): em que etapa os usuários param, com filtro por semana de cadastro. */
export function ActivationFunnel() {
  const [funnel, setFunnel] = useState<AdminFunnel | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [week, setWeek] = useState<string>('all')

  useEffect(() => {
    let active = true
    adminApi
      .funnel()
      .then((f) => active && setFunnel(f))
      .catch(() => active && setError('Não foi possível carregar o funil.'))
    return () => {
      active = false
    }
  }, [])

  const cohort = funnel && (week === 'all' ? funnel.total : funnel.weeks.find((w) => w.week === week) ?? funnel.total)
  const stages = cohort ? funnelStages(cohort) : []
  const drop = biggestDrop(stages)

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <span className="eyebrow">Funil de ativação</span>
        {funnel && (
          <select
            aria-label="Semana de cadastro"
            value={week}
            onChange={(e) => setWeek(e.target.value)}
            className="border border-edge bg-surface px-3 py-1.5 font-mono text-[12px] text-fg"
          >
            <option value="all">Todas as semanas</option>
            {funnel.weeks.map((w) => (
              <option key={w.week} value={w.week ?? ''}>
                {weekLabel(w.week ?? '')} · {nf.format(w.signedUp)}
              </option>
            ))}
          </select>
        )}
      </div>

      {error && <div className="border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">{error}</div>}
      {!funnel && !error && <div className="h-64 animate-pulse bg-surface-raised" />}

      {cohort && (
        <div className="flex flex-col gap-5 border border-edge bg-surface p-5">
          <ol className="flex flex-col gap-3">
            {stages.map((stage) => (
              <li key={stage.key} className="flex flex-col gap-1.5">
                <div className="flex items-baseline justify-between gap-3 text-sm">
                  <span className={drop?.stage.key === stage.key ? 'text-negative' : 'text-fg'}>{stage.label}</span>
                  <span className="font-mono text-[12px] tabular-nums text-fg-muted">
                    {nf.format(stage.count)}
                    {stage.rate !== null && ` · ${pf.format(stage.rate)}`}
                    {stage.key === 'returnedNextWeek' && ` de ${nf.format(stage.base)} com 14+ dias`}
                  </span>
                </div>
                <div className="h-2 w-full bg-surface-raised">
                  <div className="h-full bg-brand" style={{ width: `${Math.round((stage.rate ?? 0) * 100)}%` }} />
                </div>
              </li>
            ))}
          </ol>

          <div className="flex flex-wrap gap-x-8 gap-y-2 border-t border-edge pt-4 font-mono text-[12px] text-fg-muted">
            <span>
              Mediana cadastro → 1ª transação:{' '}
              <span className="text-fg">{formatHours(cohort.medianHoursToFirstTransaction)}</span>
            </span>
            {drop && (
              <span>
                Maior queda: <span className="text-negative">{drop.stage.label}</span> (−{Math.round(drop.drop * 100)} p.p.)
              </span>
            )}
          </div>
          <p className="text-[12px] text-fg-subtle">
            Cada etapa conta quem chegou nela, sobre o total de cadastros. Pelo PWA dá pra concluir o onboarding sem
            vincular o Telegram, então as etapas não são aninhadas.
          </p>
        </div>
      )}
    </section>
  )
}
