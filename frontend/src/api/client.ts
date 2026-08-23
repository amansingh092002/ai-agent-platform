import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { tokenStorage } from '../utils/tokenStorage'
import type { AuthTokenResponse } from '../types/auth'

const baseURL = import.meta.env.VITE_API_BASE_URL as string

if (!baseURL) {
  // Fails loudly at startup rather than silently calling a relative "/undefined" URL.
  console.error('VITE_API_BASE_URL is not set -- copy .env.example to .env and configure it.')
}

export const apiClient = axios.create({ baseURL })

/** Dispatched on `window` when a refresh attempt fails -- the only way `client.ts` (no React context access) tells `AuthContext` the session is over. */
export const AUTH_LOGOUT_EVENT = 'aap:forced-logout'

apiClient.interceptors.request.use((config) => {
  const token = tokenStorage.getAccessToken()
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  return config
})

type RetryableRequestConfig = InternalAxiosRequestConfig & { _retry?: boolean }

// Concurrent 401s must all wait on ONE refresh call, not one each -- this is the shared in-flight
// promise every interceptor invocation awaits instead of firing its own refresh request.
let refreshPromise: Promise<string | null> | null = null

async function refreshAccessToken(): Promise<string | null> {
  const refreshToken = tokenStorage.getRefreshToken()
  if (!refreshToken) {
    return null
  }
  try {
    const response = await axios.post<AuthTokenResponse>(`${baseURL}/api/auth/refresh`, { refreshToken })
    tokenStorage.setTokens(response.data.accessToken, response.data.refreshToken)
    return response.data.accessToken
  } catch {
    return null
  }
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const originalRequest = error.config as RetryableRequestConfig | undefined
    const requestUrl = originalRequest?.url ?? ''
    // Never attempt to refresh on the auth endpoints themselves -- a failed login/refresh/logout
    // call is a real answer, not a session expiry, and retrying it would infinite-loop.
    const isAuthEndpoint = requestUrl.startsWith('/api/auth/')

    if (error.response?.status === 401 && originalRequest && !originalRequest._retry && !isAuthEndpoint) {
      originalRequest._retry = true

      if (!refreshPromise) {
        refreshPromise = refreshAccessToken().finally(() => {
          refreshPromise = null
        })
      }
      const newAccessToken = await refreshPromise

      if (newAccessToken) {
        originalRequest.headers.set('Authorization', `Bearer ${newAccessToken}`)
        return apiClient(originalRequest)
      }

      tokenStorage.clear()
      window.dispatchEvent(new Event(AUTH_LOGOUT_EVENT))
    }

    return Promise.reject(error)
  },
)
