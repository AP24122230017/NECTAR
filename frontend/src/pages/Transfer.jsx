
import { useCallback, useEffect, useState } from 'react'
import {
  ArrowDownLeft,
  ArrowUpRight,
  RefreshCw,
  Send,
  ShieldAlert,
  ShieldCheck,
  LoaderCircle,
  UserRound,
  Wallet,
} from 'lucide-react'

import { useAuth } from '../context/AuthContext'
import { getWallet } from '../services/wallet'
import {
  resolveRecipient,
  createTransfer,
  getTransfers,
} from '../services/transfers'

import {
  buildCanonicalTransferPayload,
  signTransferPayload,
  generateTransferNonce,
  generateIdempotencyKey,
} from '../services/transferCrypto'

import { initializeTransferSigningKey } from '../services/transferKeyManager'

const cardClass =
  'rounded-2xl border border-white/[0.07] bg-[#101827] p-6'

function formatCHIX(value) {
  return Number(value ?? 0).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 8,
  })
}

function formatDate(value) {
  if (!value) return 'Date unavailable'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) return 'Date unavailable'

  return date.toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
  })
}

function getErrorMessage(error) {
  return (
    error.response?.data?.message ||
    error.message ||
    'Something went wrong. Please try again.'
  )
}

function normalizeAmount(value) {
  const trimmed = value.trim()

  if (!/^\d+(\.\d{1,8})?$/.test(trimmed)) {
    throw new Error(
      'Enter a valid amount with no more than 8 decimal places.',
    )
  }

  const [wholePart, decimalPart = ''] = trimmed.split('.')
  const normalizedWhole = wholePart.replace(/^0+(?=\d)/, '')

  if (normalizedWhole.length + 8 > 20) {
    throw new Error('Transfer amount exceeds the supported range.')
  }

  const amount = `${normalizedWhole}.${decimalPart.padEnd(8, '0')}`

  if (Number(amount) <= 0) {
    throw new Error('Transfer amount must be greater than zero.')
  }

  return amount
}

export default function Transfer() {
  const { user } = useAuth()

  const [keyStatus, setKeyStatus] = useState('CHECKING')
  const [keyMessage, setKeyMessage] = useState(
    'Checking your secure signing key...',
  )
  const [signingKey, setSigningKey] = useState(null)

  const [wallet, setWallet] = useState(null)
  const [transfers, setTransfers] = useState([])

  const [recipientInput, setRecipientInput] = useState('')
  const [recipient, setRecipient] = useState(null)
  const [amount, setAmount] = useState('')

  const [resolving, setResolving] = useState(false)
  const [sending, setSending] = useState(false)
  const [refreshing, setRefreshing] = useState(false)

  const [notice, setNotice] = useState(null)

  const isKeyReady =
    keyStatus === 'READY' || keyStatus === 'REGISTERED'

  const loadData = useCallback(async () => {
    const [walletResponse, transferResponse] = await Promise.all([
      getWallet(),
      getTransfers(),
    ])

    setWallet(walletResponse.wallet)
    setTransfers(transferResponse.transfers ?? [])
  }, [])

  useEffect(() => {
    let cancelled = false

    async function initialize() {
      if (!user?.id) return

      try {
        setKeyStatus('CHECKING')
        setKeyMessage('Checking your secure signing key...')

        const result = await initializeTransferSigningKey(user.id)

        if (cancelled) return

        setSigningKey(result.keyPair)
        setKeyStatus(result.status)
        setKeyMessage(result.message)
      } catch (error) {
        if (!cancelled) {
          setKeyStatus('ERROR')
          setKeyMessage(getErrorMessage(error))
        }
      }
    }

    initialize()

    return () => {
      cancelled = true
    }
  }, [user?.id])

  useEffect(() => {
    let cancelled = false

    async function loadInitialData() {
      try {
        const [walletResponse, transferResponse] = await Promise.all([
          getWallet(),
          getTransfers(),
        ])

        if (!cancelled) {
          setWallet(walletResponse.wallet)
          setTransfers(transferResponse.transfers ?? [])
        }
      } catch (error) {
        if (!cancelled) {
          setNotice({
            type: 'error',
            message: getErrorMessage(error),
          })
        }
      }
    }

    if (user?.id) loadInitialData()

    return () => {
      cancelled = true
    }
  }, [user?.id])

  async function handleRefresh() {
    setRefreshing(true)

    try {
      await loadData()
    } catch (error) {
      setNotice({
        type: 'error',
        message: getErrorMessage(error),
      })
    } finally {
      setRefreshing(false)
    }
  }

  async function handleResolveRecipient(event) {
    event.preventDefault()
    setNotice(null)
    setRecipient(null)

    if (!recipientInput.trim()) {
      setNotice({
        type: 'error',
        message: 'Enter a username or email address.',
      })
      return
    }

    setResolving(true)

    try {
      const response = await resolveRecipient(recipientInput)

      setRecipient(response.recipient)

      setNotice({
        type: 'success',
        message: 'Recipient verified successfully.',
      })
    } catch (error) {
      setNotice({
        type: 'error',
        message: getErrorMessage(error),
      })
    } finally {
      setResolving(false)
    }
  }

  async function handleSendTransfer(event) {
    event.preventDefault()
    setNotice(null)

    if (!isKeyReady || !signingKey?.privateKey) {
      setNotice({
        type: 'error',
        message: 'Your secure signing key is not ready.',
      })
      return
    }

    if (!recipient) {
      setNotice({
        type: 'error',
        message: 'Please verify the recipient first.',
      })
      return
    }

    let normalizedAmount

    try {
      normalizedAmount = normalizeAmount(amount)
    } catch (error) {
      setNotice({
        type: 'error',
        message: error.message,
      })
      return
    }

    const availableBalance = Number(wallet?.availableCHIX ?? 0)

    if (Number(normalizedAmount) > availableBalance) {
      setNotice({
        type: 'error',
        message: 'Insufficient available CHIX balance.',
      })
      return
    }

    const confirmed = window.confirm(
      `Confirm transfer of ${normalizedAmount} CHIX to ${recipient.username}?`,
    )

    if (!confirmed) return

    setSending(true)

    try {
      // Resolve the recipient again immediately before signing.
      const recipientResponse = await resolveRecipient(recipientInput)
      const verifiedRecipient = recipientResponse.recipient

      if (verifiedRecipient.id !== recipient.id) {
        throw new Error(
          'Recipient details changed. Please verify the recipient again.',
        )
      }

      const nonce = generateTransferNonce()
      const idempotencyKey = generateIdempotencyKey()

      // Use a whole-second timestamp to keep Java and JavaScript
      // representations identical.
      const expiryMilliseconds =
        Math.ceil((Date.now() + 5 * 60 * 1000) / 1000) * 1000

      const expiresAt = new Date(expiryMilliseconds)
        .toISOString()
        .replace('.000Z', 'Z')

      const canonicalPayload = buildCanonicalTransferPayload({
        senderUserId: user.id,
        recipientUserId: verifiedRecipient.id,
        amount: normalizedAmount,
        nonce,
        expiresAt,
      })

      const signature = await signTransferPayload(
        signingKey.privateKey,
        canonicalPayload,
      )

      const response = await createTransfer({
        recipient: recipientInput.trim(),
        amount: normalizedAmount,
        nonce,
        signature,
        idempotencyKey,
        expiresAt,
      })

      setNotice({
        type: 'success',
        message:
          response.message || 'CHIX transfer completed successfully.',
      })

      setAmount('')
      setRecipient(null)
      setRecipientInput('')

      await loadData()
    } catch (error) {
      setNotice({
        type: 'error',
        message: getErrorMessage(error),
      })
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-emerald-400">
            NECTAR Exchange
          </p>

          <h1 className="mt-2 text-3xl font-bold text-white">
            P2P Transfers
          </h1>

          <p className="mt-2 text-sm text-slate-400">
            Send and receive CHIX securely between NECTAR users.
          </p>
        </div>

        <button
          type="button"
          onClick={handleRefresh}
          disabled={refreshing}
          className="flex items-center gap-2 rounded-xl border border-white/10 bg-[#101827] px-4 py-2.5 text-sm text-slate-300 hover:bg-white/5 disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={refreshing ? 'animate-spin' : ''}
          />
          Refresh
        </button>
      </div>

      {/* Signing key status */}
      <section className={cardClass}>
        <h2 className="text-lg font-semibold text-white">
          Secure Transfer Setup
        </h2>

        <div className="mt-4 flex items-start gap-3 rounded-xl border border-white/[0.07] bg-[#080d18] p-4">
          {keyStatus === 'CHECKING' && (
            <LoaderCircle
              size={20}
              className="mt-0.5 animate-spin text-amber-400"
            />
          )}

          {isKeyReady && (
            <ShieldCheck
              size={20}
              className="mt-0.5 text-emerald-400"
            />
          )}

          {keyStatus === 'ERROR' && (
            <ShieldAlert
              size={20}
              className="mt-0.5 text-red-400"
            />
          )}

          <div>
            <p className="text-sm font-medium text-white">
              {keyStatus === 'CHECKING' && 'Checking signing key'}
              {keyStatus === 'READY' && 'Signing key verified'}
              {keyStatus === 'REGISTERED' && 'Signing key registered'}
              {keyStatus === 'ERROR' && 'Signing key verification failed'}
            </p>

            <p className="mt-1 text-sm text-slate-400">
              {keyMessage}
            </p>
          </div>
        </div>
      </section>

      {/* Balance */}
      <section className="grid gap-4 sm:grid-cols-2">
        <div className={cardClass}>
          <div className="flex items-center justify-between">
            <p className="text-sm text-slate-400">Available CHIX</p>
            <Wallet size={20} className="text-emerald-400" />
          </div>

          <p className="mt-3 text-3xl font-bold text-white">
            {wallet ? formatCHIX(wallet.availableCHIX) : '—'}
          </p>

          <p className="mt-2 text-xs text-slate-500">
            Your spendable CHIX balance
          </p>
        </div>

        <div className={cardClass}>
          <div className="flex items-center justify-between">
            <p className="text-sm text-slate-400">Reserved CHIX</p>
            <Wallet size={20} className="text-amber-400" />
          </div>

          <p className="mt-3 text-3xl font-bold text-white">
            {wallet ? formatCHIX(wallet.reservedCHIX) : '—'}
          </p>

          <p className="mt-2 text-xs text-slate-500">
            CHIX reserved for open orders
          </p>
        </div>
      </section>

      {/* Notifications */}
      {notice && (
        <div
          role="status"
          className={`rounded-xl border p-4 text-sm ${
            notice.type === 'success'
              ? 'border-emerald-500/20 bg-emerald-500/10 text-emerald-300'
              : 'border-red-500/20 bg-red-500/10 text-red-300'
          }`}
        >
          {notice.message}
        </div>
      )}

      {/* Send CHIX */}
      <section className={cardClass}>
        <div className="flex items-center gap-3">
          <div className="rounded-xl bg-emerald-500/10 p-3">
            <Send size={20} className="text-emerald-400" />
          </div>

          <div>
            <h2 className="text-lg font-semibold text-white">
              Send CHIX
            </h2>

            <p className="text-sm text-slate-400">
              Transfer CHIX to another NECTAR account.
            </p>
          </div>
        </div>

        <form onSubmit={handleResolveRecipient} className="mt-6 space-y-3">
          <label className="block text-sm font-medium text-slate-300">
            Recipient username or email
          </label>

          <div className="flex flex-col gap-3 sm:flex-row">
            <input
              type="text"
              value={recipientInput}
              onChange={(event) => {
                setRecipientInput(event.target.value)
                setRecipient(null)
              }}
              placeholder="Enter username or email"
              className="min-w-0 flex-1 rounded-xl border border-white/10 bg-[#080d18] px-4 py-3 text-sm text-white outline-none focus:border-emerald-500"
              disabled={!isKeyReady || sending}
            />

            <button
              type="submit"
              disabled={!isKeyReady || resolving || sending}
              className="rounded-xl bg-slate-700 px-5 py-3 text-sm font-semibold text-white hover:bg-slate-600 disabled:opacity-50"
            >
              {resolving ? 'Verifying...' : 'Verify Recipient'}
            </button>
          </div>
        </form>

        {recipient && (
          <div className="mt-4 flex items-center gap-3 rounded-xl border border-emerald-500/20 bg-emerald-500/5 p-4">
            <UserRound className="text-emerald-400" size={22} />

            <div>
              <p className="text-sm font-medium text-white">
                @{recipient.username}
              </p>

              <p className="text-xs text-emerald-400">
                Recipient verified · ID {recipient.id}
              </p>
            </div>
          </div>
        )}

        <form onSubmit={handleSendTransfer} className="mt-6 space-y-4">
          <div>
            <label className="mb-2 block text-sm font-medium text-slate-300">
              Amount (CHIX)
            </label>

            <input
              type="text"
              inputMode="decimal"
              value={amount}
              onChange={(event) => setAmount(event.target.value)}
              placeholder="0.00000000"
              disabled={!isKeyReady || sending || !recipient}
              className="w-full rounded-xl border border-white/10 bg-[#080d18] px-4 py-3 text-white outline-none focus:border-emerald-500 disabled:opacity-50"
            />

            <p className="mt-2 text-xs text-slate-500">
              Maximum 8 decimal places.
            </p>
          </div>

          <button
            type="submit"
            disabled={
              !isKeyReady ||
              !recipient ||
              !wallet ||
              sending ||
              Number(wallet.availableCHIX) <= 0
            }
            className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-500 px-5 py-3 font-semibold text-[#06120d] transition hover:bg-emerald-400 disabled:cursor-not-allowed disabled:opacity-40"
          >
            {sending ? (
              <>
                <LoaderCircle size={18} className="animate-spin" />
                Signing and processing...
              </>
            ) : (
              <>
                <Send size={18} />
                Send CHIX
              </>
            )}
          </button>
        </form>

        <p className="mt-4 text-xs leading-5 text-slate-500">
          Transfers are digitally signed using your browser-held private
          key. Transactions are irreversible once completed.
        </p>
      </section>

      {/* Transfer History */}
      <section className={cardClass}>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold text-white">
              Transfer History
            </h2>

            <p className="mt-1 text-sm text-slate-400">
              Your latest incoming and outgoing CHIX transfers.
            </p>
          </div>

          <span className="rounded-lg bg-white/5 px-3 py-1.5 text-xs text-slate-400">
            {transfers.length} records
          </span>
        </div>

        {transfers.length === 0 ? (
          <div className="py-12 text-center">
            <Wallet size={32} className="mx-auto text-slate-600" />

            <p className="mt-3 text-sm text-slate-400">
              No transfers found.
            </p>

            <p className="mt-1 text-xs text-slate-500">
              Your completed transfers will appear here.
            </p>
          </div>
        ) : (
          <div className="mt-5 space-y-3">
            {transfers.map((transfer) => {
              const isOutgoing =
                Number(transfer.senderUserId) === Number(user?.id)

              return (
                <div
                  key={transfer.id ?? transfer.transferId}
                  className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-white/[0.07] bg-[#080d18] p-4"
                >
                  <div className="flex min-w-0 items-center gap-3">
                    <div
                      className={`rounded-xl p-3 ${
                        isOutgoing
                          ? 'bg-red-500/10'
                          : 'bg-emerald-500/10'
                      }`}
                    >
                      {isOutgoing ? (
                        <ArrowUpRight
                          size={20}
                          className="text-red-400"
                        />
                      ) : (
                        <ArrowDownLeft
                          size={20}
                          className="text-emerald-400"
                        />
                      )}
                    </div>

                    <div className="min-w-0">
                      <p className="truncate text-sm font-medium text-white">
                        {isOutgoing
                          ? `Sent to ${transfer.recipientUsername ?? 'user'}`
                          : `Received from ${transfer.senderUsername ?? 'user'}`}
                      </p>

                      <p className="mt-1 text-xs text-slate-500">
                        {formatDate(
                          transfer.createdAt ?? transfer.created_at,
                        )}
                      </p>

                      <p className="mt-1 text-xs text-slate-500">
                        {transfer.status ?? 'COMPLETED'}
                      </p>
                    </div>
                  </div>

                  <p
                    className={`text-sm font-semibold ${
                      isOutgoing ? 'text-red-400' : 'text-emerald-400'
                    }`}
                  >
                    {isOutgoing ? '-' : '+'}
                    {formatCHIX(transfer.amount)} CHIX
                  </p>
                </div>
              )
            })}
          </div>
        )}
      </section>
    </div>
  )
}
