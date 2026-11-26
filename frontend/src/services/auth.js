
import api from './api'

// Register a new user
export const register = async (userData) => {
  const response = await api.post('/auth/register', userData)
  return response.data
}

// Login using username/email and password
export const login = async (identifier, password) => {
  const response = await api.post('/auth/login', {
    identifier,
    password,
  })

  return response.data
}

// Complete two-factor authentication
export const verify2FA = async (preAuthToken, code) => {
  const response = await api.post('/auth/verify-2fa', {
    preAuthToken,
    code,
  })

  return response.data
}

// Restore the current session
export const getCurrentUser = async () => {
  const response = await api.get('/auth/me')
  return response.data
}

// Logout
export const logout = async () => {
  const response = await api.post('/auth/logout')
  return response.data
}

// Get two-factor authentication setup information
export const get2FASetup = async () => {
  const response = await api.get('/auth/2fa/setup')
  return response.data
}

// Enable two-factor authentication
export const enable2FA = async (code) => {
  const response = await api.post('/auth/2fa/enable', { code })
  return response.data
}

// Disable two-factor authentication
export const disable2FA = async (password) => {
  const response = await api.post('/auth/2fa/disable', {
    password,
  })

  return response.data
}
