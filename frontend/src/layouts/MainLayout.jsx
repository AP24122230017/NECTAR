
import { useEffect, useState } from 'react'
import { NavLink, Outlet, useNavigate } from 'react-router-dom'
import {
  LayoutDashboard,
  CandlestickChart,
  Wallet,
  ArrowLeftRight,
  BriefcaseBusiness,
  BrainCircuit,
  Bot,
  ShieldCheck,
  ScrollText,
  LogOut,
  Menu,
  X,
  Bell,
  ChevronDown,
} from 'lucide-react'

import { useAuth } from '../context/AuthContext'
import { getUnreadNotificationCount } from '../services/notifications'

const navigation = [
  { name: 'Dashboard', path: '/', icon: LayoutDashboard },
  { name: 'Trading', path: '/trading', icon: CandlestickChart },
  { name: 'Wallet & Ledger', path: '/wallet', icon: Wallet },
  { name: 'P2P Transfers', path: '/transfers', icon: ArrowLeftRight },
  { name: 'Portfolio', path: '/portfolio', icon: BriefcaseBusiness },
  { name: 'Notifications', path: '/notifications', icon: Bell },
  { name: 'AI Insights', path: '/ai-insights', icon: BrainCircuit },
  { name: 'Trading Bots', path: '/bots', icon: Bot, adminOnly: true },
  {
    name: 'Administration',
    path: '/admin',
    icon: ShieldCheck,
    adminOnly: true,
  },
  {
    name: 'Audit Trail',
    path: '/audit-trail',
    icon: ScrollText,
    adminOnly: true,
  },
]

export default function MainLayout() {
  const { user, signOut } = useAuth()
  const navigate = useNavigate()

  const [sidebarOpen, setSidebarOpen] = useState(false)
  const [unreadCount, setUnreadCount] = useState(0)

  useEffect(() => {
    let active = true

    const loadUnreadCount = async () => {
      try {
        const response = await getUnreadNotificationCount()

        if (active) {
          setUnreadCount(response.unreadCount || 0)
        }
      } catch {
        // Keep the layout usable if notifications are unavailable.
      }
    }

    loadUnreadCount()

    const intervalId = setInterval(loadUnreadCount, 30000)

    return () => {
      active = false
      clearInterval(intervalId)
    }
  }, [])

  const handleLogout = async () => {
    await signOut()
    navigate('/login', { replace: true })
  }

  const visibleNavigation = navigation.filter(
    (item) => !item.adminOnly || user?.role === 'ADMIN',
  )

  return (
    <div className="min-h-screen bg-[#080d18] text-slate-200">

      {sidebarOpen && (
        <button
          aria-label="Close sidebar"
          onClick={() => setSidebarOpen(false)}
          className="fixed inset-0 z-40 bg-black/60 lg:hidden"
        />
      )}

      <aside
        className={`fixed inset-y-0 left-0 z-50 flex w-64 flex-col border-r border-white/[0.07] bg-[#0d1422] transition-transform duration-300 lg:translate-x-0 ${
          sidebarOpen ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        {/* NECTAR Logo */}
        <div className="flex items-center justify-between border-b border-white/[0.07] px-4 py-4">
          <div className="flex flex-1 justify-center">
            <div className="rounded-xl bg-[#f5f2e9] px-2 py-1 shadow-lg shadow-black/20">
              <img
                src="/images/nectar-logo.png"
                alt="NECTAR Digital Exchange"
                className="h-auto w-32 object-contain"
              />
            </div>
          </div>

          <button
            onClick={() => setSidebarOpen(false)}
            className="ml-2 text-slate-400 transition hover:text-white lg:hidden"
            aria-label="Close navigation"
          >
            <X size={20} />
          </button>
        </div>

        {/* Navigation */}
        <div className="px-4 pt-7">
          <p className="mb-3 px-3 text-[10px] font-semibold uppercase tracking-[0.2em] text-slate-500">
            Workspace
          </p>

          <nav className="space-y-1">
            {visibleNavigation.map((item) => {
              const Icon = item.icon

              return (
                <NavLink
                  key={item.path}
                  to={item.path}
                  end={item.path === '/'}
                  onClick={() => setSidebarOpen(false)}
                  className={({ isActive }) =>
                    `flex items-center gap-3 rounded-xl px-3 py-3 text-sm font-medium transition ${
                      isActive
                        ? 'bg-emerald-400/10 text-emerald-400'
                        : 'text-slate-400 hover:bg-white/[0.04] hover:text-white'
                    }`
                  }
                >
                  <Icon size={19} />
                  {item.name}
                </NavLink>
              )
            })}
          </nav>
        </div>

        {/* Sidebar footer */}
        <div className="mt-auto p-4">
          <div className="mb-4 rounded-xl border border-emerald-400/10 bg-emerald-400/[0.05] p-4">
            <div className="flex items-center gap-2 text-xs font-semibold text-emerald-400">
              <span className="h-2 w-2 rounded-full bg-emerald-400" />
              SIMULATION MODE
            </div>

            <p className="mt-2 text-xs leading-5 text-slate-500">
              Educational exchange environment. No real funds involved.
            </p>
          </div>

          <button
            onClick={handleLogout}
            className="flex w-full items-center gap-3 rounded-xl px-3 py-3 text-sm text-slate-400 transition hover:bg-red-400/10 hover:text-red-400"
          >
            <LogOut size={18} />
            Sign out
          </button>
        </div>
      </aside>

      {/* Main content */}
      <div className="min-h-screen lg:pl-64">

        {/* Header */}
        <header className="sticky top-0 z-30 flex h-20 items-center justify-between border-b border-white/[0.07] bg-[#080d18]/90 px-5 backdrop-blur-xl sm:px-8">

          <div className="flex items-center gap-4">
            <button
              onClick={() => setSidebarOpen(true)}
              className="text-slate-400 hover:text-white lg:hidden"
              aria-label="Open navigation"
            >
              <Menu size={23} />
            </button>

            <div>
              <p className="text-sm font-semibold text-white">
                Welcome, {user?.username || 'Trader'}
              </p>

              <p className="text-xs text-slate-500">
                Your exchange workspace
              </p>
            </div>
          </div>

          <div className="flex items-center gap-4">

            <div className="hidden items-center gap-2 rounded-full border border-emerald-400/10 bg-emerald-400/[0.05] px-3 py-2 text-xs text-emerald-400 sm:flex">
              <span className="h-2 w-2 rounded-full bg-emerald-400" />
              Exchange environment
            </div>

            {/* Notifications */}
            <button
              onClick={() => navigate('/notifications')}
              className="relative rounded-xl border border-white/[0.08] p-2.5 text-slate-400 hover:bg-white/[0.04] hover:text-white"
              aria-label={`Notifications${unreadCount > 0 ? `, ${unreadCount} unread` : ''}`}
              title="Notifications"
            >
              <Bell size={19} />

              {unreadCount > 0 && (
                <span className="absolute -right-1 -top-1 flex h-5 min-w-5 items-center justify-center rounded-full bg-red-500 px-1 text-[10px] font-bold text-white">
                  {unreadCount > 99 ? '99+' : unreadCount}
                </span>
              )}
            </button>

            {/* User information */}
            <div className="hidden items-center gap-3 border-l border-white/[0.08] pl-4 sm:flex">
              <div className="flex h-9 w-9 items-center justify-center rounded-full bg-emerald-400/15 font-semibold text-emerald-400">
                {user?.username?.charAt(0)?.toUpperCase() || 'U'}
              </div>

              <div>
                <p className="text-sm font-medium text-white">
                  {user?.username}
                </p>

                <p className="text-[10px] uppercase tracking-wider text-slate-500">
                  {user?.role}
                </p>
              </div>

              <ChevronDown size={15} className="text-slate-500" />
            </div>

          </div>
        </header>

        {/* Page content */}
        <main className="p-5 sm:p-8">
          <Outlet />
        </main>

      </div>
    </div>
  )
}
