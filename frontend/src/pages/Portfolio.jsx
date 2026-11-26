
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Wallet,
  Coins,
  IndianRupee,
  RefreshCw,
  PieChart as PieChartIcon,
  TrendingUp,
  Lock,
  CircleDollarSign,
} from 'lucide-react'
import {
  Cell,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
} from 'recharts'

import { getTradingPortfolio } from '../services/trading'

const inr = (value) =>
  `₹${Number(value ?? 0).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`

const chix = (value) =>
  `${Number(value ?? 0).toLocaleString('en-IN', {
    maximumFractionDigits: 8,
  })} CHIX`

function StatCard({ title, value, subtitle, icon: Icon, accent }) {
  return (
    <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 transition hover:border-white/[0.14]">
      <div className="flex items-center justify-between">
        <p className="text-sm text-slate-400">{title}</p>
        <div className={`rounded-xl p-2.5 ${accent}`}>
          <Icon size={19} />
        </div>
      </div>

      <h3 className="mt-5 break-words text-2xl font-bold tracking-tight text-white">
        {value}
      </h3>

      <p className="mt-2 text-xs text-slate-500">{subtitle}</p>
    </div>
  )
}

function AssetRow({ name, symbol, quantity, value, percentage, icon: Icon }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-4 py-4">
      <div className="flex items-center gap-3">
        <div className="rounded-xl bg-emerald-400/10 p-3">
          <Icon size={20} className="text-emerald-400" />
        </div>

        <div>
          <p className="font-semibold text-white">{name}</p>
          <p className="mt-1 text-xs text-slate-500">{symbol}</p>
        </div>
      </div>

      <div className="text-right">
        <p className="font-semibold text-white">{value}</p>
        <p className="mt-1 text-xs text-slate-500">
          {quantity} · {percentage.toFixed(2)}%
        </p>
      </div>
    </div>
  )
}

export default function Portfolio() {
  const [portfolio, setPortfolio] = useState(null)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadPortfolio = useCallback(async (showRefresh = false) => {
    try {
      if (showRefresh) setRefreshing(true)
      else setLoading(true)

      setError('')

      const response = await getTradingPortfolio()
      setPortfolio(response.portfolio)
    } catch (err) {
      setError(
        err.response?.data?.message ||
          'Unable to load portfolio information. Please try again.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadPortfolio()
  }, [loadPortfolio])

  const allocation = useMemo(() => {
    if (!portfolio) return []

    const inrValue = Math.max(0, Number(portfolio.totalINR ?? 0))
    const chixValue = Math.max(0, Number(portfolio.chixValueINR ?? 0))

    return [
      { name: 'INR', value: inrValue },
      { name: 'CHIX', value: chixValue },
    ].filter((asset) => asset.value > 0)
  }, [portfolio])

  const totalValue = Number(portfolio?.totalPortfolioValueINR ?? 0)

  const inrPercentage =
    totalValue > 0
      ? (Number(portfolio?.totalINR ?? 0) / totalValue) * 100
      : 0

  const chixPercentage =
    totalValue > 0
      ? (Number(portfolio?.chixValueINR ?? 0) / totalValue) * 100
      : 0

  if (loading) {
    return (
      <div className="flex min-h-[60vh] items-center justify-center">
        <div className="text-center">
          <div className="mx-auto h-10 w-10 animate-spin rounded-full border-2 border-slate-700 border-t-emerald-400" />
          <p className="mt-4 text-sm text-slate-400">
            Loading portfolio...
          </p>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-8">
      {/* Header */}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
            NECTAR Exchange
          </p>

          <h1 className="mt-2 text-3xl font-bold tracking-tight text-white">
            Portfolio
          </h1>

          <p className="mt-2 text-sm text-slate-500">
            View your virtual INR and CHIX asset holdings.
          </p>
        </div>

        <button
          onClick={() => loadPortfolio(true)}
          disabled={refreshing}
          className="flex items-center gap-2 rounded-xl border border-white/10 bg-[#101827] px-4 py-2.5 text-sm text-slate-300 transition hover:border-emerald-400/40 hover:text-white disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={refreshing ? 'animate-spin' : ''}
          />
          Refresh
        </button>
      </div>

      {/* Error */}
      {error && (
        <div className="rounded-xl border border-red-400/20 bg-red-400/10 p-4 text-sm text-red-300">
          {error}
          <button
            onClick={() => loadPortfolio()}
            className="ml-3 font-semibold underline"
          >
            Retry
          </button>
        </div>
      )}

      {portfolio && (
        <>
          {/* Main portfolio value */}
          <section className="overflow-hidden rounded-2xl border border-emerald-400/15 bg-gradient-to-br from-[#12312e] via-[#11232b] to-[#101827] p-6 sm:p-8">
            <div className="flex flex-wrap items-center justify-between gap-5">
              <div>
                <div className="flex items-center gap-2 text-sm text-slate-300">
                  <Wallet size={18} className="text-emerald-400" />
                  Total Portfolio Value
                </div>

                <h2 className="mt-4 break-words text-4xl font-bold tracking-tight text-white sm:text-5xl">
                  {inr(portfolio.totalPortfolioValueINR)}
                </h2>

                <p className="mt-3 text-sm text-slate-400">
                  Combined value of your INR and CHIX holdings
                </p>
              </div>

              <div className="rounded-2xl border border-white/10 bg-black/10 p-5">
                <TrendingUp size={30} className="text-emerald-400" />
                <p className="mt-3 text-xs text-slate-400">
                  Current CHIX Price
                </p>
                <p className="mt-1 text-xl font-bold text-white">
                  {inr(portfolio.chixPriceINR)}
                </p>
              </div>
            </div>
          </section>

          {/* Summary cards */}
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard
              title="Total INR"
              value={inr(portfolio.totalINR)}
              subtitle="Available + reserved INR"
              icon={IndianRupee}
              accent="bg-blue-400/10 text-blue-400"
            />

            <StatCard
              title="Total CHIX"
              value={chix(portfolio.totalCHIX)}
              subtitle="Available + reserved CHIX"
              icon={Coins}
              accent="bg-emerald-400/10 text-emerald-400"
            />

            <StatCard
              title="CHIX Valuation"
              value={inr(portfolio.chixValueINR)}
              subtitle="CHIX holdings valued in INR"
              icon={CircleDollarSign}
              accent="bg-purple-400/10 text-purple-400"
            />

            <StatCard
              title="Reserved Assets"
              value={inr(portfolio.reservedINR)}
              subtitle={`${chix(portfolio.reservedCHIX)} reserved`}
              icon={Lock}
              accent="bg-amber-400/10 text-amber-400"
            />
          </div>

          {/* Asset allocation and balances */}
          <div className="grid gap-5 xl:grid-cols-2">
            {/* Allocation */}
            <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6">
              <div className="flex items-center gap-3">
                <PieChartIcon size={20} className="text-emerald-400" />
                <div>
                  <h2 className="font-semibold text-white">
                    Asset Allocation
                  </h2>
                  <p className="mt-1 text-xs text-slate-500">
                    Distribution by current INR value
                  </p>
                </div>
              </div>

              {allocation.length > 0 ? (
                <>
                  <div className="mt-5 h-64">
                    <ResponsiveContainer width="100%" height="100%">
                      <PieChart>
                        <Pie
                          data={allocation}
                          dataKey="value"
                          nameKey="name"
                          cx="50%"
                          cy="50%"
                          innerRadius={65}
                          outerRadius={95}
                          paddingAngle={4}
                          stroke="none"
                        >
                          {allocation.map((entry) => (
                            <Cell
                              key={entry.name}
                              fill={
                                entry.name === 'INR'
                                  ? '#34d399'
                                  : '#818cf8'
                              }
                            />
                          ))}
                        </Pie>

                        <Tooltip
                          formatter={(value, name) => [
                            inr(value),
                            name,
                          ]}
                          contentStyle={{
                            background: '#101827',
                            border: '1px solid #334155',
                            borderRadius: '12px',
                            color: '#fff',
                          }}
                        />
                      </PieChart>
                    </ResponsiveContainer>
                  </div>

                  <div className="space-y-4">
                    <div className="flex items-center justify-between">
                      <div className="flex items-center gap-2">
                        <span className="h-3 w-3 rounded-full bg-emerald-400" />
                        <span className="text-sm text-slate-300">INR</span>
                      </div>
                      <span className="text-sm font-semibold text-white">
                        {inrPercentage.toFixed(2)}%
                      </span>
                    </div>

                    <div className="flex items-center justify-between">
                      <div className="flex items-center gap-2">
                        <span className="h-3 w-3 rounded-full bg-indigo-400" />
                        <span className="text-sm text-slate-300">CHIX</span>
                      </div>
                      <span className="text-sm font-semibold text-white">
                        {chixPercentage.toFixed(2)}%
                      </span>
                    </div>
                  </div>
                </>
              ) : (
                <div className="flex h-64 items-center justify-center text-center text-sm text-slate-500">
                  No asset allocation data available.
                </div>
              )}
            </section>

            {/* Asset details */}
            <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6">
              <h2 className="font-semibold text-white">
                Asset Holdings
              </h2>
              <p className="mt-1 text-xs text-slate-500">
                Detailed breakdown of your assets
              </p>

              <div className="mt-4 divide-y divide-white/[0.07]">
                <AssetRow
                  name="Indian Rupee"
                  symbol="INR"
                  quantity={inr(portfolio.totalINR)}
                  value={inr(portfolio.totalINR)}
                  percentage={inrPercentage}
                  icon={IndianRupee}
                />

                <AssetRow
                  name="CHIX Token"
                  symbol="CHIX"
                  quantity={chix(portfolio.totalCHIX)}
                  value={inr(portfolio.chixValueINR)}
                  percentage={chixPercentage}
                  icon={Coins}
                />
              </div>

              <div className="mt-5 rounded-xl border border-white/[0.07] bg-[#0b1220] p-4">
                <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                  Valuation Formula
                </p>

                <p className="mt-3 text-sm leading-6 text-slate-300">
                  Total INR + (Total CHIX × Current CHIX Price)
                </p>

                <p className="mt-2 text-lg font-bold text-emerald-400">
                  {inr(portfolio.totalPortfolioValueINR)}
                </p>
              </div>
            </section>
          </div>

          {/* Available and reserved balances */}
          <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6">
            <h2 className="font-semibold text-white">
              Balance Breakdown
            </h2>

            <p className="mt-1 text-xs text-slate-500">
              Available and reserved balances for each asset
            </p>

            <div className="mt-5 grid gap-4 sm:grid-cols-2">
              <div className="rounded-xl bg-[#0b1220] p-5">
                <div className="flex items-center gap-2">
                  <IndianRupee size={18} className="text-emerald-400" />
                  <p className="font-semibold text-white">INR Balance</p>
                </div>

                <div className="mt-5 flex justify-between gap-3 text-sm">
                  <span className="text-slate-400">Available</span>
                  <span className="font-semibold text-emerald-400">
                    {inr(portfolio.availableINR)}
                  </span>
                </div>

                <div className="mt-3 flex justify-between gap-3 text-sm">
                  <span className="text-slate-400">Reserved</span>
                  <span className="font-semibold text-amber-400">
                    {inr(portfolio.reservedINR)}
                  </span>
                </div>

                <div className="mt-4 border-t border-white/[0.07] pt-4">
                  <div className="flex justify-between gap-3 text-sm">
                    <span className="text-slate-300">Total INR</span>
                    <span className="font-bold text-white">
                      {inr(portfolio.totalINR)}
                    </span>
                  </div>
                </div>
              </div>

              <div className="rounded-xl bg-[#0b1220] p-5">
                <div className="flex items-center gap-2">
                  <Coins size={18} className="text-emerald-400" />
                  <p className="font-semibold text-white">CHIX Balance</p>
                </div>

                <div className="mt-5 flex justify-between gap-3 text-sm">
                  <span className="text-slate-400">Available</span>
                  <span className="font-semibold text-emerald-400">
                    {chix(portfolio.availableCHIX)}
                  </span>
                </div>

                <div className="mt-3 flex justify-between gap-3 text-sm">
                  <span className="text-slate-400">Reserved</span>
                  <span className="font-semibold text-amber-400">
                    {chix(portfolio.reservedCHIX)}
                  </span>
                </div>

                <div className="mt-4 border-t border-white/[0.07] pt-4">
                  <div className="flex justify-between gap-3 text-sm">
                    <span className="text-slate-300">Total CHIX</span>
                    <span className="font-bold text-white">
                      {chix(portfolio.totalCHIX)}
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </section>

          <p className="text-center text-xs text-slate-600">
            Portfolio values are calculated using the latest recorded CHIX
            execution price. Historical profit and loss are not currently
            provided by the portfolio API.
          </p>
        </>
      )}
    </div>
  )
}
