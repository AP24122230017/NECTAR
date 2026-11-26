
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './context/AuthContext'
import Login from './pages/Login'
import MainLayout from './layouts/MainLayout'
import Dashboard from './pages/Dashboard'
import Trading from './pages/Trading'
import Wallet from './pages/Wallet'
import Transfer from './pages/Transfer'
import Portfolio from './pages/Portfolio'
import AIInsights from './pages/AIInsights'
import Bots from './pages/Bots'
import Admin from './pages/Admin'
import Notifications from './pages/Notifications'
import AuditTrail from './pages/AuditTrail'

function LoadingScreen() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-[#080d18]">
      <div className="text-center">
        <div className="mx-auto h-10 w-10 animate-spin rounded-full border-2 border-slate-700 border-t-emerald-400" />
        <p className="mt-4 text-sm text-slate-400">Loading NECTAR...</p>
      </div>
    </div>
  )
}

function ProtectedRoute({ children }) {
  const { user, loading } = useAuth()

  if (loading) return <LoadingScreen />
  if (!user) return <Navigate to="/login" replace />

  return children
}

function PublicRoute({ children }) {
  const { user, loading } = useAuth()

  if (loading) return <LoadingScreen />
  if (user) return <Navigate to="/" replace />

  return children
}

function AdminOnlyRoute({ children }) {
  const { user, loading } = useAuth()

  if (loading) return <LoadingScreen />
  if (user?.role !== 'ADMIN') return <Navigate to="/" replace />

  return children
}

function PagePlaceholder({ title }) {
  return (
    <div className="space-y-3">
      <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
        NECTAR Exchange
      </p>
      <h1 className="text-3xl font-bold text-white">{title}</h1>
      <div className="rounded-2xl border border-white/[0.07] bg-[#101827] p-8">
        <p className="text-sm text-slate-400">
          This section will be implemented in the next development steps.
        </p>
      </div>
    </div>
  )
}

// function Admin() {
//   const { user } = useAuth()

//   if (user?.role !== 'ADMIN') {
//     return <Navigate to="/" replace />
//   }

//   return <PagePlaceholder title="Administration" />
// }

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route
          path="/login"
          element={
            <PublicRoute>
              <Login />
            </PublicRoute>
          }
        />

        <Route
          element={
            <ProtectedRoute>
              <MainLayout />
            </ProtectedRoute>
          }
        >
          <Route index element={<Dashboard />} />
          <Route path="trading" element={<Trading />} />
          <Route path="wallet" element={<Wallet />} />
          <Route path="transfers" element={<Transfer />} />
          <Route path="portfolio" element={<Portfolio />} />
          <Route path="notifications" element={<Notifications />} />
          <Route path="ai-insights" element={<AIInsights />} />
          <Route
            path="bots"
            element={
              <AdminOnlyRoute>
                <Bots />
              </AdminOnlyRoute>
            }
          />
          <Route path="admin" element={<Admin />} />
          <Route path="audit-trail" element={<AuditTrail />} />
        </Route>

        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  )
}



