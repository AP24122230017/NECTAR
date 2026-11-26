
import { useState } from 'react'
import { ArrowDown, ArrowUp, Loader2 } from 'lucide-react'
import { placeOrder } from '../services/trading'

const currency = (value) =>
  `₹${Number(value || 0).toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`

export default function OrderForm({ ticker, portfolio, onOrderPlaced }) {
  const [side, setSide] = useState('BUY')
  const [type, setType] = useState('LIMIT')
  const [quantity, setQuantity] = useState('')
  const [price, setPrice] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState('')
  const [success, setSuccess] = useState('')

  const estimatedPrice =
    type === 'LIMIT'
      ? Number(price)
      : Number(ticker?.lastPrice || 0)

  const estimatedValue =
    Number(quantity || 0) * estimatedPrice

  const resetMessages = () => {
    setError('')
    setSuccess('')
  }

  const handleSubmit = async (event) => {
    event.preventDefault()
    resetMessages()

    const qty = Number(quantity)
    const limitPrice = Number(price)

    if (!quantity || !Number.isFinite(qty) || qty <= 0) {
      setError('Enter a valid positive quantity.')
      return
    }

    if (quantity.includes('e') || quantity.includes('E')) {
      setError('Scientific notation is not supported.')
      return
    }

    if (quantity.split('.')[1]?.length > 8) {
      setError('Quantity supports at most 8 decimal places.')
      return
    }

    if (type === 'LIMIT') {
      if (!price || !Number.isFinite(limitPrice) || limitPrice <= 0) {
        setError('Enter a valid positive limit price.')
        return
      }

      if (price.includes('e') || price.includes('E')) {
        setError('Scientific notation is not supported.')
        return
      }

      if (price.split('.')[1]?.length > 8) {
        setError('Price supports at most 8 decimal places.')
        return
      }
    }

    setSubmitting(true)

    try {
      const orderData = {
        side,
        type,
        quantity: quantity.trim(),
      }

      if (type === 'LIMIT') {
        orderData.price = price.trim()
      }

      const response = await placeOrder(orderData)

      const order = response.order

      setSuccess(
        `${response.message}. Order #${order.id} — ${order.status}.`,
      )

      setQuantity('')
      setPrice('')

      if (onOrderPlaced) {
        await onOrderPlaced()
      }
    } catch (err) {
      setError(
        err.response?.data?.message ||
        'Unable to place order. Please try again.',
      )
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="rounded-2xl border border-white/[0.07] bg-[#101827] p-5">
      <div className="mb-5">
        <h2 className="text-lg font-semibold text-white">
          Place Order
        </h2>
        <p className="mt-1 text-sm text-slate-400">
          CHIX / INR
        </p>
      </div>

      <div className="mb-5 grid grid-cols-2 gap-2">
        <button
          type="button"
          onClick={() => {
            setSide('BUY')
            resetMessages()
          }}
          className={`flex items-center justify-center gap-2 rounded-xl py-3 text-sm font-semibold transition ${
            side === 'BUY'
              ? 'bg-emerald-500 text-[#06130f]'
              : 'bg-white/[0.04] text-slate-400 hover:bg-white/[0.08]'
          }`}
        >
          <ArrowDown size={16} />
          BUY CHIX
        </button>

        <button
          type="button"
          onClick={() => {
            setSide('SELL')
            resetMessages()
          }}
          className={`flex items-center justify-center gap-2 rounded-xl py-3 text-sm font-semibold transition ${
            side === 'SELL'
              ? 'bg-red-500 text-white'
              : 'bg-white/[0.04] text-slate-400 hover:bg-white/[0.08]'
          }`}
        >
          <ArrowUp size={16} />
          SELL CHIX
        </button>
      </div>

      <form onSubmit={handleSubmit} className="space-y-4">
        <div>
          <label className="mb-2 block text-sm text-slate-400">
            Order Type
          </label>

          <div className="grid grid-cols-2 gap-2">
            {['LIMIT', 'MARKET'].map((option) => (
              <button
                key={option}
                type="button"
                onClick={() => {
                  setType(option)
                  resetMessages()
                }}
                className={`rounded-lg border px-3 py-2.5 text-sm ${
                  type === option
                    ? 'border-emerald-400/40 bg-emerald-400/10 text-emerald-400'
                    : 'border-white/[0.07] bg-white/[0.02] text-slate-400'
                }`}
              >
                {option}
              </button>
            ))}
          </div>
        </div>

        {type === 'LIMIT' && (
          <div>
            <label className="mb-2 block text-sm text-slate-400">
              Limit Price (INR)
            </label>

            <input
              type="number"
              min="0"
              step="any"
              value={price}
              onChange={(event) => {
                setPrice(event.target.value)
                resetMessages()
              }}
              placeholder="Enter price"
              className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3 text-white outline-none focus:border-emerald-400/60"
            />
          </div>
        )}

        <div>
          <label className="mb-2 block text-sm text-slate-400">
            Quantity (CHIX)
          </label>

          <input
            type="number"
            min="0"
            step="any"
            value={quantity}
            onChange={(event) => {
              setQuantity(event.target.value)
              resetMessages()
            }}
            placeholder="Enter CHIX quantity"
            className="w-full rounded-xl border border-white/10 bg-[#0b1220] px-4 py-3 text-white outline-none focus:border-emerald-400/60"
          />
        </div>

        <div className="rounded-xl bg-[#0b1220] p-4">
          <div className="flex justify-between text-sm">
            <span className="text-slate-400">
              Indicative price
            </span>
            <span className="text-white">
              {currency(estimatedPrice)}
            </span>
          </div>

          <div className="mt-3 flex justify-between text-sm">
            <span className="text-slate-400">
              Estimated value
            </span>
            <span className="font-semibold text-white">
              {currency(estimatedValue)}
            </span>
          </div>

          <p className="mt-2 text-xs text-slate-500">
            {type === 'MARKET'
              ? 'Market orders can partially fill. NECTAR currently permits execution within 5% of the best available opposing price; any unfilled quantity is cancelled and unused INR is released.'
              : 'Limit orders execute at your specified price or better.'}
          </p>
        </div>

        {error && (
          <div className="rounded-lg border border-red-500/20 bg-red-500/10 p-3 text-sm text-red-300">
            {error}
          </div>
        )}

        {success && (
          <div className="rounded-lg border border-emerald-500/20 bg-emerald-500/10 p-3 text-sm text-emerald-300">
            {success}
          </div>
        )}

        <button
          type="submit"
          disabled={submitting}
          className={`flex w-full items-center justify-center gap-2 rounded-xl py-3 font-semibold transition disabled:cursor-not-allowed disabled:opacity-50 ${
            side === 'BUY'
              ? 'bg-emerald-500 text-[#06130f] hover:bg-emerald-400'
              : 'bg-red-500 text-white hover:bg-red-400'
          }`}
        >
          {submitting && <Loader2 size={17} className="animate-spin" />}
          {submitting
            ? 'Processing...'
            : `${side} ${type} ORDER`}
        </button>
      </form>
    </section>
  )
}
