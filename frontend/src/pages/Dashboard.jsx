
import { useCallback, useEffect, useRef, useState } from 'react'
import {
  Activity,
  ArrowDownRight,
  ArrowUpRight,
  BarChart3,
  Coins,
  RefreshCw,
  Wallet,
} from 'lucide-react'
import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'

import {
  getMarketTicker,
  getPortfolio,
  getRecentTrades,
} from '../services/dashboard'

const currency = (value) =>
  new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    maximumFractionDigits: 2,
  }).format(Number(value ?? 0))

const number = (value) =>
  new Intl.NumberFormat('en-IN', {
    maximumFractionDigits: 4,
  }).format(Number(value ?? 0))

function StatCard({ title, value, subtitle, icon: Icon, accent }) {
  return (
    <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 transition hover:border-white/[0.14]">
      <div className="flex items-center justify-between">
        <p className="text-sm text-slate-400">{title}</p>
        <div className={`rounded-xl p-2.5 ${accent}`}>
          <Icon size={19} />
        </div>
      </div>

      <h3 className="mt-5 text-2xl font-bold tracking-tight text-white">
        {value}
      </h3>

      <p className="mt-2 text-xs text-slate-500">{subtitle}</p>
    </div>
  )
}

function SectionHeader({ title, subtitle }) {
  return (
    <div>
      <h2 className="text-base font-semibold text-white">{title}</h2>
      <p className="mt-1 text-xs text-slate-500">{subtitle}</p>
    </div>
  )
}

function Dashboard() {
  const [ticker, setTicker] = useState(null)
  const [portfolio, setPortfolio] = useState(null)
  const [trades, setTrades] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [lastUpdated, setLastUpdated] = useState(null)
  const requestInFlight = useRef(false)
  const hasLoadedData = useRef(false)

  const loadDashboard = useCallback(async ({ silent = false } = {}) => {
    if (requestInFlight.current) return
    requestInFlight.current = true
    if (!silent) setError('')

    try {
      const [tickerResponse, portfolioResponse, tradesResponse] =
        await Promise.all([
          getMarketTicker(),
          getPortfolio(),
          getRecentTrades(),
        ])

      setTicker(tickerResponse.ticker)
      setPortfolio(portfolioResponse.portfolio)
      setTrades(tradesResponse.trades ?? [])
      setLastUpdated(new Date())
      hasLoadedData.current = true
      setError('')
    } catch (err) {
      // Keep the last successful data visible during a temporary polling failure.
      if (!hasLoadedData.current) {
        setError(
          err.response?.data?.message ||
            'Unable to load dashboard data. Check your backend connection.',
        )
      } else {
        setError('Live update temporarily unavailable. Retrying automatically...')
      }
    } finally {
      requestInFlight.current = false
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadDashboard()

    const poll = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        loadDashboard({ silent: true })
      }
    }, 5000)

    const refreshWhenVisible = () => {
      if (document.visibilityState === 'visible') {
        loadDashboard({ silent: true })
      }
    }

    document.addEventListener('visibilitychange', refreshWhenVisible)
    return () => {
      window.clearInterval(poll)
      document.removeEventListener('visibilitychange', refreshWhenVisible)
    }
  }, [loadDashboard])

  // Plot only genuine executions, in chronological order.
  // Seconds are included so multiple trades in the same minute remain distinguishable.
  const chartData = [...trades]
    .sort(
      (a, b) =>
        new Date(a.executedAt).getTime() - new Date(b.executedAt).getTime(),
    )
    .map((trade) => ({
      time: new Date(trade.executedAt).toLocaleTimeString('en-IN', {
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
      }),
      price: Number(trade.executionPrice),
    }))
    .filter((point) => Number.isFinite(point.price))

  // Keep the Y-axis centered around the actual thousand-level market prices.
  // This makes small genuine price changes visible without inventing data.
  const chartPrices = chartData.map((point) => point.price)
  const minPrice = chartPrices.length ? Math.min(...chartPrices) : 0
  const maxPrice = chartPrices.length ? Math.max(...chartPrices) : 0
  const priceRange = maxPrice - minPrice
  const chartPadding = Math.max(priceRange * 0.15, maxPrice * 0.0005, 1)
  const priceDomain = [
    Math.max(0, minPrice - chartPadding),
    maxPrice + chartPadding,
  ]

  if (loading) {
    return (
      <div className="flex min-h-[60vh] items-center justify-center">
        <div className="text-center">
          <div className="mx-auto h-10 w-10 animate-spin rounded-full border-2 border-slate-700 border-t-emerald-400" />
          <p className="mt-4 text-sm text-slate-400">
            Loading exchange data...
          </p>
        </div>
      </div>
    )
  }

  if (error && !ticker && !portfolio) {
    return (
      <div className="rounded-2xl border border-red-400/20 bg-red-400/[0.05] p-6">
        <p className="font-semibold text-red-400">Dashboard unavailable</p>
        <p className="mt-2 text-sm text-slate-400">{error}</p>
        <button
          onClick={loadDashboard}
          className="mt-5 flex items-center gap-2 rounded-xl bg-emerald-400 px-4 py-2.5 text-sm font-semibold text-[#07130f]"
        >
          <RefreshCw size={16} />
          Retry
        </button>
      </div>
    )
  }

  return (
    <div className="space-y-8">
      {/* Page heading */}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
            Market overview
          </p>
          <h1 className="mt-2 text-3xl font-bold tracking-tight text-white">
            Dashboard
          </h1>
          <p className="mt-2 text-sm text-slate-500">
            Monitor your CHIX market and exchange portfolio.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <div className="flex items-center gap-2 rounded-xl border border-emerald-400/15 bg-emerald-400/[0.06] px-3 py-2 text-xs text-emerald-300">
            <span className="h-2 w-2 animate-pulse rounded-full bg-emerald-400" />
            LIVE · Auto-refresh 5s
            {lastUpdated && (
              <span className="text-slate-400">
                · Updated {lastUpdated.toLocaleTimeString('en-IN')}
              </span>
            )}
          </div>
          <button
            onClick={() => loadDashboard()}
            className="flex items-center gap-2 rounded-xl border border-white/10 px-4 py-2.5 text-sm text-slate-300 transition hover:bg-white/[0.05]"
          >
            <RefreshCw size={16} />
            Refresh now
          </button>
        </div>
      </div>

      {error && (
        <p className="text-xs text-amber-300">{error}</p>
      )}

      {/* Market price */}
      <div className="rounded-2xl border border-emerald-400/15 bg-gradient-to-br from-[#12312e] via-[#11232b] to-[#101827] p-6 sm:p-8">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <div className="flex items-center gap-2 text-sm text-slate-300">
              <Coins size={17} className="text-emerald-400" />
              CHIX / INR
              <span className="rounded-md bg-emerald-400/10 px-2 py-1 text-[10px] font-semibold text-emerald-400">
                MARKET
              </span>
            </div>

            <h2 className="mt-4 text-4xl font-bold tracking-tight text-white sm:text-5xl">
              {currency(ticker?.lastPrice)}
            </h2>

            <p className="mt-3 text-xs text-slate-400">
              Latest recorded execution price or backend default price
            </p>
          </div>

          <div className="rounded-2xl border border-white/10 bg-black/10 p-4">
            <Activity size={25} className="text-emerald-400" />
            <p className="mt-3 text-xs text-slate-400">24-hour trades</p>
            <p className="mt-1 text-2xl font-bold text-white">
              {number(ticker?.tradeCount24h)}
            </p>
          </div>
        </div>
      </div>

      {/* Statistics */}
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard
          title="24H High"
          value={currency(ticker?.high24h)}
          subtitle="Highest execution price in 24 hours"
          icon={ArrowUpRight}
          accent="bg-emerald-400/10 text-emerald-400"
        />

        <StatCard
          title="24H Low"
          value={currency(ticker?.low24h)}
          subtitle="Lowest execution price in 24 hours"
          icon={ArrowDownRight}
          accent="bg-red-400/10 text-red-400"
        />

        <StatCard
          title="Trading Volume"
          value={`${number(ticker?.volume24h)} CHIX`}
          subtitle="Executed quantity in 24 hours"
          icon={BarChart3}
          accent="bg-blue-400/10 text-blue-400"
        />

        <StatCard
          title="Total Portfolio"
          value={currency(portfolio?.totalPortfolioValueINR)}
          subtitle="INR and CHIX holdings combined"
          icon={Wallet}
          accent="bg-purple-400/10 text-purple-400"
        />
      </div>

      {/* Chart and portfolio */}
      <div className="grid gap-5 xl:grid-cols-3">
        <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6 xl:col-span-2">
          <SectionHeader
            title="Market activity"
            subtitle="CHIX execution prices from recorded trades"
          />

          {chartData.length > 0 ? (
            <div className="mt-6 h-72 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <AreaChart data={chartData}>
                  <defs>
                    <linearGradient
                      id="priceGradient"
                      x1="0"
                      y1="0"
                      x2="0"
                      y2="1"
                    >
                      <stop
                        offset="0%"
                        stopColor="#34d399"
                        stopOpacity={0.3}
                      />
                      <stop
                        offset="100%"
                        stopColor="#34d399"
                        stopOpacity={0}
                      />
                    </linearGradient>
                  </defs>

                  <CartesianGrid
                    stroke="#ffffff"
                    strokeOpacity={0.06}
                    vertical={false}
                  />

                  <XAxis
                    dataKey="time"
                    minTickGap={28}
                    tick={{ fill: '#64748b', fontSize: 11 }}
                    axisLine={false}
                    tickLine={false}
                  />

                  <YAxis
                    domain={priceDomain}
                    tickFormatter={(value) =>
                      `₹${Number(value).toLocaleString('en-IN', {
                        maximumFractionDigits: 0,
                      })}`
                    }
                    tick={{ fill: '#64748b', fontSize: 11 }}
                    axisLine={false}
                    tickLine={false}
                    width={82}
                    allowDataOverflow
                  />

                  <Tooltip
                    contentStyle={{
                      background: '#101827',
                      border: '1px solid #334155',
                      borderRadius: '12px',
                      color: '#fff',
                    }}
                    formatter={(value) => [currency(value), 'Price']}
                  />

                  <Area
                    type="monotone"
                    dataKey="price"
                    stroke="#34d399"
                    strokeWidth={2}
                    fill="url(#priceGradient)"
                    dot={false}
                    activeDot={{ r: 5, strokeWidth: 0 }}
                    isAnimationActive={false}
                  />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          ) : (
            <div className="mt-6 flex h-72 flex-col items-center justify-center rounded-xl border border-dashed border-white/10 text-center">
              <BarChart3 size={32} className="text-slate-600" />
              <p className="mt-4 text-sm font-medium text-slate-300">
                No recorded trades yet
              </p>
              <p className="mt-2 max-w-xs text-xs leading-5 text-slate-500">
                Market activity will appear here after orders are matched and
                trades are executed.
              </p>
            </div>
          )}
        </section>

        <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6">
          <SectionHeader
            title="Your portfolio"
            subtitle="Current wallet balances"
          />

          <div className="mt-6 rounded-xl bg-[#0b1220] p-4">
            <p className="text-xs text-slate-500">Total portfolio value</p>
            <p className="mt-2 text-2xl font-bold text-white">
              {currency(portfolio?.totalPortfolioValueINR)}
            </p>
          </div>

          <div className="mt-5 space-y-5">
            <div className="flex items-center justify-between gap-3">
              <div>
                <p className="text-sm font-medium text-white">Indian Rupee</p>
                <p className="mt-1 text-xs text-slate-500">INR balance</p>
              </div>
              <div className="text-right">
                <p className="text-sm font-semibold text-white">
                  {currency(portfolio?.totalINR)}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Available: {currency(portfolio?.availableINR)}
                </p>
              </div>
            </div>

            <div className="h-px bg-white/[0.07]" />

            <div className="flex items-center justify-between gap-3">
              <div>
                <p className="text-sm font-medium text-white">CHIX Token</p>
                <p className="mt-1 text-xs text-slate-500">Digital asset</p>
              </div>
              <div className="text-right">
                <p className="text-sm font-semibold text-white">
                  {number(portfolio?.totalCHIX)} CHIX
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Available: {number(portfolio?.availableCHIX)}
                </p>
              </div>
            </div>
          </div>

          <div className="mt-6 rounded-xl border border-white/[0.07] p-4">
            <p className="text-xs text-slate-500">Reserved in open orders</p>
            <div className="mt-3 flex justify-between text-sm">
              <span className="text-slate-400">INR</span>
              <span className="font-medium text-white">
                {currency(portfolio?.reservedINR)}
              </span>
            </div>
            <div className="mt-2 flex justify-between text-sm">
              <span className="text-slate-400">CHIX</span>
              <span className="font-medium text-white">
                {number(portfolio?.reservedCHIX)}
              </span>
            </div>
          </div>
        </section>
      </div>

      {/* Recent trades */}
      <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5 sm:p-6">
        <SectionHeader
          title="Recent market trades"
          subtitle="Latest executed CHIX/INR transactions"
        />

        {trades.length > 0 ? (
          <div className="mt-5 overflow-x-auto">
            <table className="w-full min-w-[500px] text-left text-sm">
              <thead>
                <tr className="border-b border-white/[0.07] text-xs text-slate-500">
                  <th className="pb-3 font-medium">Trade ID</th>
                  <th className="pb-3 font-medium">Execution price</th>
                  <th className="pb-3 font-medium">Quantity</th>
                  <th className="pb-3 text-right font-medium">Executed at</th>
                </tr>
              </thead>

              <tbody>
                {trades.slice(0, 8).map((trade) => (
                  <tr
                    key={trade.id}
                    className="border-b border-white/[0.04] last:border-0"
                  >
                    <td className="py-4 text-slate-400">#{trade.id}</td>
                    <td className="py-4 font-medium text-emerald-400">
                      {currency(trade.executionPrice)}
                    </td>
                    <td className="py-4 text-white">
                      {number(trade.quantity)} CHIX
                    </td>
                    <td className="py-4 text-right text-slate-400">
                      {new Date(trade.executedAt).toLocaleString('en-IN')}
                    </td>
                  </tr>
                ))}a
              </tbody>
            </table>
          </div>
        ) : (
          <div className="mt-5 rounded-xl border border-dashed border-white/10 p-8 text-center">
            <p className="text-sm text-slate-400">No market trades recorded.</p>
          </div>
        )}
      </section>
    </div>
  )
}

export default Dashboard
