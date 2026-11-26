
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useState,
} from 'react'

import {
  login as loginRequest,
  register as registerRequest,
  logout as logoutRequest,
  getCurrentUser,
  verify2FA as verify2FARequest,
} from '../services/auth'

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(true)

  // Restore an existing session when the application starts
  const refreshUser = useCallback(async () => {
    try {
      const response = await getCurrentUser()
      setUser(response.user)
      return response.user
    } catch {
      setUser(null)
      return null
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    refreshUser()
  }, [refreshUser])

  // Login
  const signIn = async (identifier, password) => {
    const response = await loginRequest(identifier, password)

    if (!response.requires2FA) {
      setUser(response.user)
    }

    return response
  }

  // Register a new user and establish the session returned by the backend
  const signUp = async (userData) => {
    const response = await registerRequest(userData)
    setUser(response.user)
    return response
  }

  // Verify two-factor authentication
  const complete2FA = async (preAuthToken, code) => {
    const response = await verify2FARequest(preAuthToken, code)
    setUser(response.user)
    return response
  }

  // Logout
  const signOut = async () => {
    try {
      await logoutRequest()
    } finally {
      setUser(null)
    }
  }

  const value = {
    user,
    loading,
    isAuthenticated: Boolean(user),
    signIn,
    signUp,
    complete2FA,
    signOut,
    refreshUser,
  }

  return (
    <AuthContext.Provider value={value}>
      {children}
    </AuthContext.Provider>
  )
}

// Access authentication state from any component
export function useAuth() {
  const context = useContext(AuthContext)

  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider')
  }

  return context
}
