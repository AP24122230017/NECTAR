import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertTriangle,
  Bot,
  Clock3,
  Pause,
  Play,
  RefreshCw,
  ShieldAlert,
  TrendingUp,
  Waves,
  Zap,
} from 'lucide-react'

import {
  getAdminBots,
  getBotActivity,
  toggleAdminBot,
} from '../services/admin'

const panel =
  'rounded-2xl border border-slate-800 bg-slate-900/70 p-5 shadow-lg'

const formatMoney = (value) => {
  const number = Number(value)
  return Number.isFinite(number)
    ? `?${number.toLocaleString('en-IN', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      })}`
    : '�'
}

const formatDate = (value) => {
  if (!value) return '�'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '�' : date.toLocaleString()
}

const strategyDetails = {
  MOMENTUM: {
    title: 'Momentum',
    description: 'Follows recent market price movements and trends.',
    icon: TrendingUp,
    color: 'text-blue-400',
    background: 'bg-blue-400/10',
  },
  CONTRARIAN: {
    title: 'Contrarian',
    description: 'Looks for prices moving away from recent averages.',
    icon: Activity,
    color: 'text-purple-400',
    background: 'bg-purple-400/10',
  },
  LIQUIDITY: {
    title: 'Liquidity',
    description: 'Places buy and sell limit orders around market price.',
    icon: Waves,
    color: 'text-emerald-400',
    background: 'bg-emerald-400/10',
  },
  OPPORTUNISTIC: {
    title: 'Opportunistic',
    description: 'Looks for opportunities in wider bid-ask spreads.',
    icon: Zap,
    color: 'text-amber-400',
    background: 'bg-amber-400/10',
  },
}

function StatusBadge({ enabled }) {
  return (
    <span
      className={`rounded-full px-3 py-1 text-xs font-semibold ${
        enabled
          ? 'bg-emerald-400/10 text-emerald-400'
          : 'bg-slate-700 text-slate-300'
      }`}
    >
      {enabled ? 'ENABLED' : 'DISABLED'}
    </span>
  )
}

function BotCard({ bot, onToggle, updating }) {
  const details =
    strategyDetails[bot.strategy] ?? {
      title: bot.strategy,
      description: 'Automated trading strategy.',
      icon: Bot,
      color: 'text-slate-300',
      background: 'bg-slate-700',
    }

  const Icon = details.icon

  return (
    <div className={panel}>
      <div className="flex items-start justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className={`rounded-xl p-3 ${details.background} ${details.color}`}>
            <Icon size={23} />
          </div>
          <div>
            <h3 className="font-semibold text-white">{details.title}</h3>
            <p className="text-xs text-slate-500">
              Bot #{bot.id}
            </p>
          </div>
        </div>
        <StatusBadge enabled={bot.enabled} />
      </div>

      <p className="mt-4 min-h-10 text-sm leading-5 text-slate-400">
        {details.description}
      </p>

      <div className="mt-5 grid grid-cols-2 gap-3">
        <div className="rounded-xl bg-slate-950/60 p-3">
          <p className="text-xs text-slate-500">Maximum order value</p>
          <p className="mt-1 font-semibold text-white">
            {formatMoney(bot.maxOrderValue)}
          </p>
        </div>
        <div className="rounded-xl bg-slate-950/60 p-3">
          <p className="text-xs text-slate-500">Maximum exposure</p>
          <p className="mt-1 font-semibold text-white">
            {formatMoney(bot.maxExposure)}
          </p>
        </div>
      </div>

      <div className="mt-4 flex items-center justify-between gap-3">
        <div>
          <p className="text-xs text-slate-500">Bot account</p>
          <p className="text-sm text-slate-300">
            {bot.username ?? `User ${bot.userId}`}
          </p>
        </div>

        <button
          onClick={() => onToggle(bot)}
          disabled={updating}
          className={`inline-flex items-center gap-2 rounded-xl px-3 py-2 text-sm font-medium transition disabled:cursor-not-allowed disabled:opacity-50 ${
            bot.enabled
              ? 'border border-red-500/30 bg-red-500/10 text-red-400 hover:bg-red-500/20'
              : 'bg-emerald-500 text-slate-950 hover:bg-emerald-400'
          }`}
        >
          {updating ? (
            <RefreshCw size={15} className="animate-spin" />
          ) : bot.enabled ? (
            <Pause size={15} />
          ) : (
            <Play size={15} />
          )}
          {updating ? 'Updating' : bot.enabled ? 'Disable' : 'Enable'}
        </button>
      </div>
    </div>
  )
}

function parseMetadata(value) {
  if (!value) return {}

  if (typeof value === 'object') return value

  try {
    return JSON.parse(value)
  } catch {
    return { reason: String(value) }
  }
}

export default function Bots() {
  const [bots, setBots] = useState([])
  const [activity, setActivity] = useState([])
  const [engineRunning, setEngineRunning] = useState(false)

  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [updatingBot, setUpdatingBot] = useState(null)
  const [error, setError] = useState('')
  const [actionMessage, setActionMessage] = useState('')

  const loadBots = useCallback(async (isRefresh = false) => {
    if (isRefresh) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')
    setActionMessage('')

    try {
      const results = await Promise.allSettled([
        getAdminBots(),
        getBotActivity(),
      ])

      const failures = []

      if (results[0].status === 'fulfilled') {
        const data = results[0].value
        setBots(data.bots ?? [])
        setEngineRunning(Boolean(data.botsRunning))
      } else {
        failures.push('Bot accounts')
      }

      if (results[1].status === 'fulfilled') {
        setActivity(results[1].value.activity ?? [])
      } else {
        failures.push('Bot activity')
      }

      if (failures.length) {
        setError(`Unable to load: ${failures.join(', ')}.`)
      }
    } catch {
      setError('Unable to load bot information.')
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadBots()
  }, [loadBots])

  const handleToggle = async (bot) => {
    const nextEnabled = !bot.enabled

    const confirmed = window.confirm(
      nextEnabled
        ? `Enable the ${bot.strategy} bot? It may automatically place simulated exchange orders.`
        : `Disable the ${bot.strategy} bot?`,
    )

    if (!confirmed) return

    setUpdatingBot(bot.id)
    setError('')
    setActionMessage('')

    try {
      await toggleAdminBot(bot.id, nextEnabled)

      setBots((current) =>
        current.map((item) =>
          item.id === bot.id
            ? { ...item, enabled: nextEnabled }
            : item,
        ),
      )

      setActionMessage(
        `${bot.strategy} bot ${nextEnabled ? 'enabled' : 'disabled'} successfully.`,
      )
    } catch (err) {
      setError(
        err.response?.data?.message ??
          `Could not update ${bot.strategy} bot.`,
      )
    } finally {
      setUpdatingBot(null)
    }
  }

  const enabledCount = bots.filter((bot) => bot.enabled).length

  return (
    <div className="space-y-6 pb-8">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div className="flex items-center gap-3">
          <div className="rounded-xl bg-emerald-400/10 p-3 text-emerald-400">
            <Bot size={25} />
          </div>
          <div>
            <h1 className="text-2xl font-bold text-white">Trading Bots</h1>
            <p className="mt-1 text-sm text-slate-400">
              Manage automated trading strategies and monitor their activity
            </p>
          </div>
        </div>

        <button
          onClick={() => loadBots(true)}
          disabled={loading || refreshing}
          className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={refreshing ? 'animate-spin' : ''}
          />
          Refresh
        </button>
      </div>

      <div className="flex items-start gap-3 rounded-xl border border-amber-500/20 bg-amber-500/10 p-4">
        <ShieldAlert className="mt-0.5 shrink-0 text-amber-400" size={21} />
        <div>
          <p className="font-semibold text-amber-300">
            Automated trading warning
          </p>
          <p className="mt-1 text-sm leading-5 text-amber-200/70">
            Enabled bots can automatically place simulated CHIX/INR orders.
            Only enable a bot when you intentionally want its strategy to run.
          </p>
        </div>
      </div>

      {error && (
        <div className="flex items-start gap-3 rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
          <AlertTriangle size={18} className="mt-0.5 shrink-0" />
          <p>{error}</p>
        </div>
      )}

      {actionMessage && (
        <div className="rounded-xl border border-emerald-500/20 bg-emerald-500/10 p-3 text-sm text-emerald-300">
          {actionMessage}
        </div>
      )}

      {loading ? (
        <div className={`${panel} py-14 text-center`}>
          <RefreshCw className="mx-auto mb-3 animate-spin text-emerald-400" size={27} />
          <p className="text-slate-300">Loading trading bots...</p>
        </div>
      ) : (
        <>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <div className={panel}>
              <p className="text-sm text-slate-400">Global bot engine</p>
              <div className="mt-3 flex items-center gap-2">
                <span
                  className={`h-2.5 w-2.5 rounded-full ${
                    engineRunning ? 'bg-emerald-400' : 'bg-red-400'
                  }`}
                />
                <span className={`text-xl font-bold ${
                  engineRunning ? 'text-emerald-400' : 'text-red-400'
                }`}>
                  {engineRunning ? 'RUNNING' : 'STOPPED'}
                </span>
              </div>
              <p className="mt-2 text-xs text-slate-500">
                Overall automated bot scheduler
              </p>
            </div>

            <div className={panel}>
              <p className="text-sm text-slate-400">Total bot accounts</p>
              <p className="mt-3 text-2xl font-bold text-white">
                {bots.length}
              </p>
              <p className="mt-2 text-xs text-slate-500">
                Registered strategies
              </p>
            </div>

            <div className={panel}>
              <p className="text-sm text-slate-400">Enabled bots</p>
              <p className="mt-3 text-2xl font-bold text-emerald-400">
                {enabledCount}
              </p>
              <p className="mt-2 text-xs text-slate-500">
                Individual bots currently enabled
              </p>
            </div>
          </div>

          <section>
            <div className="mb-4">
              <h2 className="text-lg font-semibold text-white">
                Strategy accounts
              </h2>
              <p className="mt-1 text-sm text-slate-400">
                Configure which automated strategies are allowed to execute
              </p>
            </div>

            {bots.length === 0 ? (
              <div className={panel}>
                <p className="text-center text-sm text-slate-400">
                  No bot accounts were returned by the server.
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
                {bots.map((bot) => (
                  <BotCard
                    key={bot.id}
                    bot={bot}
                    onToggle={handleToggle}
                    updating={updatingBot === bot.id}
                  />
                ))}
              </div>
            )}
          </section>

          <section className={panel}>
            <div className="mb-5 flex items-center gap-3">
              <div className="rounded-xl bg-blue-400/10 p-2.5 text-blue-400">
                <Clock3 size={20} />
              </div>
              <div>
                <h2 className="font-semibold text-white">Bot activity</h2>
                <p className="text-sm text-slate-400">
                  Latest automated decisions and associated orders
                </p>
              </div>
            </div>

            {activity.length === 0 ? (
              <div className="rounded-xl border border-dashed border-slate-700 py-8 text-center">
                <Activity className="mx-auto mb-2 text-slate-500" size={24} />
                <p className="text-sm text-slate-400">
                  No bot activity has been recorded yet.
                </p>
              </div>
            ) : (
              <div className="space-y-3">
                {activity.map((item) => {
                  const metadata = parseMetadata(item.decisionMetadata)

                  return (
                    <div
                      key={item.id}
                      className="rounded-xl border border-slate-800 bg-slate-950/40 p-4"
                    >
                      <div className="flex flex-col justify-between gap-2 sm:flex-row sm:items-center">
                        <div>
                          <p className="font-medium text-white">
                            {item.strategy ?? 'Trading bot'}
                          </p>
                          <p className="mt-1 text-sm text-slate-400">
                            {metadata.reason ?? 'Bot decision recorded'}
                          </p>
                        </div>
                        <span className="text-xs text-slate-500">
                          {formatDate(item.createdAt)}
                        </span>
                      </div>

                      <div className="mt-3 flex flex-wrap gap-4 text-xs text-slate-500">
                        <span>Activity #{item.id}</span>
                        <span>Bot account #{item.botAccountId}</span>
                        <span>
                          Order: {item.orderId ?? 'No order linked'}
                        </span>
                      </div>
                    </div>
                  )
                })}
              </div>
            )}
          </section>
        </>
      )}
    </div>
  )
}
