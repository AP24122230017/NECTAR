
import api from './api'

// Place a BUY or SELL order
export const placeOrder = async (orderData) => {
  const response = await api.post('/orders', orderData)
  return response.data
}

// Cancel an existing order
export const cancelOrder = async (orderId) => {
  const response = await api.delete(`/orders/${orderId}`)
  return response.data
}

// Get the current user's open orders
export const getOpenOrders = async () => {
  const response = await api.get('/orders/open')
  return response.data
}

// Get the user's order history
export const getOrderHistory = async () => {
  const response = await api.get('/orders/history')
  return response.data
}

// Get the live order book
export const getOrderBook = async () => {
  const response = await api.get('/market/order-book')
  return response.data
}

// Get recent market trades
export const getRecentMarketTrades = async () => {
  const response = await api.get('/market/trades')
  return response.data
}

// Get the latest market ticker
export const getTradingTicker = async () => {
  const response = await api.get('/market/ticker')
  return response.data
}

// Get the user's portfolio
export const getTradingPortfolio = async () => {
  const response = await api.get('/portfolio')
  return response.data
}
