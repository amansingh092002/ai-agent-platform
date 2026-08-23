import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { authApi } from '../api/auth'
import { AUTH_LOGOUT_EVENT } from '../api/client'
import { tokenStorage } from '../utils/tokenStorage'
import { userStorage, type StoredUser } from '../utils/userStorage'
import { decodeJwtSubject } from '../utils/jwt'

interface AuthContextValue {
  isAuthenticated: boolean
  user: StoredUser | null
  login: (usernameOrEmail: string, password: string) => Promise<void>
  register: (username: string, email: string, password: string) => Promise<void>
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<StoredUser | null>(() => userStorage.get())
  const [isAuthenticated, setIsAuthenticated] = useState<boolean>(() => tokenStorage.getAccessToken() !== null)

  useEffect(() => {
    function handleForcedLogout() {
      tokenStorage.clear()
      userStorage.clear()
      setUser(null)
      setIsAuthenticated(false)
    }
    window.addEventListener(AUTH_LOGOUT_EVENT, handleForcedLogout)
    return () => window.removeEventListener(AUTH_LOGOUT_EVENT, handleForcedLogout)
  }, [])

  const login = useCallback(async (usernameOrEmail: string, password: string) => {
    const tokens = await authApi.login({ usernameOrEmail, password })
    tokenStorage.setTokens(tokens.accessToken, tokens.refreshToken)
    const storedUser: StoredUser = { id: decodeJwtSubject(tokens.accessToken) ?? usernameOrEmail, label: usernameOrEmail }
    userStorage.set(storedUser)
    setUser(storedUser)
    setIsAuthenticated(true)
  }, [])

  const register = useCallback(
    async (username: string, email: string, password: string) => {
      await authApi.register({ username, email, password })
      // The backend has no "register + issue tokens" combined endpoint, so registration alone
      // does not authenticate -- log in immediately after for a single smooth onboarding flow
      // rather than forcing the user to re-type their password on a second page.
      await login(username, password)
    },
    [login],
  )

  const logout = useCallback(async () => {
    const refreshToken = tokenStorage.getRefreshToken()
    if (refreshToken) {
      try {
        // Must run BEFORE clearing storage: /api/auth/logout requires a valid access token
        // (it is not in the backend's public-endpoint allow-list) -- the request interceptor
        // only attaches Authorization while a token is still in storage.
        await authApi.logout({ refreshToken })
      } catch {
        // Client-side session is cleared regardless -- a failed server-side revoke (e.g.
        // network drop, already-expired token) must never block the user from appearing
        // logged out locally.
      }
    }
    tokenStorage.clear()
    userStorage.clear()
    setUser(null)
    setIsAuthenticated(false)
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({ isAuthenticated, user, login, register, logout }),
    [isAuthenticated, user, login, register, logout],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// A context file exporting both its provider component and its accompanying hook is the
// standard, intentional pattern here (see also OrganizationsContext.tsx); only affects Fast
// Refresh granularity, not correctness.
// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider')
  }
  return context
}
