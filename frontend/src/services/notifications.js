import api from './api'

// Get notifications for the authenticated user
export const getNotifications = async (limit = 50) => {
  const response = await api.get('/notifications', {
    params: { limit },
  })
  return response.data
}

// Get unread notification count
export const getUnreadNotificationCount = async () => {
  const response = await api.get('/notifications/unread-count')
  return response.data
}

// Mark one notification as read
export const markNotificationAsRead = async (notificationId) => {
  const response = await api.put(
    `/notifications/${notificationId}/read`
  )
  return response.data
}

// Mark all notifications as read
export const markAllNotificationsAsRead = async () => {
  const response = await api.put('/notifications/read-all')
  return response.data
}
