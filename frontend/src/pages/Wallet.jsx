
import { useCallback, useEffect, useState } from 'react'
import {
  Wallet as WalletIcon,
  IndianRupee,
  Coins,
  RefreshCw,
  ShieldCheck,
  ShieldAlert,
  ArrowDownLeft,
  ArrowUpRight,
  Clock,
  Activity,
} from 'lucide-react'

import {
  getWallet,
  getWalletLedger,
  reconcileWallet,
} from '../services/wallet'

const inr = (value) =>
  `\u20B9${Number(value ?? 0).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`

const chix = (value) =>
  `${Number(value ?? 0).toLocaleString('en-IN', {
    maximumFractionDigits: 8,
  })} CHIX`

const dateTime = (value) => {
  if (!value) return '\u2014'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) return '\u2014'

  return date.toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
  })
}

function BalanceCard({ title, available, reserved, total, asset, icon: Icon }) {
  const format = asset === 'INR' ? inr : chix

  return (
    <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
      <div className="flex items-center justify-between">
        <div>
          <p className="text-sm text-slate-400">{title}</p>
          <p className="mt-2 text-2xl font-bold text-white">
            {format(total)}
          </p>
        </div>

        <div className="rounded-xl bg-emerald-400/10 p-3">
          <Icon size={21} className="text-emerald-400" />
        </div>
      </div>

      <div className="mt-5 grid grid-cols-2 gap-3 border-t border-white/[0.07] pt-4">
        <div>
          <p className="text-xs text-slate-500">Available</p>
          <p className="mt-1 text-sm font-semibold text-emerald-400">
            {format(available)}
          </p>
        </div>

        <div>
          <p className="text-xs text-slate-500">Reserved</p>
          <p className="mt-1 text-sm font-semibold text-amber-400">
            {format(reserved)}
          </p>
        </div>
      </div>
    </div>
  )
}

function StatCard({ label, value, icon: Icon }) {
  return (
    <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
      <div className="flex items-center justify-between">
        <p className="text-sm text-slate-400">{label}</p>
        <Icon size={18} className="text-emerald-400" />
      </div>
      <p className="mt-3 text-xl font-bold text-white">{value}</p>
    </div>
  )
}

export default function Wallet() {
  const [wallet, setWallet] = useState(null)
  const [entries, setEntries] = useState([])
  const [reconciliation, setReconciliation] = useState(null)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [reconciling, setReconciling] = useState(false)
  const [error, setError] = useState('')
  const [ledgerFilter, setLedgerFilter] = useState('ALL')

  const loadWallet = useCallback(async (showRefresh = false) => {
    try {
      if (showRefresh) setRefreshing(true)
      else setLoading(true)

      setError('')

      const [walletData, ledgerData] = await Promise.all([
        getWallet(),
        getWalletLedger(),
      ])

      setWallet(walletData.wallet)
      setEntries(ledgerData.entries ?? [])
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Unable to load wallet information. Please try again.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadWallet()
  }, [loadWallet])

  const handleReconcile = async () => {
    try {
      setReconciling(true)
      setError('')

      const result = await reconcileWallet()
      setReconciliation(result)
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Unable to reconcile wallet balances.',
      )
    } finally {
      setReconciling(false)
    }
  }

  const filteredEntries = entries.filter((entry) => {
    if (ledgerFilter === 'ALL') return true
    if (ledgerFilter === 'INR') return entry.assetCode === 'INR'
    if (ledgerFilter === 'CHIX') return entry.assetCode === 'CHIX'
    return entry.direction === ledgerFilter
  })

  if (loading) {
    return (
      <div className="flex min-h-80 items-center justify-center">
        <p className="text-sm text-slate-400">Loading wallet...</p>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
            NECTAR Exchange
          </p>
          <h1 className="mt-2 text-3xl font-bold text-white">Wallet</h1>
          <p className="mt-2 text-sm text-slate-400">
            Manage your virtual INR and CHIX balances.
          </p>
        </div>

        <button
          onClick={() => loadWallet(true)}
          disabled={refreshing}
          className="flex items-center gap-2 rounded-xl border border-white/10 bg-[#101827] px-4 py-2.5 text-sm text-slate-300 transition hover:border-emerald-400/40 hover:text-white disabled:opacity-50"
        >
          <RefreshCw size={16} className={refreshing ? 'animate-spin' : ''} />
          Refresh
        </button>
      </div>

      {error && (
        <div className="rounded-xl border border-red-400/20 bg-red-400/10 p-4 text-sm text-red-300">
          {error}
          <button
            onClick={() => loadWallet()}
            className="ml-3 font-semibold underline"
          >
            Retry
          </button>
        </div>
      )}

      {wallet && (
        <>
          <div className="grid gap-4 md:grid-cols-2">
            <BalanceCard
              title="INR Balance"
              available={wallet.availableINR}
              reserved={wallet.reservedINR}
              total={wallet.totalINR}
              asset="INR"
              icon={IndianRupee}
            />

            <BalanceCard
              title="CHIX Balance"
              available={wallet.availableCHIX}
              reserved={wallet.reservedCHIX}
              total={wallet.totalCHIX}
              asset="CHIX"
              icon={Coins}
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <StatCard
              label="Wallet Version"
              value={wallet.version}
              icon={WalletIcon}
            />

            <StatCard
              label="Ledger Entries Loaded"
              value={entries.length}
              icon={Activity}
            />
          </div>
        </>
      )}

      <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h2 className="text-lg font-semibold text-white">
              Wallet Reconciliation
            </h2>
            <p className="mt-1 text-sm text-slate-400">
              Verify wallet balances against ledger records.
            </p>
          </div>

          <button
            onClick={handleReconcile}
            disabled={reconciling}
            className="flex items-center gap-2 rounded-xl bg-emerald-500 px-4 py-2.5 text-sm font-semibold text-slate-950 transition hover:bg-emerald-400 disabled:opacity-50"
          >
            <ShieldCheck size={16} />
            {reconciling ? 'Checking...' : 'Reconcile Wallet'}
          </button>
        </div>

        {reconciliation && (
          <div className="mt-5 space-y-4">
            <div
              className={`flex items-center gap-3 rounded-xl border p-4 ${
                reconciliation.isBalanced
                  ? 'border-emerald-400/20 bg-emerald-400/10'
                  : 'border-red-400/20 bg-red-400/10'
              }`}
            >
              {reconciliation.isBalanced ? (
                <ShieldCheck className="text-emerald-400" size={22} />
              ) : (
                <ShieldAlert className="text-red-400" size={22} />
              )}

              <div>
                <p
                  className={`font-semibold ${
                    reconciliation.isBalanced
                      ? 'text-emerald-400'
                      : 'text-red-400'
                  }`}
                >
                  {reconciliation.isBalanced
                    ? 'Wallet is balanced'
                    : 'Balance mismatch detected'}
                </p>
                <p className="mt-1 text-xs text-slate-400">
                  Wallet totals compared with ledger net totals.
                </p>
              </div>
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="rounded-xl bg-[#0b1220] p-4">
                <p className="text-sm font-semibold text-white">INR</p>
                <p className="mt-3 text-xs text-slate-500">Wallet total</p>
                <p className="mt-1 text-sm text-white">
                  {inr(reconciliation.walletINRTotal)}
                </p>
                <p className="mt-3 text-xs text-slate-500">Ledger net total</p>
                <p className="mt-1 text-sm text-white">
                  {inr(reconciliation.ledgerINRTotal)}
                </p>
              </div>

              <div className="rounded-xl bg-[#0b1220] p-4">
                <p className="text-sm font-semibold text-white">CHIX</p>
                <p className="mt-3 text-xs text-slate-500">Wallet total</p>
                <p className="mt-1 text-sm text-white">
                  {chix(reconciliation.walletCHIXTotal)}
                </p>
                <p className="mt-3 text-xs text-slate-500">Ledger net total</p>
                <p className="mt-1 text-sm text-white">
                  {chix(reconciliation.ledgerCHIXTotal)}
                </p>
              </div>
            </div>
          </div>
        )}
      </section>

      <section className="overflow-hidden rounded-2xl border border-white/[0.07] bg-[#101827]">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-white/[0.07] p-5">
          <div>
            <h2 className="text-lg font-semibold text-white">
              Transaction Ledger
            </h2>
            <p className="mt-1 text-sm text-slate-400">
              Your latest {entries.length} ledger entries (maximum 100).
            </p>
          </div>

          <select
            value={ledgerFilter}
            onChange={(event) => setLedgerFilter(event.target.value)}
            className="rounded-xl border border-white/10 bg-[#0b1220] px-3 py-2 text-sm text-slate-300 outline-none focus:border-emerald-400"
          >
            <option value="ALL">All entries</option>
            <option value="INR">INR only</option>
            <option value="CHIX">CHIX only</option>
            <option value="CREDIT">Credits</option>
            <option value="DEBIT">Debits</option>
          </select>
        </div>

        {filteredEntries.length === 0 ? (
          <div className="flex flex-col items-center justify-center px-5 py-14 text-center">
            <Clock size={30} className="text-slate-600" />
            <p className="mt-3 font-medium text-white">
              No ledger entries found
            </p>
            <p className="mt-1 text-sm text-slate-500">
              Transactions will appear here when your wallet is updated.
            </p>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[850px] text-left text-sm">
              <thead className="bg-[#0b1220] text-xs uppercase tracking-wider text-slate-500">
                <tr>
                  <th className="px-5 py-4 font-medium">Transaction</th>
                  <th className="px-5 py-4 font-medium">Asset</th>
                  <th className="px-5 py-4 font-medium">Direction</th>
                  <th className="px-5 py-4 font-medium">Amount</th>
                  <th className="px-5 py-4 font-medium">Reference</th>
                  <th className="px-5 py-4 font-medium">Date</th>
                </tr>
              </thead>

              <tbody className="divide-y divide-white/[0.05]">
                {filteredEntries.map((entry) => {
                  const isCredit = entry.direction === 'CREDIT'
                  const format = entry.assetCode === 'INR' ? inr : chix

                  return (
                    <tr key={entry.id} className="transition hover:bg-white/[0.02]">
                      <td className="px-5 py-4">
                        <p className="font-medium text-white">
                          #{entry.id}
                        </p>
                        <p className="mt-1 text-xs text-slate-500">
                          {entry.referenceType}
                        </p>
                      </td>

                      <td className="px-5 py-4 font-medium text-slate-300">
                        {entry.assetCode}
                      </td>

                      <td className="px-5 py-4">
                        <span
                          className={`inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-semibold ${
                            isCredit
                              ? 'bg-emerald-400/10 text-emerald-400'
                              : 'bg-red-400/10 text-red-400'
                          }`}
                        >
                          {isCredit ? (
                            <ArrowDownLeft size={13} />
                          ) : (
                            <ArrowUpRight size={13} />
                          )}
                          {entry.direction}
                        </span>
                      </td>

                      <td
                        className={`px-5 py-4 font-semibold ${
                          isCredit ? 'text-emerald-400' : 'text-red-400'
                        }`}
                      >
                        {isCredit ? '+' : '-'}{format(entry.amount)}
                      </td>

                      <td className="px-5 py-4 text-slate-400">
                        <p>{entry.referenceType}</p>
                        <p className="mt-1 max-w-40 truncate text-xs text-slate-600">
                          {entry.referenceId || '—'}
                        </p>
                      </td>

                      <td className="px-5 py-4 text-slate-400">
                        {dateTime(entry.createdAt)}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}
