
import { useCallback, useEffect, useState } from 'react'
import { RefreshCw, XCircle, Clock, History, Loader2 } from 'lucide-react'

import {
  getOpenOrders,
  getOrderHistory,
  cancelOrder,
} from '../services/trading'

const currency = (value) => {
  if (value == null) return 'Market'

  return `₹${Number(value).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`
}

const quantity = (value) =>
  Number(value ?? 0).toLocaleString('en-IN', {
    maximumFractionDigits: 8,
  })

const dateTime = (value) => {
  if (!value) return '—'

  const date = new Date(value)

  return Number.isNaN(date.getTime())
    ? '—'
    : date.toLocaleString('en-IN')
}

function StatusBadge({ status }) {
  const styles = {
    OPEN: 'bg-blue-500/10 text-blue-400',
    PARTIALLY_FILLED: 'bg-amber-500/10 text-amber-400',
    FILLED: 'bg-emerald-500/10 text-emerald-400',
    CANCELLED: 'bg-slate-500/10 text-slate-400',
    REJECTED: 'bg-red-500/10 text-red-400',
  }

  return (
    <span
      className={`rounded-full px-2.5 py-1 text-xs font-medium ${
        styles[status] || 'bg-slate-500/10 text-slate-400'
      }`}
    >
      {(status || 'UNKNOWN').replaceAll('_', ' ')}
    </span>
  )
}

export default function OrderManagement({ onOrdersChanged }) {
  const [activeTab, setActiveTab] = useState('OPEN')
  const [openOrders, setOpenOrders] = useState([])
  const [history, setHistory] = useState([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [cancellingId, setCancellingId] = useState(null)
  const [error, setError] = useState('')
  const [success, setSuccess] = useState('')

  const loadOrders = useCallback(async (showRefresh = false) => {
    if (showRefresh) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')

    try {
      const [openData, historyData] = await Promise.all([
        getOpenOrders(),
        getOrderHistory(),
      ])

      setOpenOrders(openData.orders ?? [])
      setHistory(historyData.orders ?? [])
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Unable to load your orders.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadOrders()
  }, [loadOrders])

  const handleCancel = async (orderId) => {
    const confirmed = window.confirm(
      `Are you sure you want to cancel order #${orderId}?`,
    )

    if (!confirmed) return

    setCancellingId(orderId)
    setError('')
    setSuccess('')

    try {
      const response = await cancelOrder(orderId)

      setSuccess(response.message || 'Order cancelled successfully.')

      await loadOrders(true)

      if (onOrdersChanged) {
        await onOrdersChanged()
      }
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Unable to cancel this order.',
      )
    } finally {
      setCancellingId(null)
    }
  }

  const displayedOrders =
    activeTab === 'OPEN' ? openOrders : history

  return (
    <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold text-white">
            Your Orders
          </h2>
          <p className="mt-1 text-sm text-slate-400">
            Manage your orders and view their status.
          </p>
        </div>

        <button
          type="button"
          onClick={() => loadOrders(true)}
          disabled={refreshing}
          className="flex items-center gap-2 rounded-lg border border-white/10 px-3 py-2 text-sm text-slate-300 hover:bg-white/[0.05] disabled:opacity-50"
        >
          {refreshing ? (
            <Loader2 size={15} className="animate-spin" />
          ) : (
            <RefreshCw size={15} />
          )}
          Refresh
        </button>
      </div>

      <div className="mb-5 flex gap-2 border-b border-white/[0.07]">
        <button
          type="button"
          onClick={() => setActiveTab('OPEN')}
          className={`flex items-center gap-2 border-b-2 px-4 py-3 text-sm ${
            activeTab === 'OPEN'
              ? 'border-emerald-400 text-emerald-400'
              : 'border-transparent text-slate-400 hover:text-white'
          }`}
        >
          <Clock size={15} />
          Open Orders ({openOrders.length})
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('HISTORY')}
          className={`flex items-center gap-2 border-b-2 px-4 py-3 text-sm ${
            activeTab === 'HISTORY'
              ? 'border-emerald-400 text-emerald-400'
              : 'border-transparent text-slate-400 hover:text-white'
          }`}
        >
          <History size={15} />
          Order History ({history.length})
        </button>
      </div>

      {error && (
        <div className="mb-4 rounded-lg border border-red-500/20 bg-red-500/10 p-3 text-sm text-red-300">
          {error}
        </div>
      )}

      {success && (
        <div className="mb-4 rounded-lg border border-emerald-500/20 bg-emerald-500/10 p-3 text-sm text-emerald-300">
          {success}
        </div>
      )}

      {loading ? (
        <div className="flex items-center justify-center py-12 text-sm text-slate-400">
          <Loader2 size={18} className="mr-2 animate-spin" />
          Loading orders...
        </div>
      ) : displayedOrders.length === 0 ? (
        <div className="py-12 text-center">
          <History
            size={30}
            className="mx-auto mb-3 text-slate-600"
          />
          <p className="text-sm text-slate-400">
            {activeTab === 'OPEN'
              ? 'You have no open orders.'
              : 'No order history available.'}
          </p>
        </div>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[850px] text-left">
            <thead>
              <tr className="border-b border-white/[0.07] text-xs text-slate-500">
                <th className="px-3 py-3 font-medium">Order ID</th>
                <th className="px-3 py-3 font-medium">Side</th>
                <th className="px-3 py-3 font-medium">Type</th>
                <th className="px-3 py-3 font-medium">Price</th>
                <th className="px-3 py-3 font-medium">Quantity</th>
                <th className="px-3 py-3 font-medium">Remaining</th>
                <th className="px-3 py-3 font-medium">Status</th>
                <th className="px-3 py-3 font-medium">Created</th>
                {activeTab === 'OPEN' && (
                  <th className="px-3 py-3 text-right font-medium">
                    Action
                  </th>
                )}
              </tr>
            </thead>

            <tbody>
              {displayedOrders.map((order) => {
                const canCancel = [
                  'OPEN',
                  'PARTIALLY_FILLED',
                ].includes(order.status)

                return (
                  <tr
                    key={order.id}
                    className="border-b border-white/[0.04] text-sm last:border-0"
                  >
                    <td className="px-3 py-4 text-slate-300">
                      #{order.id}
                    </td>

                    <td
                      className={`px-3 py-4 font-semibold ${
                        order.side === 'BUY'
                          ? 'text-emerald-400'
                          : 'text-red-400'
                      }`}
                    >
                      {order.side}
                    </td>

                    <td className="px-3 py-4 text-slate-300">
                      {order.type}
                    </td>

                    <td className="px-3 py-4 text-slate-300">
                      {currency(order.limitPrice)}
                    </td>

                    <td className="px-3 py-4 text-slate-300">
                      {quantity(order.originalQuantity)}
                    </td>

                    <td className="px-3 py-4 text-slate-300">
                      {quantity(order.remainingQuantity)}
                    </td>

                    <td className="px-3 py-4">
                      <StatusBadge status={order.status} />
                    </td>

                    <td className="px-3 py-4 text-xs text-slate-400">
                      {dateTime(order.createdAt)}
                    </td>

                    {activeTab === 'OPEN' && (
                      <td className="px-3 py-4 text-right">
                        {canCancel && (
                          <button
                            type="button"
                            onClick={() => handleCancel(order.id)}
                            disabled={cancellingId === order.id}
                            className="inline-flex items-center gap-1.5 rounded-lg border border-red-500/20 px-3 py-2 text-xs text-red-400 hover:bg-red-500/10 disabled:opacity-50"
                          >
                            {cancellingId === order.id ? (
                              <Loader2
                                size={13}
                                className="animate-spin"
                              />
                            ) : (
                              <XCircle size={13} />
                            )}
                            Cancel
                          </button>
                        )}
                      </td>
                    )}
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
