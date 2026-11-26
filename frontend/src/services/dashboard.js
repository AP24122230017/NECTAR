
import api from './api'

// Fetch CHIX/INR market ticker
export const getMarketTicker = async () => {
  const response = await api.get('/market/ticker')
  return response.data
}

// Fetch the authenticated user's portfolio
export const getPortfolio = async () => {
  const response = await api.get('/portfolio')
  return response.data
}

// Fetch recent market trades
export const getRecentTrades = async () => {
  const response = await api.get('/market/trades')
  return response.data
}

// Fetch the authenticated user's open orders
export const getOpenOrders = async () => {
  const response = await api.get('/orders/open')
  return response.data
}

// Fetch the authenticated user's order history
export const getOrderHistory = async () => {
  const response = await api.get('/orders/history')
  return response.data
}
