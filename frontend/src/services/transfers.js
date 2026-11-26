
import api from './api'

export const resolveRecipient = async (recipient) => {
  const response = await api.post('/transfers/resolve', {
    recipient: recipient.trim(),
  })

  return response.data
}

export const createTransfer = async (transferData) => {
  const response = await api.post('/transfers', transferData)
  return response.data
}

export const getTransfers = async () => {
  const response = await api.get('/transfers')
  return response.data
}

export const registerSigningKey = async (keyId, publicKey) => {
  const response = await api.post('/security/keys', {
    keyId,
    publicKey,
  })

  return response.data
}

export const getSigningKey = async () => {
  const response = await api.get('/security/keys')
  return response.data
}
