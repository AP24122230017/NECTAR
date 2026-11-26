import api from './api'

export const getMarketIntelligence = async () => {
  const response = await api.get('/ai/market-intelligence')
  return response.data
}

export const getPredictions = async () => {
  const response = await api.get('/ai/predictions')
  return response.data
}

export const getFraudAssessments = async () => {
  const response = await api.get('/ai/fraud-assessments')
  return response.data
}

export const getBotRecommendations = async () => {
  const response = await api.get('/ai/bot-recommendations')
  return response.data
}
