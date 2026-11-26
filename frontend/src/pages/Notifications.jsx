import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Bell,
  CheckCheck,
  Circle,
  ShieldCheck,
  Wallet,
  ArrowLeftRight,
  CandlestickChart,
  Bot,
  Info,
  RefreshCw,
  AlertCircle,
  Inbox,
} from 'lucide-react'

import {
  getNotifications,
  markNotificationAsRead,
  markAllNotificationsAsRead,
} from '../services/notifications'

const categoryConfig = {
  TRADE: {
    label: 'Trade',
    icon: CandlestickChart,
    color: 'text-emerald-400',
    background: 'bg-emerald-400/10',
  },
  ORDER: {
    label: 'Order',
    icon: CandlestickChart,
    color: 'text-blue-400',
    background: 'bg-blue-400/10',
  },
  WALLET: {
    label: 'Wallet',
    icon: Wallet,
    color: 'text-amber-400',
    background: 'bg-amber-400/10',
  },
  TRANSFER: {
    label: 'Transfer',
    icon: ArrowLeftRight,
    color: 'text-purple-400',
    background: 'bg-purple-400/10',
  },
  SECURITY: {
    label: 'Security',
    icon: ShieldCheck,
    color: 'text-red-400',
    background: 'bg-red-400/10',
  },
  SYSTEM: {
    label: 'System',
    icon: Bot,
    color: 'text-cyan-400',
    background: 'bg-cyan-400/10',
  },
}

const formatTime = (value) => {
  if (!value) return 'Recently'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) return 'Recently'

  return new Intl.DateTimeFormat('en-IN', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date)
}

export default function Notifications() {
  const [notifications, setNotifications] = useState([])
  const [activeFilter, setActiveFilter] = useState('ALL')
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [actionId, setActionId] = useState(null)
  const [markingAll, setMarkingAll] = useState(false)
  const [error, setError] = useState('')

  const loadNotifications = useCallback(async (showLoader = true) => {
    if (showLoader) setLoading(true)
    else setRefreshing(true)

    setError('')

    try {
      const response = await getNotifications(100)

      if (!response?.success) {
        throw new Error(response?.message || 'Unable to load notifications')
      }

      setNotifications(response.notifications || [])
    } catch (err) {
      setError(
        err.response?.data?.message ||
        err.message ||
        'Unable to load notifications.'
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    loadNotifications()
  }, [loadNotifications])

  const unreadCount = useMemo(
    () => notifications.filter((item) => !item.isRead).length,
    [notifications]
  )

  const filteredNotifications = useMemo(() => {
    if (activeFilter === 'UNREAD') {
      return notifications.filter((item) => !item.isRead)
    }

    if (activeFilter === 'READ') {
      return notifications.filter((item) => item.isRead)
    }

    return notifications
  }, [notifications, activeFilter])

  const handleMarkAsRead = async (notificationId) => {
    setActionId(notificationId)
    setError('')

    try {
      await markNotificationAsRead(notificationId)

      setNotifications((current) =>
        current.map((item) =>
          item.id === notificationId
            ? { ...item, isRead: true }
            : item
        )
      )
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Could not mark notification as read.'
      )
    } finally {
      setActionId(null)
    }
  }

  const handleMarkAllAsRead = async () => {
    if (unreadCount === 0) return

    setMarkingAll(true)
    setError('')

    try {
      const response = await markAllNotificationsAsRead()

      if (!response?.success) {
        throw new Error(response?.message || 'Unable to update notifications')
      }

      setNotifications((current) =>
        current.map((item) => ({ ...item, isRead: true }))
      )
    } catch (err) {
      setError(
        err.response?.data?.message ||
        err.message ||
        'Could not mark all notifications as read.'
      )
    } finally {
      setMarkingAll(false)
    }
  }

  const filters = [
    { id: 'ALL', label: 'All', count: notifications.length },
    { id: 'UNREAD', label: 'Unread', count: unreadCount },
    { id: 'READ', label: 'Read', count: notifications.length - unreadCount },
  ]

  return (
    <div className="mx-auto max-w-6xl space-y-7">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
            Account Activity
          </p>
          <h1 className="mt-2 text-3xl font-bold text-white">
            Notifications
          </h1>
          <p className="mt-2 text-sm text-slate-400">
            Stay updated with your exchange activity and account alerts.
          </p>
        </div>

        <div className="flex flex-wrap gap-3">
          <button
            onClick={() => loadNotifications(false)}
            disabled={refreshing || loading}
            className="flex items-center gap-2 rounded-xl border border-white/[0.08] px-4 py-2.5 text-sm text-slate-300 transition hover:bg-white/[0.05] disabled:opacity-50"
          >
            <RefreshCw size={16} className={refreshing ? 'animate-spin' : ''} />
            Refresh
          </button>

          <button
            onClick={handleMarkAllAsRead}
            disabled={unreadCount === 0 || markingAll || loading}
            className="flex items-center gap-2 rounded-xl bg-emerald-400 px-4 py-2.5 text-sm font-semibold text-[#07130f] transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-40"
          >
            <CheckCheck size={16} />
            {markingAll ? 'Updating...' : 'Mark all as read'}
          </button>
        </div>
      </div>

      <div className="grid gap-4 sm:grid-cols-3">
        <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
          <div className="flex items-center justify-between">
            <p className="text-sm text-slate-400">Total notifications</p>
            <Bell size={19} className="text-blue-400" />
          </div>
          <p className="mt-3 text-3xl font-bold text-white">
            {notifications.length}
          </p>
        </div>

        <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
          <div className="flex items-center justify-between">
            <p className="text-sm text-slate-400">Unread</p>
            <Circle size={19} className="text-emerald-400" />
          </div>
          <p className="mt-3 text-3xl font-bold text-emerald-400">
            {unreadCount}
          </p>
        </div>

        <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
          <div className="flex items-center justify-between">
            <p className="text-sm text-slate-400">Read</p>
            <CheckCheck size={19} className="text-purple-400" />
          </div>
          <p className="mt-3 text-3xl font-bold text-white">
            {notifications.length - unreadCount}
          </p>
        </div>
      </div>

      {error && (
        <div className="flex items-center gap-3 rounded-xl border border-red-400/20 bg-red-400/10 p-4 text-sm text-red-300">
          <AlertCircle size={18} />
          {error}
        </div>
      )}

      <div className="overflow-hidden rounded-2xl border border-white/[0.07] bg-[#101827]">
        <div className="flex flex-col justify-between gap-4 border-b border-white/[0.07] p-5 sm:flex-row sm:items-center">
          <div>
            <h2 className="font-semibold text-white">Activity feed</h2>
            <p className="mt-1 text-xs text-slate-500">
              Your latest account notifications
            </p>
          </div>

          <div className="flex gap-2">
            {filters.map((filter) => (
              <button
                key={filter.id}
                onClick={() => setActiveFilter(filter.id)}
                className={`rounded-lg px-3 py-2 text-xs font-medium transition ${
                  activeFilter === filter.id
                    ? 'bg-emerald-400/10 text-emerald-400'
                    : 'text-slate-400 hover:bg-white/[0.04] hover:text-white'
                }`}
              >
                {filter.label}
                <span className="ml-2 opacity-70">{filter.count}</span>
              </button>
            ))}
          </div>
        </div>

        {loading ? (
          <div className="space-y-4 p-6">
            {[1, 2, 3, 4].map((item) => (
              <div key={item} className="flex animate-pulse gap-4">
                <div className="h-11 w-11 rounded-xl bg-white/[0.06]" />
                <div className="flex-1 space-y-2 py-1">
                  <div className="h-3 w-1/3 rounded bg-white/[0.06]" />
                  <div className="h-3 w-3/4 rounded bg-white/[0.06]" />
                </div>
              </div>
            ))}
          </div>
        ) : filteredNotifications.length === 0 ? (
          <div className="flex flex-col items-center px-6 py-16 text-center">
            <div className="flex h-16 w-16 items-center justify-center rounded-2xl bg-white/[0.04]">
              <Inbox size={30} className="text-slate-500" />
            </div>
            <h3 className="mt-5 font-semibold text-white">
              {activeFilter === 'UNREAD'
                ? 'You are all caught up'
                : activeFilter === 'READ'
                  ? 'No read notifications'
                  : 'No notifications yet'}
            </h3>
            <p className="mt-2 max-w-sm text-sm text-slate-500">
              {activeFilter === 'UNREAD'
                ? 'There are no unread notifications at the moment.'
                : 'Your exchange activity and account alerts will appear here.'}
            </p>
          </div>
        ) : (
          <div className="divide-y divide-white/[0.05]">
            {filteredNotifications.map((notification) => {
              const config =
                categoryConfig[notification.category] || {
                  label: notification.category || 'General',
                  icon: Info,
                  color: 'text-slate-400',
                  background: 'bg-white/[0.05]',
                }

              const Icon = config.icon

              return (
                <div
                  key={notification.id}
                  className={`flex gap-4 p-5 transition hover:bg-white/[0.02] sm:p-6 ${
                    !notification.isRead ? 'bg-emerald-400/[0.025]' : ''
                  }`}
                >
                  <div
                    className={`flex h-11 w-11 shrink-0 items-center justify-center rounded-xl ${config.background} ${config.color}`}
                  >
                    <Icon size={20} />
                  </div>

                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className="font-semibold text-white">
                        {notification.title}
                      </h3>
                      {!notification.isRead && (
                        <span className="h-2 w-2 rounded-full bg-emerald-400" />
                      )}
                    </div>

                    <p className="mt-1 text-sm leading-6 text-slate-400">
                      {notification.message}
                    </p>

                    <div className="mt-3 flex flex-wrap items-center gap-3">
                      <span className={`rounded-md px-2 py-1 text-[10px] font-semibold uppercase tracking-wider ${config.background} ${config.color}`}>
                        {config.label}
                      </span>
                      <span className="text-xs text-slate-500">
                        {formatTime(notification.createdAt)}
                      </span>
                    </div>
                  </div>

                  {!notification.isRead && (
                    <button
                      onClick={() => handleMarkAsRead(notification.id)}
                      disabled={actionId === notification.id}
                      className="shrink-0 self-center rounded-lg border border-white/[0.08] px-3 py-2 text-xs text-slate-400 transition hover:border-emerald-400/30 hover:text-emerald-400 disabled:opacity-50"
                    >
                      {actionId === notification.id ? 'Saving...' : 'Mark read'}
                    </button>
                  )}
                </div>
              )
            })}
          </div>
        )}
      </div>
    </div>
  )
}
