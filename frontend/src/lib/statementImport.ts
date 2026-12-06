import type { Lang } from './i18n'
import type { Category, StatementImport, StatementImportRow } from './types'

/** Arquivos aceitos no seletor: o backend decide o formato pelo conteúdo, não pela extensão. */
export const ACCEPTED_FILES = '.ofx,.csv,.pdf,.png,.jpg,.jpeg,.webp,application/pdf,text/csv,image/*'

export const IMPORT_TEXTS = {
  pt: {
    eyebrow: 'Extrato',
    title: 'Importar extrato',
    intro: 'PDF, print ou foto do extrato, OFX ou CSV (Revolut, Nubank). Eu categorizo o que conheço e só pergunto o resto.',
    account: 'Conta do extrato',
    choose: 'Escolher arquivo',
    reading: 'Lendo o extrato…',
    readingAi: 'Lendo o extrato com IA… pode levar uns segundos.',
    summary: (s: StatementImport['summary']) =>
      `${s.total} linhas: ${s.categorized} categorizadas, ${s.needsAnswer} precisam de você.`,
    skipped: (s: StatementImport['summary']) =>
      [
        s.duplicates ? `${s.duplicates} já registradas` : null,
        s.transfers ? `${s.transfers} ${s.transfers === 1 ? 'transferência' : 'transferências'} entre contas suas` : null,
        s.ignored ? `${s.ignored} ignoradas` : null,
        s.skippedOtherCurrency ? `${s.skippedOtherCurrency} em outra moeda` : null,
      ]
        .filter(Boolean)
        .join(' · '),
    mismatch: 'O saldo do extrato não bate com as linhas lidas. Confira antes de importar: pode ter faltado ou sobrado alguma linha.',
    reconciled: 'Saldo conferido com o extrato.',
    questions: 'O que é isso?',
    times: (n: number) => (n === 1 ? '1 vez' : `${n} vezes`),
    skip: 'Ignorar',
    skipHint: 'transferência entre contas suas ou algo que não é gasto',
    remember: 'Lembrar para os próximos extratos',
    other: 'Outra…',
    newCategory: '+ Nova categoria',
    newCategoryTitle: (kind: 'EXPENSE' | 'INCOME') => (kind === 'EXPENSE' ? 'Nova categoria de gasto' : 'Nova categoria de entrada'),
    newCategoryName: 'Nome',
    create: 'Criar e usar',
    cancel: 'Cancelar',
    categoryOtherType: 'Já existe uma categoria com esse nome do outro tipo (gasto/entrada).',
    allRows: 'Todas as linhas',
    duplicate: 'já registrada',
    transfer: 'transferência',
    ignored: 'ignorada',
    include: 'Importar mesmo assim',
    auto: { RULE: 'regra', HISTORY: 'histórico', LLM: 'IA', USER: 'você' },
    align: (v: string) => `Ajustar o saldo da conta pelo saldo final do extrato (${v}), mantendo o que entrou e saiu depois dele`,
    acceptMismatch: 'Importar mesmo com o saldo diferente',
    confirm: (n: number) => `Importar ${n} transações`,
    discard: 'Descartar',
    pending: (n: number) => `Responda ${n} ${n === 1 ? 'pergunta' : 'perguntas'} para importar.`,
    done: (n: number) => `Pronto: ${n} transações importadas.`,
    learned: (auto: number, user: number) => `${auto} categorizadas sozinho, ${user} por você. Da próxima vez eu já sei.`,
    another: 'Importar outro extrato',
    errors: {
      EMPTY: 'O arquivo está vazio.',
      UNSUPPORTED: 'Não reconheci esse arquivo. Use PDF, foto, OFX ou o CSV do Revolut ou Nubank.',
      TOO_MANY_LINES: 'Extrato grande demais: exporte um período menor.',
      NOT_A_STATEMENT: 'Isso não parece um extrato bancário.',
      UNREADABLE: 'Não consegui ler todas as linhas. Tente um arquivo mais nítido, ou o OFX/CSV do banco.',
      CURRENCY_MISMATCH: 'O extrato está em outra moeda que a conta escolhida.',
      LIMIT_REACHED: 'Limite de hoje para leitura de PDF e foto atingido. CSV e OFX continuam liberados.',
      generic: 'Não deu para importar agora. Tente de novo.',
    },
  },
  en: {
    eyebrow: 'Statement',
    title: 'Import statement',
    intro: "PDF, screenshot or photo of your statement, OFX or CSV (Revolut, Nubank). I categorize what I know and only ask about the rest.",
    account: 'Statement account',
    choose: 'Choose file',
    reading: 'Reading the statement…',
    readingAi: 'Reading the statement with AI… this can take a few seconds.',
    summary: (s: StatementImport['summary']) =>
      `${s.total} lines: ${s.categorized} categorized, ${s.needsAnswer} need you.`,
    skipped: (s: StatementImport['summary']) =>
      [
        s.duplicates ? `${s.duplicates} already registered` : null,
        s.transfers ? `${s.transfers} ${s.transfers === 1 ? 'transfer' : 'transfers'} between your accounts` : null,
        s.ignored ? `${s.ignored} ignored` : null,
        s.skippedOtherCurrency ? `${s.skippedOtherCurrency} in another currency` : null,
      ]
        .filter(Boolean)
        .join(' · '),
    mismatch: "The statement balance doesn't match the lines read. Check before importing: a line may be missing or extra.",
    reconciled: 'Balance checked against the statement.',
    questions: 'What is this?',
    times: (n: number) => (n === 1 ? 'once' : `${n} times`),
    skip: 'Ignore',
    skipHint: "transfer between your own accounts or not spending",
    remember: 'Remember for next statements',
    other: 'Other…',
    newCategory: '+ New category',
    newCategoryTitle: (kind: 'EXPENSE' | 'INCOME') => (kind === 'EXPENSE' ? 'New expense category' : 'New income category'),
    newCategoryName: 'Name',
    create: 'Create and use',
    cancel: 'Cancel',
    categoryOtherType: 'A category with this name already exists with the other type (expense/income).',
    allRows: 'All lines',
    duplicate: 'already registered',
    transfer: 'transfer',
    ignored: 'ignored',
    include: 'Import anyway',
    auto: { RULE: 'rule', HISTORY: 'history', LLM: 'AI', USER: 'you' },
    align: (v: string) => `Set the account balance from the statement's closing balance (${v}), keeping what moved after it`,
    acceptMismatch: 'Import even though the balance differs',
    confirm: (n: number) => `Import ${n} transactions`,
    discard: 'Discard',
    pending: (n: number) => `Answer ${n} ${n === 1 ? 'question' : 'questions'} to import.`,
    done: (n: number) => `Done: ${n} transactions imported.`,
    learned: (auto: number, user: number) => `${auto} categorized by me, ${user} by you. Next time I'll know.`,
    another: 'Import another statement',
    errors: {
      EMPTY: 'The file is empty.',
      UNSUPPORTED: "I didn't recognise this file. Use PDF, a photo, OFX or the Revolut or Nubank CSV.",
      TOO_MANY_LINES: 'Statement too large: export a shorter period.',
      NOT_A_STATEMENT: "This doesn't look like a bank statement.",
      UNREADABLE: "I couldn't read every line. Try a sharper file, or your bank's OFX/CSV.",
      CURRENCY_MISMATCH: "The statement is in a different currency than the chosen account.",
      LIMIT_REACHED: "Today's limit for reading PDFs and photos was reached. CSV and OFX still work.",
      generic: "Couldn't import right now. Try again.",
    },
  },
} as const

export type ImportTexts = (typeof IMPORT_TEXTS)[Lang]

/** PDF e imagens passam pela IA (mais lento): muda a mensagem de espera. */
export function readByAi(file: Pick<File, 'name' | 'type'>): boolean {
  return file.type === 'application/pdf' || file.type.startsWith('image/') || /\.(pdf|png|jpe?g|webp)$/i.test(file.name)
}

/** Valor do item "Nova categoria" nos seletores: nunca colide com um id. */
export const NEW_CATEGORY = 'new'

/** Mesmo limite do backend (CategoryController.MAX_NAME_LENGTH). */
export const MAX_CATEGORY_NAME = 50

/** Nome digitado → nome a criar, ou null se vazio/longo demais. */
export function cleanCategoryName(raw: string): string | null {
  const name = raw.trim().replace(/\s+/g, ' ')
  return name.length === 0 || name.length > MAX_CATEGORY_NAME ? null : name
}

/** Código de erro do backend → texto. */
export function importErrorMessage(code: string | undefined, lang: Lang): string {
  const errors = IMPORT_TEXTS[lang].errors
  return code && code in errors ? errors[code as keyof typeof errors] : errors.generic
}

/** Pode confirmar: tudo respondido e, se o saldo não bate, a pessoa aceitou importar assim mesmo. */
export function canConfirm(review: StatementImport, acceptMismatch: boolean): boolean {
  return review.status === 'PENDING' && review.summary.needsAnswer === 0 && review.summary.toImport > 0 && (review.reconciliation !== 'MISMATCH' || acceptMismatch)
}

/** Botões de uma pergunta: as sugestões do backend que existem e servem para o tipo, na ordem dele. */
export function suggestionButtons(suggestions: number[], categories: Category[], operation: 'EXPENSE' | 'INCOME'): Category[] {
  const byId = new Map(categories.map((c) => [c.categoryId, c]))
  return suggestions
    .map((id) => byId.get(id))
    .filter((c): c is Category => c !== undefined && c.type === operation)
}

/** Categorias que servem para uma linha (gasto só com categoria de gasto). */
export function categoriesFor(row: Pick<StatementImportRow, 'operationType'>, categories: Category[]): Category[] {
  return categories.filter((c) => c.type === row.operationType)
}
