import OrderForm from '../components/OrderForm'
import OrderManagement from '../components/OrderManagement'
import { useCallback, useEffect, useRef, useState } from 'react'
import {
  ArrowDownRight,
  ArrowUpRight,
  RefreshCw,
  TrendingUp,
  Wallet,
} from 'lucide-react'

import {
  getOrderBook,
  getRecentMarketTrades,
  getTradingTicker,
  getTradingPortfolio,
} from '../services/trading'

const currency = (value) =>
  `₹${Number(value ?? 0).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`

const quantity = (value) =>
  Number(value ?? 0).toLocaleString('en-IN', {
    maximumFractionDigits: 6,
  })

function MetricCard({ label, value, icon: Icon }) {
  return (
    <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
      <div className="flex items-center justify-between">
        <p className="text-sm text-slate-400">{label}</p>
        <Icon size={18} className="text-emerald-400" />
      </div>
      <p className="mt-3 text-2xl font-bold text-white">{value}</p>
    </div>
  )
}

export default function Trading() {
  const [ticker, setTicker] = useState(null)
  const [orderBook, setOrderBook] = useState({ bids: [], asks: [] })
  const [trades, setTrades] = useState([])
  const [portfolio, setPortfolio] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [ordersRefreshKey, setOrdersRefreshKey] = useState(0)
  const [lastUpdated, setLastUpdated] = useState(null)
  const requestInFlight = useRef(false)
  const hasLoadedData = useRef(false)

  const loadMarketData = useCallback(async ({ silent = false } = {}) => {
    if (requestInFlight.current) return
    requestInFlight.current = true
    if (!silent) setError('')

    try {
      const [tickerData, bookData, tradeData, portfolioData] =
        await Promise.all([
          getTradingTicker(),
          getOrderBook(),
          getRecentMarketTrades(),
          getTradingPortfolio(),
        ])

      setTicker(tickerData.ticker)
      setOrderBook(bookData.orderBook)
      setTrades(tradeData.trades ?? [])
      setPortfolio(portfolioData.portfolio)
      setLastUpdated(new Date())
      hasLoadedData.current = true
      setError('')
    } catch (err) {
      if (!hasLoadedData.current) {
        setError(
          err.response?.data?.message ||
          'Unable to load trading data. Please try again.',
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
    loadMarketData()

    const poll = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        loadMarketData({ silent: true })
      }
    }, 5000)

    const refreshWhenVisible = () => {
      if (document.visibilityState === 'visible') {
        loadMarketData({ silent: true })
      }
    }

    document.addEventListener('visibilitychange', refreshWhenVisible)
    return () => {
      window.clearInterval(poll)
      document.removeEventListener('visibilitychange', refreshWhenVisible)
    }
  }, [loadMarketData])

  if (loading) {
    return (
      <div className="flex min-h-80 items-center justify-center">
        <div className="text-sm text-slate-400">
          Loading trading market...
        </div>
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
          <h1 className="mt-2 text-3xl font-bold text-white">
            Trading
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Trade CHIX against virtual INR.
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
            onClick={() => loadMarketData()}
            className="flex items-center gap-2 rounded-xl border border-white/10 bg-white/[0.04] px-4 py-2.5 text-sm text-slate-300 hover:bg-white/[0.08]"
          >
            <RefreshCw size={15} />
            Refresh now
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
          {error}
          <button
            onClick={loadMarketData}
            className="ml-3 underline"
          >
            Retry
          </button>
        </div>
      )}

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <MetricCard
          label="CHIX / INR"
          value={currency(ticker?.lastPrice)}
          icon={TrendingUp}
        />

        <MetricCard
          label="24H High"
          value={currency(ticker?.high24h)}
          icon={ArrowUpRight}
        />

        <MetricCard
          label="24H Low"
          value={currency(ticker?.low24h)}
          icon={ArrowDownRight}
        />

        <MetricCard
          label="Available INR"
          value={currency(portfolio?.availableINR)}
          icon={Wallet}
        />
      </div>

<OrderForm
  ticker={ticker}
  portfolio={portfolio}
  onOrderPlaced={async () => {
    await loadMarketData()
    setOrdersRefreshKey((previous) => previous + 1)
  }}
/>

<OrderManagement
  key={ordersRefreshKey}
  onOrdersChanged={loadMarketData}
/>
      <div className="grid gap-6 xl:grid-cols-2">
        <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
          <h2 className="mb-5 text-lg font-semibold text-white">
            Order Book
          </h2>

          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="mb-3 text-sm font-semibold text-emerald-400">
                BUY / Bids
              </p>

              <div className="mb-2 grid grid-cols-2 text-xs text-slate-500">
                <span>Price (INR)</span>
                <span className="text-right">Quantity</span>
              </div>

              {orderBook.bids.length === 0 ? (
                <p className="py-6 text-center text-xs text-slate-500">
                  No buy orders
                </p>
              ) : (
                orderBook.bids.map((level, index) => (
                  <div
                    key={`${level.price}-${index}`}
                    className="grid grid-cols-2 border-t border-white/[0.04] py-2 text-sm"
                  >
                    <span className="text-emerald-400">
                      {quantity(level.price)}
                    </span>
                    <span className="text-right text-slate-300">
                      {quantity(level.quantity)}
                    </span>
                  </div>
                ))
              )}
            </div>

            <div>
              <p className="mb-3 text-sm font-semibold text-red-400">
                SELL / Asks
              </p>

              <div className="mb-2 grid grid-cols-2 text-xs text-slate-500">
                <span>Price (INR)</span>
                <span className="text-right">Quantity</span>
              </div>

              {orderBook.asks.length === 0 ? (
                <p className="py-6 text-center text-xs text-slate-500">
                  No sell orders
                </p>
              ) : (
                orderBook.asks.map((level, index) => (
                  <div
                    key={`${level.price}-${index}`}
                    className="grid grid-cols-2 border-t border-white/[0.04] py-2 text-sm"
                  >
                    <span className="text-red-400">
                      {quantity(level.price)}
                    </span>
                    <span className="text-right text-slate-300">
                      {quantity(level.quantity)}
                    </span>
                  </div>
                ))
              )}
            </div>
          </div>
        </section>

        <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
          <h2 className="mb-5 text-lg font-semibold text-white">
            Recent Market Trades
          </h2>

          <div className="grid grid-cols-3 border-b border-white/[0.07] pb-3 text-xs text-slate-500">
            <span>Price (INR)</span>
            <span className="text-right">Quantity</span>
            <span className="text-right">Time</span>
          </div>

          {trades.length === 0 ? (
            <p className="py-10 text-center text-sm text-slate-500">
              No trades have been executed yet.
            </p>
          ) : (
            <div className="max-h-96 overflow-y-auto">
              {trades.map((trade) => (
                <div
                  key={trade.id}
                  className="grid grid-cols-3 border-b border-white/[0.04] py-3 text-sm"
                >
                  <span className="text-white">
                    {currency(trade.executionPrice)}
                  </span>
                  <span className="text-right text-slate-300">
                    {quantity(trade.quantity)}
                  </span>
                  <span className="text-right text-xs text-slate-400">
                    {new Date(trade.executedAt).toLocaleTimeString(
                      'en-IN',
                      { hour: '2-digit', minute: '2-digit' },
                    )}
                  </span>
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  )
}
