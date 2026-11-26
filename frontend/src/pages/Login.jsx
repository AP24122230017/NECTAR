
import { useState } from 'react'
import { Eye, EyeOff, ShieldCheck, ArrowRight, LockKeyhole, UserPlus } from 'lucide-react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'

export default function Login() {
  const navigate = useNavigate()
  const { signIn, signUp, complete2FA } = useAuth()

  const [mode, setMode] = useState('login')
  const [username, setUsername] = useState('')
  const [email, setEmail] = useState('')
  const [identifier, setIdentifier] = useState('')
  const [password, setPassword] = useState('')
  const [code, setCode] = useState('')
  const [preAuthToken, setPreAuthToken] = useState('')
  const [requires2FA, setRequires2FA] = useState(false)
  const [showPassword, setShowPassword] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  const handleLogin = async (event) => {
    event.preventDefault()
    setError('')
    setLoading(true)

    try {
      const response = await signIn(identifier.trim(), password)

      if (response.requires2FA) {
        setPreAuthToken(response.preAuthToken)
        setRequires2FA(true)
      } else {
        navigate('/', { replace: true })
      }
    } catch (err) {
      setError(
        err.response?.data?.message || 'Login failed. Please check your credentials.',
      )
    } finally {
      setLoading(false)
    }
  }

  const handleRegister = async (event) => {
    event.preventDefault()
    setError('')
    setLoading(true)

    try {
      await signUp({
        username: username.trim(),
        email: email.trim(),
        password,
      })
      navigate('/', { replace: true })
    } catch (err) {
      setError(
        err.response?.data?.message || 'Registration failed. Please check your details and try again.',
      )
    } finally {
      setLoading(false)
    }
  }

  const handleVerify2FA = async (event) => {
    event.preventDefault()
    setError('')
    setLoading(true)

    try {
      await complete2FA(preAuthToken, code.trim())
      navigate('/', { replace: true })
    } catch (err) {
      setError(
        err.response?.data?.message || 'Invalid verification code. Try again.',
      )
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="relative flex min-h-screen items-center justify-center overflow-hidden bg-[#080d18] px-4 py-10 text-white">
      <div className="pointer-events-none absolute -left-40 -top-40 h-96 w-96 rounded-full bg-emerald-500/10 blur-[120px]" />
      <div className="pointer-events-none absolute -bottom-40 -right-40 h-96 w-96 rounded-full bg-blue-500/10 blur-[120px]" />

      <div className="relative grid w-full max-w-5xl overflow-hidden rounded-3xl border border-white/10 bg-[#101827] shadow-2xl md:grid-cols-2">

        {/* Branding section */}
        <section className="hidden flex-col justify-between border-r border-white/10 bg-gradient-to-br from-[#142b2b] via-[#10202b] to-[#111827] p-12 md:flex">
          <div>
            <div className="inline-flex items-center justify-center rounded-2xl bg-[#f5f2e9] p-3 shadow-lg shadow-black/20">
              <img
                src="/images/nectar-logo.png"
                alt="NECTAR Digital Exchange"
                className="h-auto w-64 object-contain"
              />
            </div>

            <div className="mt-20">
              <p className="text-sm font-semibold uppercase tracking-[0.25em] text-emerald-400">
                Digital Asset Exchange
              </p>

              <h1 className="mt-5 text-5xl font-bold leading-tight">
                Trade smarter.
                <br />
                Stay in control.
              </h1>

              <p className="mt-6 max-w-sm leading-7 text-slate-400">
                Explore a secure simulated trading environment built for
                transparent markets and intelligent decisions.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-3 text-sm text-slate-500">
            <ShieldCheck size={18} className="text-emerald-400" />
            Secure authentication and account protection
          </div>
        </section>

        {/* Login section */}
        <section className="flex items-center justify-center p-7 sm:p-12">
          <div className="w-full max-w-sm">

            {/* Mobile branding */}
            <div className="mb-8 flex justify-center md:hidden">
              <div className="rounded-2xl bg-[#f5f2e9] p-2 shadow-lg shadow-black/20">
                <img
                  src="/images/nectar-logo.png"
                  alt="NECTAR Digital Exchange"
                  className="h-auto w-52 object-contain"
                />
              </div>
            </div>

            <div className="mb-8">
              <div className="mb-5 flex h-12 w-12 items-center justify-center rounded-xl border border-emerald-400/20 bg-emerald-400/10 text-emerald-400">
                {requires2FA ? <ShieldCheck size={23} /> : mode === 'register' ? <UserPlus size={23} /> : <LockKeyhole size={23} />}
              </div>

              <h2 className="text-3xl font-bold">
                {requires2FA ? 'Verify your identity' : mode === 'register' ? 'Create your account' : 'Welcome back'}
              </h2>

              <p className="mt-2 text-sm leading-6 text-slate-400">
                {requires2FA
                  ? 'Enter the authentication code from your authenticator app.'
                  : mode === 'register'
                    ? 'Register a new account to start using the NECTAR exchange simulator.'
                    : 'Sign in to access your NECTAR exchange account.'}
              </p>
            </div>

            {error && (
              <div className="mb-5 rounded-xl border border-red-500/20 bg-red-500/10 px-4 py-3 text-sm text-red-300">
                {error}
              </div>
            )}

            {!requires2FA ? (
              <form onSubmit={mode === 'register' ? handleRegister : handleLogin} className="space-y-5">
                {mode === 'register' && (
                  <>
                    <div>
                      <label className="mb-2 block text-sm font-medium text-slate-300">Username</label>
                      <input
                        type="text"
                        value={username}
                        onChange={(e) => setUsername(e.target.value)}
                        placeholder="Choose a username"
                        autoComplete="username"
                        minLength={3}
                        maxLength={50}
                        pattern="[A-Za-z0-9_]{3,50}"
                        title="Use 3–50 letters, numbers or underscores."
                        required
                        className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3.5 text-sm outline-none transition placeholder:text-slate-600 focus:border-emerald-400"
                      />
                    </div>
                    <div>
                      <label className="mb-2 block text-sm font-medium text-slate-300">Email address</label>
                      <input
                        type="email"
                        value={email}
                        onChange={(e) => setEmail(e.target.value)}
                        placeholder="Enter your email address"
                        autoComplete="email"
                        maxLength={255}
                        required
                        className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3.5 text-sm outline-none transition placeholder:text-slate-600 focus:border-emerald-400"
                      />
                    </div>
                  </>
                )}
                {mode === 'login' && (
                  <div>
                    <label className="mb-2 block text-sm font-medium text-slate-300">
                      Username or email
                    </label>

                    <input
                      type="text"
                      value={identifier}
                      onChange={(e) => setIdentifier(e.target.value)}
                      placeholder="Enter your username or email"
                      autoComplete="username"
                      required
                      className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3.5 text-sm outline-none transition placeholder:text-slate-600 focus:border-emerald-400"
                    />
                  </div>
                )}

                <div>
                  <label className="mb-2 block text-sm font-medium text-slate-300">
                    Password
                  </label>

                  <div className="relative">
                    <input
                      type={showPassword ? 'text' : 'password'}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder={mode === 'register' ? 'Create a password' : 'Enter your password'}
                      autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                      required
                      className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3.5 pr-12 text-sm outline-none transition placeholder:text-slate-600 focus:border-emerald-400"
                    />

                    <button
                      type="button"
                      onClick={() => setShowPassword(!showPassword)}
                      className="absolute right-4 top-1/2 -translate-y-1/2 text-slate-500 hover:text-white"
                      aria-label={showPassword ? 'Hide password' : 'Show password'}
                    >
                      {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
                    </button>
                  </div>
                </div>

                <button
                  type="submit"
                  disabled={loading}
                  className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-400 py-3.5 font-semibold text-[#07130f] transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {loading
                    ? mode === 'register' ? 'Creating account...' : 'Signing in...'
                    : mode === 'register' ? 'Create account' : 'Sign in'}
                  {!loading && <ArrowRight size={18} />}
                </button>

                <p className="text-center text-sm text-slate-400">
                  {mode === 'register' ? 'Already registered?' : 'New to NECTAR?'}{' '}
                  <button
                    type="button"
                    onClick={() => {
                      setMode(mode === 'register' ? 'login' : 'register')
                      setError('')
                    }}
                    className="font-semibold text-emerald-400 transition hover:text-emerald-300"
                  >
                    {mode === 'register' ? 'Sign in' : 'Register user'}
                  </button>
                </p>
              </form>
            ) : (
              <form onSubmit={handleVerify2FA} className="space-y-5">
                <div>
                  <label className="mb-2 block text-sm font-medium text-slate-300">
                    Authentication code
                  </label>

                  <input
                    type="text"
                    inputMode="numeric"
                    autoComplete="one-time-code"
                    maxLength={6}
                    value={code}
                    onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                    placeholder="Enter 6-digit code"
                    required
                    className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-4 text-center text-2xl tracking-[0.5em] outline-none transition placeholder:text-slate-600 focus:border-emerald-400"
                  />
                </div>

                <button
                  type="submit"
                  disabled={loading || code.length !== 6}
                  className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-400 py-3.5 font-semibold text-[#07130f] transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {loading ? 'Verifying...' : 'Verify and continue'}
                  {!loading && <ArrowRight size={18} />}
                </button>

                <button
                  type="button"
                  onClick={() => {
                    setRequires2FA(false)
                    setCode('')
                    setPreAuthToken('')
                    setError('')
                  }}
                  className="w-full text-sm text-slate-400 transition hover:text-white"
                >
                  Back to login
                </button>
              </form>
            )}

            <p className="mt-8 text-center text-xs leading-5 text-slate-500">
              NECTAR is an educational cryptocurrency exchange simulator.
              No real money or cryptocurrency is involved.
            </p>
          </div>
        </section>
      </div>
    </div>
  )
}
