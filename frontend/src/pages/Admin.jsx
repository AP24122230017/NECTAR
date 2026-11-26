
import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Database,
  RefreshCw,
  Server,
  ShieldCheck,
  TrendingUp,
  Bot,
  LockKeyhole,
  Clock,
  Monitor,
  LogOut,
} from 'lucide-react'

import {
  getSystemHealth,
  getSecurityEvents,
  getActiveSessions,
  revokeAdminSession,
} from '../services/admin'

const panel =
  'rounded-2xl border border-slate-800 bg-slate-900/70 p-5 shadow-lg'

function StatusIndicator({ status }) {
  const healthy = ['UP', 'RUNNING'].includes(
    String(status).toUpperCase()
  )

  return (
    <span className={`inline-flex items-center gap-2 rounded-full px-3 py-1 text-xs font-semibold ${
      healthy
        ? 'bg-emerald-400/10 text-emerald-400'
        : 'bg-red-400/10 text-red-400'
    }`}>
      <span className={`h-2 w-2 rounded-full ${
        healthy ? 'bg-emerald-400' : 'bg-red-400'
      }`} />
      {status ?? 'UNKNOWN'}
    </span>
  )
}

function HealthCard({ title, status, description, icon: Icon }) {
  return (
    <div className={panel}>
      <div className="flex items-start justify-between gap-3">
        <div className="rounded-xl bg-slate-800 p-3 text-emerald-400">
          <Icon size={23} />
        </div>
        <StatusIndicator status={status} />
      </div>

      <h3 className="mt-5 font-semibold text-white">{title}</h3>
      <p className="mt-2 text-sm leading-5 text-slate-400">
        {description}
      </p>
    </div>
  )
}

function SeverityBadge({ severity }) {
  const value = String(severity ?? 'INFO').toUpperCase()

  const styles = {
    CRITICAL: 'bg-red-500/15 text-red-400',
    ERROR: 'bg-red-500/15 text-red-400',
    WARNING: 'bg-amber-500/15 text-amber-400',
    INFO: 'bg-blue-500/15 text-blue-400',
  }

  return (
    <span className={`rounded-full px-3 py-1 text-xs font-semibold ${
      styles[value] ?? 'bg-slate-700 text-slate-300'
    }`}>
      {value}
    </span>
  )
}

function formatDate(value) {
  if (!value) return 'Not available'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) return String(value)

  return date.toLocaleString()
}

export default function Admin() {
  const [health, setHealth] = useState(null)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [lastUpdated, setLastUpdated] = useState(null)

  const [securityEvents, setSecurityEvents] = useState([])
  const [securityLoading, setSecurityLoading] = useState(true)
  const [securityError, setSecurityError] = useState('')
  const [securityRefreshing, setSecurityRefreshing] = useState(false)

  const [sessions, setSessions] = useState([])
  const [currentSessionId, setCurrentSessionId] = useState(null)
  const [sessionsLoading, setSessionsLoading] = useState(true)
  const [sessionsError, setSessionsError] = useState('')
  const [sessionsRefreshing, setSessionsRefreshing] = useState(false)
  const [revokingSessionId, setRevokingSessionId] = useState(null)
  const [sessionMessage, setSessionMessage] = useState('')

  const loadHealth = useCallback(async (manual = false) => {
    if (manual) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')

    try {
      const response = await getSystemHealth()

      if (!response.success) {
        throw new Error('The server could not retrieve system health.')
      }

      setHealth(response)
      setLastUpdated(new Date())
    } catch (err) {
      setError(
        err.response?.data?.message ??
          err.message ??
          'Unable to retrieve system health.'
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  const loadSecurityEvents = useCallback(async (manual = false) => {
    if (manual) {
      setSecurityRefreshing(true)
    } else {
      setSecurityLoading(true)
    }

    setSecurityError('')

    try {
      const response = await getSecurityEvents()

      if (!response.success) {
        throw new Error('The server could not retrieve security events.')
      }

      setSecurityEvents(response.events ?? [])
    } catch (err) {
      setSecurityError(
        err.response?.data?.message ??
          err.message ??
          'Unable to retrieve security events.'
      )
    } finally {
      setSecurityLoading(false)
      setSecurityRefreshing(false)
    }
  }, [])

  const loadSessions = useCallback(async (manual = false) => {
    if (manual) {
      setSessionsRefreshing(true)
    } else {
      setSessionsLoading(true)
    }

    setSessionsError('')
    setSessionMessage('')

    try {
      const response = await getActiveSessions()

      if (!response.success) {
        throw new Error('The server could not retrieve active sessions.')
      }

      setSessions(response.sessions ?? [])
      setCurrentSessionId(response.currentSessionId ?? null)
    } catch (err) {
      setSessionsError(
        err.response?.data?.message ??
          err.message ??
          'Unable to retrieve active sessions.'
      )
    } finally {
      setSessionsLoading(false)
      setSessionsRefreshing(false)
    }
  }, [])

  const handleRevokeSession = async (session) => {
    // Extra protection against revoking the current admin session.
    if (String(session.id) === String(currentSessionId)) {
      setSessionsError('You cannot revoke your current admin session.')
      return
    }

    const confirmed = window.confirm(
      `Are you sure you want to revoke the session for ${session.username}? This will terminate that session.`
    )

    if (!confirmed) return

    setRevokingSessionId(session.id)
    setSessionsError('')
    setSessionMessage('')

    try {
      const response = await revokeAdminSession(session.id)

      if (!response.success) {
        throw new Error(
          response.message ?? 'Unable to revoke this session.'
        )
      }

      setSessionMessage(
        `Session for ${session.username} was revoked successfully.`
      )

      await loadSessions(true)
      await loadSecurityEvents(true)
    } catch (err) {
      setSessionsError(
        err.response?.data?.message ??
          err.message ??
          'Unable to revoke this session.'
      )
    } finally {
      setRevokingSessionId(null)
    }
  }

  const refreshAll = () => {
    loadHealth(true)
    loadSecurityEvents(true)
    loadSessions(true)
  }

  useEffect(() => {
    loadHealth()
    loadSecurityEvents()
    loadSessions()
  }, [loadHealth, loadSecurityEvents, loadSessions])

  const services = health
    ? [
        {
          title: 'Database',
          status: health.database,
          description: 'Connection status of the NECTAR database.',
          icon: Database,
        },
        {
          title: 'Matching Engine',
          status: health.matchingEngine,
          description: 'Processes and matches buy and sell orders.',
          icon: Activity,
        },
        {
          title: 'Bot Engine',
          status: health.botEngine,
          description: 'Runs automated trading strategy cycles.',
          icon: Bot,
        },
      ]
    : []

  const allHealthy = services.length > 0 &&
    services.every(({ status }) =>
      ['UP', 'RUNNING'].includes(String(status).toUpperCase())
    )

  const warningCount = securityEvents.filter(
    (event) => ['WARNING', 'ERROR', 'CRITICAL'].includes(
      String(event.severity).toUpperCase()
    )
  ).length

  return (
    <div className="space-y-6 pb-8">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div className="flex items-center gap-3">
          <div className="rounded-xl bg-emerald-400/10 p-3 text-emerald-400">
            <ShieldCheck size={25} />
          </div>

          <div>
            <h1 className="text-2xl font-bold text-white">
              Administration
            </h1>
            <p className="mt-1 text-sm text-slate-400">
              Monitor NECTAR infrastructure and security
            </p>
          </div>
        </div>

        <button
          onClick={refreshAll}
          disabled={
            loading ||
            refreshing ||
            securityRefreshing ||
            sessionsRefreshing
          }
          className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={
              refreshing || securityRefreshing || sessionsRefreshing
                ? 'animate-spin'
                : ''
            }
          />
          Refresh dashboard
        </button>
      </div>

      {error && (
        <div className="flex items-start gap-3 rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
          <AlertTriangle size={19} className="mt-0.5 shrink-0" />
          <div>
            <p className="font-semibold">Health information unavailable</p>
            <p className="mt-1">{error}</p>
          </div>
        </div>
      )}

      {loading ? (
        <div className={`${panel} py-14 text-center`}>
          <RefreshCw
            className="mx-auto mb-3 animate-spin text-emerald-400"
            size={28}
          />
          <p className="text-slate-300">Loading system health...</p>
        </div>
      ) : health ? (
        <>
          <div className={`${panel} flex flex-col justify-between gap-4 sm:flex-row sm:items-center`}>
            <div>
              <p className="text-sm text-slate-400">Exchange system</p>
              <h2 className="mt-2 text-xl font-bold text-white">
                {health.system ?? 'NECTAR Exchange'}
              </h2>
              <p className="mt-1 text-xs text-slate-500">
                System infrastructure overview
              </p>
            </div>

            <div className="flex items-center gap-2">
              {allHealthy ? (
                <CheckCircle2 className="text-emerald-400" size={22} />
              ) : (
                <AlertTriangle className="text-amber-400" size={22} />
              )}
              <span className={`font-semibold ${
                allHealthy ? 'text-emerald-400' : 'text-amber-400'
              }`}>
                {allHealthy ? 'All services operational' : 'Attention required'}
              </span>
            </div>
          </div>

          <section>
            <div className="mb-4">
              <h2 className="text-lg font-semibold text-white">
                Service health
              </h2>
              <p className="mt-1 text-sm text-slate-400">
                Current status reported by the backend
              </p>
            </div>

            <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
              {services.map((service) => (
                <HealthCard key={service.title} {...service} />
              ))}
            </div>
          </section>

          <section className={panel}>
            <div className="mb-5 flex items-center gap-3">
              <div className="rounded-xl bg-blue-400/10 p-3 text-blue-400">
                <TrendingUp size={22} />
              </div>
              <div>
                <h2 className="font-semibold text-white">
                  Order book overview
                </h2>
                <p className="text-sm text-slate-400">
                  Best available prices reported by the exchange
                </p>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div className="rounded-xl border border-emerald-500/20 bg-emerald-500/5 p-4">
                <p className="text-sm text-slate-400">Best bid price</p>
                <p className="mt-2 text-2xl font-bold text-emerald-400">
                  {health.orderBookState?.bestBidPrice ?? '—'}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Highest available buy price
                </p>
              </div>

              <div className="rounded-xl border border-red-500/20 bg-red-500/5 p-4">
                <p className="text-sm text-slate-400">Best ask price</p>
                <p className="mt-2 text-2xl font-bold text-red-400">
                  {health.orderBookState?.bestAskPrice ?? '—'}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Lowest available sell price
                </p>
              </div>
            </div>
          </section>
        </>
      ) : (
        !error && (
          <div className={panel}>
            <p className="text-center text-sm text-slate-400">
              No system health information is available.
            </p>
          </div>
        )
      )}

      {/* Active Sessions */}
      <section className={panel}>
        <div className="mb-5 flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div className="flex items-center gap-3">
            <div className="rounded-xl bg-purple-400/10 p-3 text-purple-400">
              <Monitor size={22} />
            </div>
            <div>
              <h2 className="font-semibold text-white">
                Active Sessions
              </h2>
              <p className="text-sm text-slate-400">
                View and manage currently active user sessions
              </p>
            </div>
          </div>

          <button
            onClick={() => loadSessions(true)}
            disabled={sessionsLoading || sessionsRefreshing}
            className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-3 py-2 text-sm text-white hover:bg-slate-700 disabled:opacity-50"
          >
            <RefreshCw
              size={15}
              className={sessionsRefreshing ? 'animate-spin' : ''}
            />
            Refresh sessions
          </button>
        </div>

        <div className="mb-4 rounded-xl border border-amber-500/20 bg-amber-500/5 p-3 text-sm text-amber-300">
          <AlertTriangle size={16} className="mr-2 inline" />
          Your current admin session cannot be revoked. Revoking another
          session will terminate that user's active login.
        </div>

        {sessionMessage && (
          <div className="mb-4 rounded-xl border border-emerald-500/20 bg-emerald-500/10 p-3 text-sm text-emerald-300">
            <CheckCircle2 size={16} className="mr-2 inline" />
            {sessionMessage}
          </div>
        )}

        {sessionsError && (
          <div className="mb-4 flex items-start gap-3 rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
            <AlertTriangle size={18} className="mt-0.5 shrink-0" />
            <p>{sessionsError}</p>
          </div>
        )}

        <div className="mb-5 rounded-xl border border-slate-800 bg-slate-950/50 p-4">
          <p className="text-sm text-slate-400">Active sessions</p>
          <p className="mt-2 text-2xl font-bold text-white">
            {sessions.length}
          </p>
        </div>

        {sessionsLoading ? (
          <div className="py-10 text-center text-slate-400">
            <RefreshCw size={24} className="mx-auto mb-3 animate-spin" />
            Loading active sessions...
          </div>
        ) : sessions.length === 0 ? (
          <div className="rounded-xl border border-slate-800 bg-slate-950/40 px-4 py-10 text-center">
            <Monitor size={30} className="mx-auto mb-3 text-slate-500" />
            <p className="font-medium text-white">No active sessions found</p>
            <p className="mt-1 text-sm text-slate-400">
              Active user sessions will appear here.
            </p>
          </div>
        ) : (
          <div className="space-y-3">
            {sessions.map((session) => {
              const isCurrentSession =
                String(session.id) === String(currentSessionId)

              return (
                <div
                  key={session.id}
                  className="rounded-xl border border-slate-800 bg-slate-950/40 p-4"
                >
                  <div className="flex flex-col justify-between gap-4 lg:flex-row lg:items-center">
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <p className="font-semibold text-white">
                          {session.username ?? 'Unknown user'}
                        </p>

                        <span className="rounded-full bg-blue-500/10 px-3 py-1 text-xs font-semibold text-blue-400">
                          {session.role ?? 'UNKNOWN'}
                        </span>

                        {isCurrentSession && (
                          <span className="rounded-full border border-emerald-500/30 bg-emerald-500/10 px-3 py-1 text-xs font-semibold text-emerald-400">
                            CURRENT SESSION
                          </span>
                        )}
                      </div>

                      <div className="mt-3 grid grid-cols-1 gap-3 text-xs text-slate-400 sm:grid-cols-2 xl:grid-cols-3">
                        <div>
                          <p className="text-slate-500">Login time</p>
                          <p className="mt-1 text-slate-300">
                            {formatDate(session.createdAt)}
                          </p>
                        </div>

                        <div>
                          <p className="text-slate-500">Last activity</p>
                          <p className="mt-1 text-slate-300">
                            {formatDate(session.lastActivityAt)}
                          </p>
                        </div>

                        <div>
                          <p className="text-slate-500">Expires at</p>
                          <p className="mt-1 text-slate-300">
                            {formatDate(session.expiresAt)}
                          </p>
                        </div>
                      </div>
                    </div>

                    {isCurrentSession ? (
                      <span className="inline-flex shrink-0 items-center gap-2 rounded-xl border border-emerald-500/30 bg-emerald-500/10 px-4 py-2.5 text-sm font-medium text-emerald-400">
                        <CheckCircle2 size={15} />
                        Current session
                      </span>
                    ) : (
                      <button
                        onClick={() => handleRevokeSession(session)}
                        disabled={revokingSessionId !== null}
                        className="inline-flex shrink-0 items-center justify-center gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2.5 text-sm font-medium text-red-400 hover:bg-red-500/20 disabled:cursor-not-allowed disabled:opacity-50"
                      >
                        {revokingSessionId === session.id ? (
                          <RefreshCw size={15} className="animate-spin" />
                        ) : (
                          <LogOut size={15} />
                        )}

                        {revokingSessionId === session.id
                          ? 'Revoking...'
                          : 'Revoke session'}
                      </button>
                    )}
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>

      {/* Security Events */}
      <section className={panel}>
        <div className="mb-5 flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div className="flex items-center gap-3">
            <div className="rounded-xl bg-amber-400/10 p-3 text-amber-400">
              <LockKeyhole size={22} />
            </div>

            <div>
              <h2 className="font-semibold text-white">
                Security Events
              </h2>
              <p className="text-sm text-slate-400">
                Recent authentication and security activity
              </p>
            </div>
          </div>

          <button
            onClick={() => loadSecurityEvents(true)}
            disabled={securityLoading || securityRefreshing}
            className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-3 py-2 text-sm text-white hover:bg-slate-700 disabled:opacity-50"
          >
            <RefreshCw
              size={15}
              className={securityRefreshing ? 'animate-spin' : ''}
            />
            Refresh events
          </button>
        </div>

        <div className="mb-5 grid grid-cols-1 gap-3 sm:grid-cols-2">
          <div className="rounded-xl border border-slate-800 bg-slate-950/50 p-4">
            <p className="text-sm text-slate-400">Total recent events</p>
            <p className="mt-2 text-2xl font-bold text-white">
              {securityEvents.length}
            </p>
          </div>

          <div className="rounded-xl border border-amber-500/20 bg-amber-500/5 p-4">
            <p className="text-sm text-slate-400">Warning or higher</p>
            <p className="mt-2 text-2xl font-bold text-amber-400">
              {warningCount}
            </p>
          </div>
        </div>

        {securityError && (
          <div className="mb-4 flex items-start gap-3 rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
            <AlertTriangle size={18} className="mt-0.5 shrink-0" />
            <p>{securityError}</p>
          </div>
        )}

        {securityLoading ? (
          <div className="py-10 text-center text-slate-400">
            <RefreshCw size={24} className="mx-auto mb-3 animate-spin" />
            Loading security events...
          </div>
        ) : securityEvents.length === 0 ? (
          <div className="rounded-xl border border-slate-800 bg-slate-950/40 px-4 py-10 text-center">
            <ShieldCheck size={30} className="mx-auto mb-3 text-emerald-400" />
            <p className="font-medium text-white">No security events found</p>
            <p className="mt-1 text-sm text-slate-400">
              Recent security events will appear here.
            </p>
          </div>
        ) : (
          <div className="space-y-3">
            {securityEvents.map((event) => (
              <div
                key={event.id}
                className="rounded-xl border border-slate-800 bg-slate-950/40 p-4"
              >
                <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-start">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <p className="font-semibold text-white">
                        {String(event.eventType ?? 'UNKNOWN').replaceAll('_', ' ')}
                      </p>
                      <SeverityBadge severity={event.severity} />
                    </div>

                    <div className="mt-3 flex flex-wrap gap-x-4 gap-y-2 text-xs text-slate-400">
                      <span>User ID: {event.userId ?? 'Unknown'}</span>
                      <span>IP: {event.ipAddress ?? 'Unknown'}</span>
                    </div>

                    {event.metadata && (
                      <p className="mt-2 break-all text-xs text-slate-500">
                        Details: {event.metadata}
                      </p>
                    )}

                    {event.correlationId && (
                      <p className="mt-2 break-all text-xs text-slate-600">
                        Reference: {event.correlationId}
                      </p>
                    )}
                  </div>

                  <div className="flex shrink-0 items-center gap-2 text-xs text-slate-400">
                    <Clock size={14} />
                    {formatDate(event.createdAt)}
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      <div className={panel}>
        <div className="flex items-center gap-3">
          <Server className="text-slate-400" size={20} />
          <div>
            <p className="text-sm font-medium text-white">
              Last status update
            </p>
            <p className="mt-1 text-sm text-slate-400">
              {lastUpdated?.toLocaleString() ?? 'Not available'}
            </p>
          </div>
        </div>
      </div>
    </div>
  )
}
