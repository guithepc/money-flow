import { useEffect, useMemo, useState } from 'react'
import { ArrowDownRight, ArrowUpRight, Eye, EyeOff, Plus, Scale } from 'lucide-react'
import { AccountSwitcher } from '@/components/AccountSwitcher'
import { KpiStrip } from '@/components/KpiStrip'
import { CategoryDonut } from '@/components/CategoryDonut'
import { BalanceHistoryChart } from '@/components/BalanceHistoryChart'
import { IncomeExpenseChart } from '@/components/IncomeExpenseChart'
import { RecentTransactions } from '@/components/RecentTransactions'
import { EditTransactionDialog } from '@/components/EditTransactionDialog'
import { NewTransactionDialog } from '@/components/NewTransactionDialog'
import { PeriodPicker } from '@/components/PeriodPicker'
import { useCurrency } from '@/contexts/CurrencyContext'
import { useReports } from '@/hooks/useReports'
import { useTransactions } from '@/hooks/useTransactions'
import type { DateRange, Transaction } from '@/lib/types'
import { currentMonthRange } from '@/lib/utils'

export function Dashboard() {
  // draft = o que está nos inputs; applied = o que dispara o fetch (ao clicar na lupa).
  const [draftRange, setDraftRange] = useState<DateRange>(currentMonthRange)
  const [appliedRange, setAppliedRange] = useState<DateRange>(draftRange)
  // null = "Todas as contas" (agregado). Ao selecionar, os hooks repassam accountId.
  const [selectedAccountId, setSelectedAccountId] = useState<number | null>(null)
  const [editing, setEditing] = useState<Transaction | null>(null)
  // Botão "+": lançamento manual, sem IA.
  const [adding, setAdding] = useState(false)

  const {
    valuesVisible,
    toggleValuesVisible,
    accounts,
    accountsLoading,
    accountsError,
    refreshAccounts,
    currency,
    setCurrency,
  } = useCurrency()
  // Saldos frescos ao voltar pro dashboard (a tela de gravar pode ter registrado algo).
  useEffect(() => refreshAccounts(), [refreshAccounts])

  // Trocar a moeda limpa a conta escolhida — voltar pra moeda anterior não
  // ressuscita a seleção antiga.
  const [prevCurrency, setPrevCurrency] = useState(currency)
  if (prevCurrency !== currency) {
    setPrevCurrency(currency)
    setSelectedAccountId(null)
  }
  // Sem câmbio: o dashboard só mostra (e só soma) as contas da moeda selecionada.
  const currencyAccounts = useMemo(
    () => accounts.filter((a) => a.currency === currency),
    [accounts, currency],
  )
  // Conta escolhida em outra moeda deixa de valer ao trocar o filtro → volta pra "Todas".
  const activeAccountId = currencyAccounts.some((a) => a.accountId === selectedAccountId)
    ? selectedAccountId
    : null
  const scope = { accountId: activeAccountId ?? undefined, currency }

  // Só busca depois de conhecer as contas — a moeda padrão vem delas. Se as
  // contas falharem, não chuta uma moeda: mostra o erro e o estado vazio.
  const ready = !accountsLoading && !accountsError
  const reports = useReports(appliedRange, scope, ready)
  const transactions = useTransactions(appliedRange, scope, ready)
  const data = ready ? reports.data : null
  const loading = ready && reports.loading
  const error = accountsError ?? reports.error
  const balance = data?.balance ?? 0

  return (
    <main className="bg-page-grid flex-1 overflow-y-auto px-10 pt-9 pb-10">
      <header className="mb-7 flex flex-wrap items-end justify-between gap-6">
        <div className="flex flex-col gap-2.5">
          <span className="eyebrow">Visão geral</span>
          <div className="flex items-center gap-4">
            <h1 className="font-display text-5xl leading-[52px] font-normal tracking-[-0.02em] text-fg">
              Dashboard
            </h1>
            <button
              type="button"
              onClick={toggleValuesVisible}
              className="flex size-8 items-center justify-center border border-edge text-fg-muted transition-colors duration-150 hover:border-white/30 hover:text-fg"
              title={valuesVisible ? 'Ocultar valores' : 'Mostrar valores'}
              aria-label={valuesVisible ? 'Ocultar valores' : 'Mostrar valores'}
            >
              {valuesVisible ? (
                <Eye className="size-4" strokeWidth={1.8} />
              ) : (
                <EyeOff className="size-4" strokeWidth={1.8} />
              )}
            </button>
          </div>
          <p className="text-[15px] text-fg-muted">Suas finanças organizadas em 5 segundos.</p>
        </div>
        <div className="flex flex-wrap items-stretch gap-3">
          <button
            type="button"
            onClick={() => setAdding(true)}
            disabled={!ready}
            className="flex items-center gap-2 bg-brand px-4 text-sm font-semibold uppercase tracking-[0.04em] text-black transition-opacity duration-150 hover:opacity-90 disabled:opacity-50"
            title="Adicionar gasto ou entrada"
          >
            <Plus className="size-4" strokeWidth={2.2} />
            Nova operação
          </button>
          <PeriodPicker
            range={draftRange}
            onChange={setDraftRange}
            onSearch={() => setAppliedRange(draftRange)}
            onApply={(r) => {
              setDraftRange(r)
              setAppliedRange(r)
            }}
          />
        </div>
      </header>

      {error && (
        <div className="mb-6 border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">
          Não foi possível carregar os dados: {error}
        </div>
      )}

      {/* Saldo (switcher de contas) + histórico no tempo */}
      <section className="mb-7 grid grid-cols-1 gap-6 xl:grid-cols-[400px_1fr]">
        <AccountSwitcher
          accounts={currencyAccounts}
          selectedId={activeAccountId}
          onSelect={setSelectedAccountId}
          loading={accountsLoading}
          allAccounts={accounts}
          currency={currency}
          onCurrencyChange={setCurrency}
        />
        <BalanceHistoryChart
          data={data?.balanceHistory}
          loading={loading}
          range={appliedRange}
          currentBalance={
            activeAccountId == null
              ? currencyAccounts.reduce((sum, a) => sum + a.amount, 0)
              : (currencyAccounts.find((a) => a.accountId === activeAccountId)?.amount ?? 0)
          }
        />
      </section>

      <div className="mb-7">
        <KpiStrip
          loading={loading}
          items={[
            { label: 'Entrada', value: data?.totalIncome ?? 0, icon: ArrowUpRight, tone: 'data' },
            { label: 'Gasto', value: data?.totalSpent ?? 0, icon: ArrowDownRight, tone: 'negative' },
            {
              label: 'Saldo do período',
              value: balance,
              icon: Scale,
              tone: balance < 0 ? 'negative' : 'neutral',
            },
          ]}
        />
      </div>

      {/* Esquerda: categorias + comparativo · Direita: transações por dia */}
      <section className="grid grid-cols-1 gap-6 xl:grid-cols-[1fr_420px]">
        <div className="flex min-w-0 flex-col gap-6">
          <CategoryDonut data={data?.ranking ?? []} loading={loading} />
          <IncomeExpenseChart data={data?.monthlyIncomeExpense ?? []} loading={loading} />
        </div>
        <RecentTransactions
          data={ready ? transactions.data : []}
          loading={ready && transactions.loading}
          onSelect={setEditing}
        />
      </section>

      {adding && (
        <NewTransactionDialog
          accounts={accounts}
          initialCurrency={currency}
          initialAccountId={activeAccountId}
          onClose={() => setAdding(false)}
          onSaved={() => {
            setAdding(false)
            reports.reload()
            transactions.reload()
            refreshAccounts()
          }}
        />
      )}

      {editing && (
        <EditTransactionDialog
          transaction={editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            reports.reload()
            transactions.reload()
            // O saldo da conta mudou no backend.
            refreshAccounts()
          }}
        />
      )}
    </main>
  )
}
