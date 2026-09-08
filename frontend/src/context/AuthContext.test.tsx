import { describe, it, expect, vi, beforeEach } from 'vitest'
import { renderHook, act, waitFor } from '@testing-library/react'
import { AuthProvider, useAuth } from './AuthContext'
import { authApi } from '../api/auth'
import { tokenStorage } from '../utils/tokenStorage'
import { userStorage } from '../utils/userStorage'

vi.mock('../api/auth', () => ({
  authApi: {
    login: vi.fn(),
    register: vi.fn(),
    logout: vi.fn(),
    me: vi.fn(),
  },
}))

// Mocked rather than relying on jsdom's real localStorage: this asserts the CONTRACT between
// AuthContext and these two storage modules (what gets stored/cleared and in what order),
// independent of any particular jsdom/Node localStorage implementation quirk.
vi.mock('../utils/tokenStorage', () => {
  const state: { access: string | null; refresh: string | null } = { access: null, refresh: null }
  return {
    tokenStorage: {
      getAccessToken: vi.fn(() => state.access),
      getRefreshToken: vi.fn(() => state.refresh),
      setTokens: vi.fn((access: string, refresh: string) => {
        state.access = access
        state.refresh = refresh
      }),
      clear: vi.fn(() => {
        state.access = null
        state.refresh = null
      }),
    },
  }
})

vi.mock('../utils/userStorage', () => {
  let stored: { id: string; label: string } | null = null
  return {
    userStorage: {
      get: vi.fn(() => stored),
      set: vi.fn((user: { id: string; label: string }) => {
        stored = user
      }),
      clear: vi.fn(() => {
        stored = null
      }),
    },
  }
})

function makeJwt(subject: string): string {
  const header = btoa(JSON.stringify({ alg: 'none' }))
  const payload = btoa(JSON.stringify({ sub: subject }))
  return `${header}.${payload}.sig`
}

describe('AuthContext', () => {
  beforeEach(() => {
    vi.mocked(tokenStorage.clear)()
    vi.mocked(userStorage.clear)()
    vi.clearAllMocks()
    vi.mocked(authApi.me).mockResolvedValue({ userId: 1, username: 'someone', email: 'someone@example.com', platformRole: 'CLIENT' })
  })

  it('starts unauthenticated with no stored tokens', () => {
    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })
    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
  })

  it('login stores tokens and marks the user authenticated', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-123'),
      refreshToken: 'refresh-abc',
      tokenType: 'Bearer',
      expiresIn: 900,
    })

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })

    await act(async () => {
      await result.current.login('alice', 'password123')
    })

    expect(result.current.isAuthenticated).toBe(true)
    expect(result.current.user?.label).toBe('alice')
    expect(tokenStorage.setTokens).toHaveBeenCalledWith(makeJwt('user-123'), 'refresh-abc')
  })

  it('register calls the register API then logs in with the same credentials', async () => {
    vi.mocked(authApi.register).mockResolvedValue({ id: 'u1', username: 'bob', email: 'bob@example.com' })
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-456'),
      refreshToken: 'refresh-def',
      tokenType: 'Bearer',
      expiresIn: 900,
    })

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })

    await act(async () => {
      await result.current.register('bob', 'bob@example.com', 'password123')
    })

    expect(authApi.register).toHaveBeenCalledWith({ username: 'bob', email: 'bob@example.com', password: 'password123' })
    expect(authApi.login).toHaveBeenCalledWith({ usernameOrEmail: 'bob', password: 'password123' })
    expect(result.current.isAuthenticated).toBe(true)
  })

  it('logout calls the API with the still-valid refresh token BEFORE clearing local storage, then clears local state', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-789'),
      refreshToken: 'refresh-ghi',
      tokenType: 'Bearer',
      expiresIn: 900,
    })
    let capturedRefreshTokenAtCallTime: string | null = null
    vi.mocked(authApi.logout).mockImplementation(async () => {
      // The regression this guards against: logout() clearing tokenStorage BEFORE calling the
      // API means /api/auth/logout (which requires a valid access token) goes out with no
      // Authorization header and fails. If that bug reappears, this captured value is null.
      capturedRefreshTokenAtCallTime = tokenStorage.getRefreshToken()
      return { message: 'Logged out successfully' }
    })

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })
    await act(async () => {
      await result.current.login('carol', 'password123')
    })

    await act(async () => {
      await result.current.logout()
    })

    expect(authApi.logout).toHaveBeenCalledWith({ refreshToken: 'refresh-ghi' })
    expect(capturedRefreshTokenAtCallTime).toBe('refresh-ghi')
    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
    expect(tokenStorage.clear).toHaveBeenCalled()
    expect(userStorage.clear).toHaveBeenCalled()
  })

  it('fetches platformRole after login, and clears it again on logout', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-admin'),
      refreshToken: 'refresh-admin',
      tokenType: 'Bearer',
      expiresIn: 900,
    })
    vi.mocked(authApi.me).mockResolvedValue({ userId: 1, username: 'eve', email: 'eve@example.com', platformRole: 'ADMIN' })

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })
    await act(async () => {
      await result.current.login('eve', 'password123')
    })

    await waitFor(() => expect(result.current.platformRole).toBe('ADMIN'))

    await act(async () => {
      await result.current.logout()
    })
    expect(result.current.platformRole).toBeNull()
  })

  it('never guesses a platformRole when /me fails -- leaves it null rather than defaulting', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-fail'),
      refreshToken: 'refresh-fail',
      tokenType: 'Bearer',
      expiresIn: 900,
    })
    vi.mocked(authApi.me).mockRejectedValue(new Error('network error'))

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })
    await act(async () => {
      await result.current.login('failuser', 'password123')
    })

    await waitFor(() => expect(result.current.isPlatformRoleLoading).toBe(false))
    expect(result.current.platformRole).toBeNull()
  })

  it('logout still clears local session state even if the server call fails', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      accessToken: makeJwt('user-999'),
      refreshToken: 'refresh-jkl',
      tokenType: 'Bearer',
      expiresIn: 900,
    })
    vi.mocked(authApi.logout).mockRejectedValue(new Error('network error'))

    const { result } = renderHook(() => useAuth(), { wrapper: AuthProvider })
    await act(async () => {
      await result.current.login('dave', 'password123')
    })
    await act(async () => {
      await result.current.logout()
    })

    expect(result.current.isAuthenticated).toBe(false)
    expect(tokenStorage.clear).toHaveBeenCalled()
  })
})
