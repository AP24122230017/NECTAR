import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertTriangle,
  BrainCircuit,
  RefreshCw,
  ShieldCheck,
  TrendingDown,
  TrendingUp,
  Minus,
  Clock3,
  Cpu,
  Sparkles,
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
  getMarketIntelligence,
  getPredictions,
  getFraudAssessments,
  getBotRecommendations,
} from '../services/ai'

const panelClass =
  'rounded-2xl border border-slate-800 bg-slate-900/70 p-5 shadow-lg'

const mutedText = 'text-sm text-slate-400'

const formatNumber = (value, digits = 2) => {
  const number = Number(value)
  return Number.isFinite(number)
    ? number.toLocaleString('en-IN', {
        minimumFractionDigits: digits,
        maximumFractionDigits: digits,
      })
    : '—'
}

const formatPercent = (value) => {
  const number = Number(value)
  return Number.isFinite(number)
    ? `${(number * 100).toFixed(2)}%`
    : '—'
}

const formatDate = (value) => {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime())
    ? '—'
    : date.toLocaleString()
}

const directionStyle = (direction) => {
  switch (direction) {
    case 'BULLISH':
      return {
        color: 'text-emerald-400',
        background: 'bg-emerald-400/10',
        icon: TrendingUp,
      }
    case 'BEARISH':
      return {
        color: 'text-red-400',
        background: 'bg-red-400/10',
        icon: TrendingDown,
      }
    default:
      return {
        color: 'text-amber-400',
        background: 'bg-amber-400/10',
        icon: Minus,
      }
  }
}

const riskStyle = (level) => {
  switch (level) {
    case 'CRITICAL':
    case 'HIGH':
      return 'bg-red-400/10 text-red-400'
    case 'MEDIUM':
      return 'bg-amber-400/10 text-amber-400'
    default:
      return 'bg-emerald-400/10 text-emerald-400'
  }
}

function SectionHeading({ icon: Icon, title, description }) {
  return (
    <div className="mb-5 flex items-start gap-3">
      <div className="rounded-xl bg-emerald-400/10 p-2.5 text-emerald-400">
        <Icon size={20} />
      </div>
      <div>
        <h2 className="font-semibold text-white">{title}</h2>
        <p className={mutedText}>{description}</p>
      </div>
    </div>
  )
}

function MetricCard({ label, value, detail, icon: Icon }) {
  return (
    <div className={panelClass}>
      <div className="flex items-center justify-between">
        <p className={mutedText}>{label}</p>
        <Icon size={19} className="text-emerald-400" />
      </div>
      <p className="mt-3 text-2xl font-semibold text-white">{value}</p>
      <p className="mt-1 text-xs text-slate-500">{detail}</p>
    </div>
  )
}

function EmptyState({ message }) {
  return (
    <div className="rounded-xl border border-dashed border-slate-700 py-8 text-center">
      <Activity className="mx-auto mb-2 text-slate-500" size={24} />
      <p className={mutedText}>{message}</p>
    </div>
  )
}

function parsePatterns(value) {
  if (Array.isArray(value)) return value
  if (!value) return []

  try {
    const parsed = JSON.parse(value)
    return Array.isArray(parsed) ? parsed : [String(value)]
  } catch {
    return [String(value)]
  }
}

export default function AIInsights() {
  const [market, setMarket] = useState(null)
  const [predictions, setPredictions] = useState([])
  const [fraudAssessments, setFraudAssessments] = useState([])
  const [recommendation, setRecommendation] = useState(null)

  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadInsights = useCallback(async (isRefresh = false) => {
    if (isRefresh) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')

    try {
      const failures = []

      // Generate and persist the latest forecast before requesting its history.
      try {
        const marketResponse = await getMarketIntelligence()
        setMarket(marketResponse?.intelligence ?? null)
      } catch {
        failures.push('Market intelligence')
      }

      const results = await Promise.allSettled([
        getPredictions(),
        getFraudAssessments(),
        getBotRecommendations(),
      ])

      if (results[0].status === 'fulfilled') {
        setPredictions(results[0].value?.predictions ?? [])
      } else {
        failures.push('Prediction history')
      }

      if (results[1].status === 'fulfilled') {
        setFraudAssessments(results[1].value?.assessments ?? [])
      } else {
        failures.push('Fraud assessments')
      }

      if (results[2].status === 'fulfilled') {
        setRecommendation(results[2].value?.recommendation ?? null)
      } else {
        failures.push('Bot recommendation')
      }

      if (failures.length > 0) {
        setError(`Unable to load: ${failures.join(', ')}. You can refresh to retry.`)
      }
    } catch {
      setError('Unable to load AI insights. Please try again.')
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadInsights()

    // Generate a fresh market forecast periodically while this page is open.
    const intervalId = window.setInterval(() => {
      loadInsights(true)
    }, 60000)

    return () => window.clearInterval(intervalId)
  }, [loadInsights])

  const direction = directionStyle(market?.direction)
  const DirectionIcon = direction.icon

  const chartData = [...predictions]
    .reverse()
    .map((item, index) => ({
      name: `#${index + 1}`,
      price: Number(item.referencePrice),
      predicted: Number(item.predictedPrice),
    }))
    .filter((item) =>
      Number.isFinite(item.price) &&
      item.price > 0 &&
      Number.isFinite(item.predicted) &&
      item.predicted > 0
    )

  const features = market?.featuresAnalyzed ?? {}
  const decisionReasons = recommendation?.decisionReason ?? {}

  return (
    <div className="space-y-6 pb-8">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <div className="flex items-center gap-2">
            <BrainCircuit className="text-emerald-400" size={26} />
            <h1 className="text-2xl font-bold text-white">AI Insights</h1>
          </div>
          <p className="mt-1 text-sm text-slate-400">
            Market intelligence, fraud monitoring and strategy recommendations
          </p>
        </div>

        <button
          onClick={() => loadInsights(true)}
          disabled={loading || refreshing}
          className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-4 py-2.5 text-sm font-medium text-white transition hover:bg-slate-700 disabled:cursor-not-allowed disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={refreshing ? 'animate-spin' : ''}
          />
          Refresh insights
        </button>
      </div>

      {error && (
        <div className="flex items-start gap-3 rounded-xl border border-amber-500/20 bg-amber-500/10 p-4 text-sm text-amber-300">
          <AlertTriangle size={19} className="mt-0.5 shrink-0" />
          <p>{error}</p>
        </div>
      )}

      {loading ? (
        <div className={`${panelClass} py-16 text-center`}>
          <RefreshCw className="mx-auto mb-3 animate-spin text-emerald-400" size={28} />
          <p className="text-slate-300">Loading AI insights...</p>
        </div>
      ) : (
        <>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <MetricCard
              label="Market direction"
              value={market?.direction ?? 'Unavailable'}
              detail="CHIX / INR"
              icon={Activity}
            />
            <MetricCard
              label="Prediction confidence"
              value={formatPercent(market?.confidence)}
              detail="Current market analysis"
              icon={BrainCircuit}
            />
            <MetricCard
              label="Fraud assessments"
              value={fraudAssessments.length}
              detail="Recent recorded assessments"
              icon={ShieldCheck}
            />
            <MetricCard
              label="Prediction records"
              value={predictions.length}
              detail="Recent saved predictions"
              icon={Sparkles}
            />
          </div>

          <div className="grid grid-cols-1 gap-5 xl:grid-cols-3">
            <section className={`${panelClass} xl:col-span-2`}>
              <SectionHeading
                icon={Activity}
                title="Market Intelligence"
                description="CHIX / INR market direction and price estimate"
              />

              {market ? (
                <>
                  <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                    <div className="rounded-xl border border-slate-800 bg-slate-950/50 p-4">
                      <p className={mutedText}>Market direction</p>
                      <div className={`mt-3 inline-flex items-center gap-2 rounded-lg px-3 py-2 ${direction.background} ${direction.color}`}>
                        <DirectionIcon size={20} />
                        <span className="font-semibold">{market.direction}</span>
                      </div>
                      <p className="mt-3 text-xs text-slate-500">
                        Confidence: {formatPercent(market.confidence)}
                      </p>
                    </div>

                    <div className="rounded-xl border border-slate-800 bg-slate-950/50 p-4">
                      <p className={mutedText}>Prediction horizon</p>
                      <p className="mt-3 text-2xl font-semibold text-white">
                        {Math.round(Number(market.horizonSeconds ?? 0) / 60)} minutes
                      </p>
                      <p className="mt-2 text-xs text-slate-500">
                        Estimated forecast period
                      </p>
                    </div>
                  </div>

                  <div className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-2">
                    <div>
                      <p className={mutedText}>Reference price</p>
                      <p className="mt-1 text-xl font-semibold text-white">
                        ₹{formatNumber(market.referencePrice)}
                      </p>
                    </div>
                    <div>
                      <p className={mutedText}>Predicted price</p>
                      <p className="mt-1 text-xl font-semibold text-emerald-400">
                        ₹{formatNumber(market.predictedPrice)}
                      </p>
                    </div>
                  </div>

                  <div className="mt-5 rounded-xl bg-slate-950/50 p-4">
                    <p className="mb-3 text-sm font-medium text-white">
                      Features analyzed
                    </p>
                    <div className="grid grid-cols-2 gap-4 sm:grid-cols-4">
                      <div>
                        <p className="text-xs text-slate-500">Mean return</p>
                        <p className="mt-1 text-sm text-slate-200">
                          {formatNumber(features.mean_return, 6)}
                        </p>
                      </div>
                      <div>
                        <p className="text-xs text-slate-500">Volatility</p>
                        <p className="mt-1 text-sm text-slate-200">
                          {formatNumber(features.volatility, 6)}
                        </p>
                      </div>
                      <div>
                        <p className="text-xs text-slate-500">Sample change</p>
                        <p className="mt-1 text-sm text-slate-200">
                          {formatPercent(features.pct_change_sampled)}
                        </p>
                      </div>
                      <div>
                        <p className="text-xs text-slate-500">Sample size</p>
                        <p className="mt-1 text-sm text-slate-200">
                          {features.sample_size ?? '—'}
                        </p>
                      </div>
                    </div>
                  </div>

                  <p className="mt-4 text-xs text-slate-500">
                    Methodology: {market.methodology ?? 'Not specified'}
                  </p>
                </>
              ) : (
                <EmptyState message="Market intelligence is currently unavailable." />
              )}
            </section>

            <section className={panelClass}>
              <SectionHeading
                icon={Sparkles}
                title="Bot Strategy Recommendation"
                description="Suggested strategy based on current market conditions"
              />

              {recommendation ? (
                <>
                  <div className="rounded-xl border border-emerald-400/20 bg-emerald-400/5 p-4">
                    <p className={mutedText}>Recommended strategy</p>
                    <p className="mt-2 text-2xl font-bold text-emerald-400">
                      {recommendation.recommendedStrategy}
                    </p>
                  </div>

                  <div className="mt-4">
                    <p className={mutedText}>Market condition</p>
                    <p className="mt-1 font-semibold text-white">
                      {recommendation.marketCondition}
                    </p>
                  </div>

                  <div className="mt-4">
                    <p className={mutedText}>Recommendation confidence</p>
                    <p className="mt-1 text-xl font-semibold text-white">
                      {formatPercent(recommendation.confidence)}
                    </p>
                    <div className="mt-2 h-2 overflow-hidden rounded-full bg-slate-800">
                      <div
                        className="h-full rounded-full bg-emerald-400"
                        style={{
                          width: `${Math.min(100, Math.max(0, Number(recommendation.confidence ?? 0) * 100))}%`,
                        }}
                      />
                    </div>
                  </div>

                  <div className="mt-5 rounded-xl bg-slate-950/50 p-4">
                    <p className="mb-2 text-sm font-medium text-white">
                      Decision reasoning
                    </p>
                    {Object.entries(decisionReasons).length > 0 ? (
                      Object.entries(decisionReasons).map(([key, value]) => (
                        <div key={key} className="mb-2 last:mb-0">
                          <p className="text-xs capitalize text-slate-500">
                            {key.replaceAll('_', ' ')}
                          </p>
                          <p className="mt-1 text-sm text-slate-300">
                            {String(value)}
                          </p>
                        </div>
                      ))
                    ) : (
                      <p className={mutedText}>No additional reasoning provided.</p>
                    )}
                  </div>

                  <p className="mt-4 text-xs text-slate-500">
                    Methodology: {recommendation.methodology ?? 'Not specified'}
                  </p>
                </>
              ) : (
                <EmptyState message="No strategy recommendation available." />
              )}
            </section>
          </div>

          <section className={panelClass}>
            <SectionHeading
              icon={Activity}
              title="Prediction History"
              description="Recently stored CHIX / INR market predictions"
            />

            {chartData.length > 0 ? (
              <div className="h-64 w-full">
                <ResponsiveContainer width="100%" height="100%">
                  <AreaChart data={chartData}>
                    <defs>
                      <linearGradient id="predictionFill" x1="0" y1="0" x2="0" y2="1">
                        <stop offset="5%" stopColor="#34d399" stopOpacity={0.3} />
                        <stop offset="95%" stopColor="#34d399" stopOpacity={0} />
                      </linearGradient>
                    </defs>
                    <CartesianGrid stroke="#1e293b" strokeDasharray="3 3" />
                    <XAxis dataKey="name" stroke="#64748b" fontSize={12} />
                    <YAxis
                      stroke="#64748b"
                      fontSize={12}
                      domain={['auto', 'auto']}
                      tickFormatter={(value) => `₹${Number(value).toLocaleString('en-IN', { maximumFractionDigits: 0 })}`}
                    />
                    <Tooltip
                      contentStyle={{
                        background: '#0f172a',
                        border: '1px solid #334155',
                        borderRadius: '10px',
                        color: '#fff',
                      }}
                      formatter={(value) => [`₹${formatNumber(value)}`, 'Price']}
                    />
                    <Area
                      type="monotone"
                      dataKey="price"
                      stroke="#34d399"
                      fill="url(#predictionFill)"
                      strokeWidth={2}
                      name="Reference price"
                    />
                    <Area
                      type="monotone"
                      dataKey="predicted"
                      stroke="#60a5fa"
                      fill="transparent"
                      strokeWidth={2}
                      strokeDasharray="5 5"
                      name="Predicted price"
                    />
                  </AreaChart>
                </ResponsiveContainer>
              </div>
            ) : (
              <EmptyState message="No prediction history is available yet." />
            )}

            {predictions.length > 0 && (
              <div className="mt-5 overflow-x-auto">
                <table className="w-full min-w-162.5 text-left text-sm">
                  <thead className="border-b border-slate-800 text-xs uppercase text-slate-500">
                    <tr>
                      <th className="px-3 py-3">Direction</th>
                      <th className="px-3 py-3">Confidence</th>
                      <th className="px-3 py-3">Reference</th>
                      <th className="px-3 py-3">Predicted</th>
                      <th className="px-3 py-3">Status</th>
                      <th className="px-3 py-3">Created</th>
                    </tr>
                  </thead>
                  <tbody>
                    {predictions.map((item) => (
                      <tr key={item.id} className="border-b border-slate-800/70 text-slate-300">
                        <td className="px-3 py-3">{item.direction}</td>
                        <td className="px-3 py-3">{formatPercent(item.confidence)}</td>
                        <td className="px-3 py-3">₹{formatNumber(item.referencePrice)}</td>
                        <td className="px-3 py-3">₹{formatNumber(item.predictedPrice)}</td>
                        <td className="px-3 py-3">{item.status}</td>
                        <td className="px-3 py-3">{formatDate(item.predictedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section className={panelClass}>
            <SectionHeading
              icon={ShieldCheck}
              title="Fraud Risk Monitoring"
              description="Recent transaction risk assessments recorded by the AI service"
            />

            {fraudAssessments.length === 0 ? (
              <EmptyState message="No fraud assessments have been recorded yet." />
            ) : (
              <div className="space-y-3">
                {fraudAssessments.map((item) => {
                  const patterns = parsePatterns(item.detectedPatterns)

                  return (
                    <div
                      key={item.id}
                      className="rounded-xl border border-slate-800 bg-slate-950/40 p-4"
                    >
                      <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
                        <div>
                          <p className="font-medium text-white">
                            {item.transactionType ?? 'Transaction assessment'}
                          </p>
                          <p className="mt-1 text-xs text-slate-500">
                            Reference: {item.transactionReference ?? '—'}
                          </p>
                        </div>
                        <span className={`w-fit rounded-lg px-3 py-1.5 text-xs font-semibold ${riskStyle(item.riskLevel)}`}>
                          {item.riskLevel ?? 'UNKNOWN'}
                        </span>
                      </div>

                      <div className="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-3">
                        <div>
                          <p className="text-xs text-slate-500">Risk score</p>
                          <p className="mt-1 font-semibold text-white">
                            {formatPercent(item.riskScore)}
                          </p>
                        </div>
                        <div>
                          <p className="text-xs text-slate-500">Assessment status</p>
                          <p className="mt-1 font-semibold text-white">
                            {item.status ?? '—'}
                          </p>
                        </div>
                        <div>
                          <p className="text-xs text-slate-500">Assessed at</p>
                          <p className="mt-1 text-sm text-slate-300">
                            {formatDate(item.assessedAt)}
                          </p>
                        </div>
                      </div>

                      {patterns.length > 0 && (
                        <div className="mt-4">
                          <p className="mb-2 text-xs text-slate-500">Detected patterns</p>
                          <div className="flex flex-wrap gap-2">
                            {patterns.map((pattern, index) => (
                              <span
                                key={`${item.id}-${index}`}
                                className="rounded-lg bg-slate-800 px-2.5 py-1 text-xs text-slate-300"
                              >
                                {pattern}
                              </span>
                            ))}
                          </div>
                        </div>
                      )}
                    </div>
                  )
                })}
              </div>
            )}
          </section>

          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className={panelClass}>
              <div className="flex items-center gap-3">
                <Cpu className="text-emerald-400" size={21} />
                <h3 className="font-semibold text-white">AI Methodology</h3>
              </div>
              <p className="mt-3 text-sm leading-6 text-slate-400">
                Market forecasts use recent executed-price momentum and volatility.
                Fraud detection uses threshold-based transaction rules.
                Bot recommendations use market-regime rules. The forecast confidence
                is a heuristic signal-strength estimate, not a calibrated probability
                from a trained ML model.
              </p>
            </div>

            <div className={panelClass}>
              <div className="flex items-center gap-3">
                <Clock3 className="text-emerald-400" size={21} />
                <h3 className="font-semibold text-white">Prediction limitations</h3>
              </div>
              <p className="mt-3 text-sm leading-6 text-slate-400">
                Predictions are heuristic estimates, not guaranteed outcomes.
                If the Python AI service is unavailable, the Java backend can
                use its own heuristic fallback.
              </p>
            </div>
          </div>
        </>
      )}
    </div>
  )
}
