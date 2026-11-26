
import api from './api'

export const getAdminBots = async () => {
  const response = await api.get('/admin/bots')
  return response.data
}

export const toggleAdminBot = async (botId, enabled) => {
  const response = await api.post(
    `/admin/bots/${botId}/toggle`,
    { enabled }
  )
  return response.data
}

export const getBotActivity = async () => {
  const response = await api.get('/admin/bot-activity')
  return response.data
}

export const getSystemHealth = async () => {
  const response = await api.get('/admin/health')
  return response.data
}

export const getAuditLogs = async () => {
  const response = await api.get('/admin/audit-logs')
  return response.data
}

export const verifyAuditChain = async () => {
  const response = await api.post('/admin/audit/verify')
  return response.data
}

export const getSecurityEvents = async () => {
  const response = await api.get('/admin/security-events')
  return response.data
}

export const getActiveSessions = async () => {
  const response = await api.get('/admin/sessions')
  return response.data
}

export const revokeAdminSession = async (sessionId) => {
  const response = await api.post(
    `/admin/sessions/${sessionId}/revoke`
  )
  return response.data
}
