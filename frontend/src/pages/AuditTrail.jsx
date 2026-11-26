
import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Clock,
  RefreshCw,
  ShieldCheck,
  ShieldX,
  User,
  ChevronDown,
  ChevronUp,
} from 'lucide-react'

import {
  getAuditLogs,
  verifyAuditChain,
} from '../services/admin'

const panel =
  'rounded-2xl border border-slate-800 bg-slate-900/70 p-5 shadow-lg'

function formatDate(value) {
  if (!value) return '—'

  const date = new Date(value)

  return Number.isNaN(date.getTime())
    ? value
    : date.toLocaleString()
}

function ShortHash({ value }) {
  if (!value) return '—'

  return (
    <span
      title={value}
      className="font-mono text-xs text-slate-400"
    >
      {value.slice(0, 12)}...
    </span>
  )
}

function AuditRecord({ record }) {
  const [expanded, setExpanded] = useState(false)

  return (
    <div className="border-b border-slate-800 last:border-0">
      <div className="grid grid-cols-1 gap-3 py-4 md:grid-cols-12 md:items-center">

        <div className="md:col-span-1">
          <span className="text-sm font-semibold text-emerald-400">
            #{record.sequenceNumber}
          </span>
        </div>

        <div className="md:col-span-2">
          <span className="inline-flex rounded-lg bg-blue-400/10 px-2.5 py-1 text-xs font-semibold text-blue-400">
            {record.eventType ?? 'UNKNOWN'}
          </span>
        </div>

        <div className="flex items-center gap-2 md:col-span-2">
          <User size={15} className="text-slate-500" />
          <span className="text-sm text-slate-300">
            {record.actorUsername ??
              (record.actorUserId
                ? `User #${record.actorUserId}`
                : 'System')}
          </span>
        </div>

        <div className="md:col-span-2">
          <p className="text-xs text-slate-400">
            <Clock size={13} className="mr-1 inline" />
            {formatDate(record.createdAt)}
          </p>
        </div>

        <div className="md:col-span-3">
          <ShortHash value={record.currentHash} />
        </div>

        <div className="md:col-span-2">
          <button
            onClick={() => setExpanded(!expanded)}
            className="inline-flex items-center gap-1 rounded-lg px-3 py-2 text-xs font-medium text-emerald-400 hover:bg-emerald-400/10"
          >
            {expanded ? 'Hide details' : 'View details'}
            {expanded
              ? <ChevronUp size={15} />
              : <ChevronDown size={15} />}
          </button>
        </div>
      </div>

      {expanded && (
        <div className="mb-4 space-y-3 rounded-xl border border-slate-800 bg-slate-950/60 p-4">

          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              Previous hash
            </p>
            <p className="mt-1 break-all font-mono text-xs text-slate-400">
              {record.previousHash ?? '—'}
            </p>
          </div>

          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              Current hash
            </p>
            <p className="mt-1 break-all font-mono text-xs text-emerald-400">
              {record.currentHash ?? '—'}
            </p>
          </div>

          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              Event data
            </p>

            <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-slate-900 p-3 text-xs text-slate-300">
              {(() => {
                try {
                  return JSON.stringify(
                    JSON.parse(record.eventData ?? '{}'),
                    null,
                    2
                  )
                } catch {
                  return record.eventData ?? 'No event data'
                }
              })()}
            </pre>
          </div>

          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              Database record ID
            </p>
            <p className="mt-1 text-sm text-slate-300">
              {record.id}
            </p>
          </div>
        </div>
      )}
    </div>
  )
}

export default function AuditTrail() {
  const [records, setRecords] = useState([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [verifying, setVerifying] = useState(false)
  const [error, setError] = useState('')
  const [verification, setVerification] = useState(null)

  const loadAuditLogs = useCallback(async (manual = false) => {
    if (manual) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')

    try {
      const response = await getAuditLogs()

      if (!response.success) {
        throw new Error(
          'The server could not retrieve audit records.'
        )
      }

      setRecords(
        Array.isArray(response.records)
          ? response.records
          : []
      )
    } catch (err) {
      setError(
        err.response?.data?.message ??
          err.message ??
          'Unable to retrieve audit records.'
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadAuditLogs()
  }, [loadAuditLogs])

  const handleVerify = async () => {
    setVerifying(true)
    setVerification(null)
    setError('')

    try {
      const response = await verifyAuditChain()

      if (!response.success) {
        throw new Error(
          response.message ??
            'Audit chain verification failed.'
        )
      }

      setVerification(response)
    } catch (err) {
      setError(
        err.response?.data?.message ??
          err.message ??
          'Unable to verify the audit chain.'
      )
    } finally {
      setVerifying(false)
    }
  }

  return (
    <div className="space-y-6 pb-8">

      {/* Page heading */}
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div className="flex items-center gap-3">
          <div className="rounded-xl bg-emerald-400/10 p-3 text-emerald-400">
            <ShieldCheck size={25} />
          </div>

          <div>
            <h1 className="text-2xl font-bold text-white">
              Audit Trail
            </h1>
            <p className="mt-1 text-sm text-slate-400">
              Review exchange activities and verify audit integrity
            </p>
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            onClick={() => loadAuditLogs(true)}
            disabled={loading || refreshing}
            className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-700 bg-slate-800 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
          >
            <RefreshCw
              size={16}
              className={refreshing ? 'animate-spin' : ''}
            />
            Refresh
          </button>

          <button
            onClick={handleVerify}
            disabled={verifying || loading}
            className="inline-flex items-center justify-center gap-2 rounded-xl bg-emerald-500 px-4 py-2.5 text-sm font-semibold text-slate-950 hover:bg-emerald-400 disabled:opacity-50"
          >
            {verifying ? (
              <RefreshCw size={16} className="animate-spin" />
            ) : (
              <ShieldCheck size={16} />
            )}
            {verifying ? 'Verifying...' : 'Verify integrity'}
          </button>
        </div>
      </div>

      {/* Error message */}
      {error && (
        <div className="flex items-start gap-3 rounded-xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-300">
          <AlertTriangle size={19} className="mt-0.5 shrink-0" />
          <div>
            <p className="font-semibold">
              Operation unsuccessful
            </p>
            <p className="mt-1">{error}</p>
          </div>
        </div>
      )}

      {/* Verification result */}
      {verification && (
        <div className={`rounded-2xl border p-5 ${
          verification.isValid
            ? 'border-emerald-500/20 bg-emerald-500/5'
            : 'border-red-500/20 bg-red-500/5'
        }`}>
          <div className="flex items-start gap-3">
            {verification.isValid ? (
              <CheckCircle2
                size={25}
                className="shrink-0 text-emerald-400"
              />
            ) : (
              <ShieldX
                size={25}
                className="shrink-0 text-red-400"
              />
            )}

            <div className="min-w-0">
              <h2 className={`font-semibold ${
                verification.isValid
                  ? 'text-emerald-400'
                  : 'text-red-400'
              }`}>
                {verification.isValid
                  ? 'Audit chain verified'
                  : 'Audit chain integrity issue detected'}
              </h2>

              <p className="mt-1 text-sm text-slate-300">
                {verification.message}
              </p>

              <p className="mt-2 text-xs text-slate-400">
                Verified records: {
                  verification.verifiedRecordsCount ?? 0
                }
              </p>

              {verification.firstBrokenSequence != null && (
                <p className="mt-1 text-xs text-red-300">
                  First broken sequence: {
                    verification.firstBrokenSequence
                  }
                </p>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Summary */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <div className={panel}>
          <div className="flex items-center justify-between">
            <div>
              <p className="text-sm text-slate-400">
                Records retrieved
              </p>
              <p className="mt-2 text-3xl font-bold text-white">
                {records.length}
              </p>
            </div>

            <div className="rounded-xl bg-blue-400/10 p-3 text-blue-400">
              <Activity size={23} />
            </div>
          </div>
        </div>

        <div className={panel}>
          <div className="flex items-center justify-between">
            <div>
              <p className="text-sm text-slate-400">
                Latest sequence number
              </p>
              <p className="mt-2 text-3xl font-bold text-white">
                {records[0]?.sequenceNumber ?? '—'}
              </p>
            </div>

            <div className="rounded-xl bg-emerald-400/10 p-3 text-emerald-400">
              <ShieldCheck size={23} />
            </div>
          </div>
        </div>
      </div>

      {/* Audit records */}
      <section className={panel}>
        <div className="mb-5">
          <h2 className="text-lg font-semibold text-white">
            Recent audit records
          </h2>
          <p className="mt-1 text-sm text-slate-400">
            Latest recorded exchange events, newest first
          </p>
        </div>

        {loading ? (
          <div className="py-12 text-center">
            <RefreshCw
              className="mx-auto mb-3 animate-spin text-emerald-400"
              size={28}
            />
            <p className="text-sm text-slate-400">
              Loading audit records...
            </p>
          </div>
        ) : records.length === 0 ? (
          <div className="py-12 text-center">
            <Activity
              size={30}
              className="mx-auto mb-3 text-slate-600"
            />
            <p className="font-medium text-slate-300">
              No audit records available
            </p>
            <p className="mt-1 text-sm text-slate-500">
              Audit events will appear here when recorded.
            </p>
          </div>
        ) : (
          <>
            <div className="hidden grid-cols-12 gap-3 border-b border-slate-800 pb-3 text-xs font-semibold uppercase tracking-wider text-slate-500 md:grid">
              <span className="col-span-1">Sequence</span>
              <span className="col-span-2">Event</span>
              <span className="col-span-2">Actor</span>
              <span className="col-span-2">Timestamp</span>
              <span className="col-span-3">Current hash</span>
              <span className="col-span-2">Details</span>
            </div>

            <div>
              {records.map((record) => (
                <AuditRecord
                  key={record.id}
                  record={record}
                />
              ))}
            </div>
          </>
        )}

        <div className="mt-4 border-t border-slate-800 pt-4 text-xs text-slate-500">
          Showing up to 100 recent records.
        </div>
      </section>
    </div>
  )
}
