import type { FunnelCohort } from './types'

export interface FunnelStage {
  key: string
  label: string
  count: number
  /** Base do percentual: cadastros, ou só os elegíveis (≥ 14 dias) na etapa "voltou". */
  base: number
  /** 0–1; null quando a base é zero. */
  rate: number | null
}

/**
 * Etapas do funil de ativação (PCT-67), na ordem do produto. Cada etapa conta os usuários da coorte que
 * chegaram nela, independente das outras: com o onboarding do PWA dá pra terminar sem vincular o Telegram.
 */
export function funnelStages(cohort: FunnelCohort): FunnelStage[] {
  const ofSignups = (key: string, label: string, count: number): FunnelStage => ({
    key,
    label,
    count,
    base: cohort.signedUp,
    rate: cohort.signedUp > 0 ? count / cohort.signedUp : null,
  })
  return [
    ofSignups('signedUp', 'Cadastrou', cohort.signedUp),
    ofSignups('linkedTelegram', 'Vinculou Telegram', cohort.linkedTelegram),
    ofSignups('finishedOnboarding', 'Terminou onboarding', cohort.finishedOnboarding),
    ofSignups('firstTransaction', '1ª transação', cohort.firstTransaction),
    {
      key: 'returnedNextWeek',
      label: 'Voltou na semana seguinte',
      count: cohort.returnedNextWeek,
      base: cohort.returnEligible,
      rate: cohort.returnEligible > 0 ? cohort.returnedNextWeek / cohort.returnEligible : null,
    },
  ]
}

/** Etapa com a maior perda em pontos percentuais em relação à anterior; null se nenhuma perde. */
export function biggestDrop(stages: FunnelStage[]): { stage: FunnelStage; drop: number } | null {
  let worst: { stage: FunnelStage; drop: number } | null = null
  for (let i = 1; i < stages.length; i++) {
    const prev = stages[i - 1].rate
    const curr = stages[i].rate
    if (prev === null || curr === null) continue
    const drop = prev - curr
    if (drop > 0 && (worst === null || drop > worst.drop)) worst = { stage: stages[i], drop }
  }
  return worst
}

/** Mediana em horas → texto curto: "45 min", "5,2 h", "3,1 dias". */
export function formatHours(hours: number | null): string {
  if (hours === null) return '—'
  const nf = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 })
  if (hours < 1) return `${Math.round(hours * 60)} min`
  if (hours < 48) return `${nf.format(hours)} h`
  return `${nf.format(hours / 24)} dias`
}
