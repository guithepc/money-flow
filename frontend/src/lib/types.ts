// Espelha os DTOs do backend Spring Boot.
// BigDecimal chega serializado como number no JSON.

/** TotalAmountDTO { total: BigDecimal } */
export interface TotalAmount {
  total: number
}

/** AmountAndCategoryDTO { total: BigDecimal, categoryDescription: String } */
export interface AmountAndCategory {
  total: number
  categoryDescription: string
}

/** currency ENUM do backend. */
export type Currency = 'BRL' | 'EUR' | 'USD'

/** AccountDTO { accountId: Integer, description: String, amount: BigDecimal, currency: CurrencyEnum } */
export interface Account {
  accountId: number
  description: string
  amount: number
  currency: Currency
  /** Quantas transações apontam para esta conta (usado na confirmação de exclusão). */
  transactionCount: number
}

/** operation ENUM do backend (EXPENSE, INCOME, TRANSFER). */
export type OperationType = 'EXPENSE' | 'INCOME' | 'TRANSFER'

/**
 * TransactionDTO { id, description, amount, date, categoryDescription, operationType, currency, categoryId }
 * Retornado por `GET /api/transactions`.
 */
export interface Transaction {
  id: number
  description: string
  amount: number
  date: string
  categoryDescription: string
  operationType: OperationType
  /** Moeda da conta da transação. */
  currency: Currency
  categoryId: number
}

/**
 * Ponto de série temporal diária (balance history).
 * Contrato do endpoint futuro `GET /transactions/balance-history`.
 */
export interface TimeSeriesPoint {
  date: string
  income: number
  expense: number
  net: number
}

/**
 * Income × expense agregado por mês.
 * Contrato do endpoint futuro `GET /transactions/income-expense-monthly`.
 */
export interface MonthlyIncomeExpense {
  month: string
  income: number
  expense: number
}

/** Seções navegáveis da sidebar. */
export type View = 'capture' | 'import' | 'dashboard' | 'accounts' | 'reports' | 'settings' | 'admin'

/** category_type ENUM do backend. */
export type CategoryType = 'EXPENSE' | 'INCOME'

/** CategoryDTO { categoryDescription, categoryId, type } — `GET /api/categories`. */
export interface Category {
  categoryId: number
  categoryDescription: string
  type: CategoryType
}

/** TransactionUpdateRequestDTO — corpo do `PUT /api/transactions/{id}`. */
export interface TransactionUpdate {
  description: string
  categoryId: number
  amount: number
}

/** OwnerProfileDTO { name, email, telegramLinked, termsAccepted } */
export interface OwnerProfile {
  name: string
  email: string
  telegramLinked: boolean
  /** false até o usuário aceitar a versão atual dos termos/política. */
  termsAccepted: boolean
  /** true para owners em app.admin-owner-ids; libera a aba Admin (volumetria). */
  admin: boolean
}

/** AdminMetricsDTO — volumetria global, só para admins. */
export interface AdminMetrics {
  totalUsers: number
  usersWithTelegram: number
  usersAcceptedTerms: number
  newUsers7d: number
  newUsers30d: number
  activeUsers7d: number
  activeUsers30d: number
  totalTransactions: number
  transactionsToday: number
  transactions7d: number
  transactions30d: number
  expenseCount: number
  incomeCount: number
  transferCount: number
  totalAccounts: number
  accountsByCurrency: { currency: string; count: number }[]
  last30Days: { date: string; transactions: number; signups: number }[]
}

/** AdminFunnelDTO.Cohort — uma semana de cadastro (week = segunda-feira) ou o total (week = null). */
export interface FunnelCohort {
  week: string | null
  signedUp: number
  linkedTelegram: number
  finishedOnboarding: number
  firstTransaction: number
  /** Registrou transação entre o 7º e o 14º dia após o cadastro (só conta quem já tem 14 dias). */
  returnedNextWeek: number
  /** Cadastrados há pelo menos 14 dias: base do percentual de "voltou". */
  returnEligible: number
  /** Mediana cadastro → 1ª transação, em horas; null sem transações. */
  medianHoursToFirstTransaction: number | null
}

/** AdminFunnelDTO — funil de ativação, semanas da mais nova para a mais antiga. */
export interface AdminFunnel {
  total: FunnelCohort
  weeks: FunnelCohort[]
}

/** TelegramInviteResponseDTO { link: String } — deep link para conectar o bot. */
export interface TelegramInvite {
  link: string
}

/** Intervalo de datas ISO (yyyy-mm-dd) usado nas queries de agregação. */
export type DateRange = {
  startDate: string
  endDate: string
}

/** Resultado de `POST /api/capture/text|voice`: só fatos, o texto mostrado é do PWA. */
export type CaptureStatus =
  | 'REGISTERED'
  | 'NOT_UNDERSTOOD'
  | 'CATEGORY_NOT_FOUND'
  | 'CATEGORY_TYPE_MISMATCH'
  | 'NO_ACCOUNT'
  | 'LIMIT_REACHED'

export interface CapturedTransaction {
  /** Para desfazer: `DELETE /api/transactions/{id}`. */
  id: number
  operationType: OperationType
  amount: number
  currency: Currency
  account: string
  category: string
  newBalance: number
}

export interface CaptureResponse {
  status: CaptureStatus
  /** O que o Whisper ouviu (só no áudio). */
  transcription: string | null
  transaction: CapturedTransaction | null
  /** CATEGORY_NOT_FOUND: categoria a oferecer criar. CATEGORY_TYPE_MISMATCH: a categoria do outro tipo. */
  category: { name: string; type: CategoryType } | null
  remainingToday: number | null
}

/** `GET /api/onboarding`: o mesmo estado do onboarding do bot, em quatro etapas. */
export type OnboardingStep = 'LANGUAGE' | 'ACCOUNTS' | 'FIRST_TRANSACTION' | 'DONE'

export interface OnboardingStatus {
  step: OnboardingStep
  /** `pt` | `en`; null antes de escolher. */
  language: string | null
  accounts: number
  categories: { name: string; type: CategoryType }[]
}

/** StatementImportDTO — revisão de um extrato importado (PCT-118). */
export type ImportOperation = 'EXPENSE' | 'INCOME'

export interface StatementImportRow {
  rowId: number
  date: string
  description: string
  merchantKey: string
  amount: number
  operationType: ImportOperation
  action: 'IMPORT' | 'SKIP'
  skipReason: 'DUPLICATE' | 'TRANSFER' | 'USER' | null
  categoryId: number | null
  categorySource: 'RULE' | 'HISTORY' | 'LLM' | 'USER' | null
  suggestedCategoryId: number | null
  duplicateOf: number | null
}

export interface StatementImportQuestion {
  merchantKey: string
  description: string
  operationType: ImportOperation
  count: number
  total: number
  /** Categorias mais prováveis primeiro (palpite da IA, depois as mais usadas). */
  suggestions: number[]
}

export interface StatementImport {
  importId: number
  accountId: number
  accountName: string
  currency: Currency
  format: 'OFX' | 'REVOLUT_CSV' | 'NUBANK_ACCOUNT_CSV' | 'NUBANK_CARD_CSV' | 'PDF' | 'IMAGE'
  status: 'PENDING' | 'CONFIRMED' | 'DISCARDED'
  reconciliation: 'OK' | 'MISMATCH' | 'UNAVAILABLE'
  openingBalance: number | null
  closingBalance: number | null
  periodStart: string | null
  periodEnd: string | null
  summary: {
    total: number
    toImport: number
    categorized: number
    needsAnswer: number
    duplicates: number
    transfers: number
    ignored: number
    skippedOtherCurrency: number
  }
  questions: StatementImportQuestion[]
  rows: StatementImportRow[]
}

export interface StatementImportResult {
  imported: number
  autoCategorized: number
  userCategorized: number
  corrected: number
  newBalance: number
  currency: Currency
}
