
import api from './api'

export const getWallet = async () => {
  const response = await api.get('/wallet')
  return response.data
}

export const getWalletLedger = async () => {
  const response = await api.get('/wallet/ledger')
  return response.data
}

export const reconcileWallet = async () => {
  const response = await api.get('/wallet/reconcile')
  return response.data
}
