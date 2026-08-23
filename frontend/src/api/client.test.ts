import { describe, it, expect, vi, beforeEach } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'

const { mockAxiosInstance, mockAxiosPost } = vi.hoisted(() => {
  const instance = Object.assign(vi.fn(), {
    interceptors: {
      request: { use: vi.fn() },
      response: { use: vi.fn() },
    },
  })
  return { mockAxiosInstance: instance, mockAxiosPost: vi.fn() }
})

vi.mock('axios', async () => {
  const actual = await vi.importActual<typeof import('axios')>('axios')
  return {
    ...actual,
    default: {
      create: vi.fn(() => mockAxiosInstance),
      post: mockAxiosPost,
    },
  }
})

vi.mock('../utils/tokenStorage', () => ({
  tokenStorage: {
    getAccessToken: vi.fn(),
    getRefreshToken: vi.fn(),
    setTokens: vi.fn(),
    clear: vi.fn(),
  },
}))

import { tokenStorage } from '../utils/tokenStorage'
import { AUTH_LOGOUT_EVENT } from './client'

// Importing './client' above (for AUTH_LOGOUT_EVENT) already ran the module's top-level
// axios.create(...) and registered its interceptors on mockAxiosInstance -- capture the
// registered callbacks here so every test can invoke them directly.
const requestInterceptor = mockAxiosInstance.interceptors.request.use.mock.calls[0][0] as (config: {
  headers: AxiosHeaders
}) => { headers: AxiosHeaders }
const responseErrorInterceptor = mockAxiosInstance.interceptors.response.use.mock.calls[0][1] as (
  error: AxiosError,
) => Promise<unknown>

function make401(url: string): AxiosError {
  const config = { url, headers: new AxiosHeaders() } as never
  return new AxiosError('Unauthorized', '401', config, undefined, {
    status: 401,
    data: {},
    statusText: '',
    headers: new AxiosHeaders(),
    config,
  })
}

describe('api/client interceptors', () => {
  beforeEach(() => {
    mockAxiosInstance.mockReset()
    mockAxiosPost.mockReset()
    vi.mocked(tokenStorage.getAccessToken).mockReset()
    vi.mocked(tokenStorage.getRefreshToken).mockReset()
    vi.mocked(tokenStorage.setTokens).mockReset()
    vi.mocked(tokenStorage.clear).mockReset()
  })

  it('attaches the Authorization header when an access token is present', () => {
    vi.mocked(tokenStorage.getAccessToken).mockReturnValue('token-abc')
    const config = requestInterceptor({ headers: new AxiosHeaders() })
    expect(config.headers.get('Authorization')).toBe('Bearer token-abc')
  })

  it('does not attach an Authorization header when no token is stored', () => {
    vi.mocked(tokenStorage.getAccessToken).mockReturnValue(null)
    const config = requestInterceptor({ headers: new AxiosHeaders() })
    expect(config.headers.has('Authorization')).toBe(false)
  })

  it('on 401, refreshes the token once and retries the original request', async () => {
    vi.mocked(tokenStorage.getRefreshToken).mockReturnValue('refresh-1')
    mockAxiosPost.mockResolvedValue({
      data: { accessToken: 'new-access', refreshToken: 'new-refresh', tokenType: 'Bearer', expiresIn: 900 },
    })
    mockAxiosInstance.mockResolvedValue({ data: 'retried-ok' })

    const result = await responseErrorInterceptor(make401('/api/organizations'))

    expect(mockAxiosPost).toHaveBeenCalledTimes(1)
    expect(tokenStorage.setTokens).toHaveBeenCalledWith('new-access', 'new-refresh')
    expect(mockAxiosInstance).toHaveBeenCalledTimes(1)
    expect(result).toEqual({ data: 'retried-ok' })
  })

  it('shares a single refresh call across concurrent 401s (no duplicate refresh requests)', async () => {
    vi.mocked(tokenStorage.getRefreshToken).mockReturnValue('refresh-1')
    mockAxiosPost.mockResolvedValue({
      data: { accessToken: 'new-access', refreshToken: 'new-refresh', tokenType: 'Bearer', expiresIn: 900 },
    })
    mockAxiosInstance.mockResolvedValue({ data: 'ok' })

    await Promise.all([
      responseErrorInterceptor(make401('/api/organizations')),
      responseErrorInterceptor(make401('/api/dashboard/overview')),
    ])

    expect(mockAxiosPost).toHaveBeenCalledTimes(1)
    expect(mockAxiosInstance).toHaveBeenCalledTimes(2)
  })

  it('never attempts a refresh for a 401 on an auth endpoint itself', async () => {
    const error = make401('/api/auth/login')
    await expect(responseErrorInterceptor(error)).rejects.toBe(error)
    expect(mockAxiosPost).not.toHaveBeenCalled()
  })

  it('clears tokens and dispatches AUTH_LOGOUT_EVENT when the refresh call itself fails', async () => {
    vi.mocked(tokenStorage.getRefreshToken).mockReturnValue('refresh-1')
    mockAxiosPost.mockRejectedValue(new Error('refresh failed'))
    const listener = vi.fn()
    window.addEventListener(AUTH_LOGOUT_EVENT, listener)

    const error = make401('/api/organizations')
    await expect(responseErrorInterceptor(error)).rejects.toBe(error)

    expect(tokenStorage.clear).toHaveBeenCalled()
    expect(listener).toHaveBeenCalledTimes(1)
    window.removeEventListener(AUTH_LOGOUT_EVENT, listener)
  })

  it('does not attempt a refresh when there is no refresh token stored, and clears session state', async () => {
    vi.mocked(tokenStorage.getRefreshToken).mockReturnValue(null)
    const error = make401('/api/organizations')

    await expect(responseErrorInterceptor(error)).rejects.toBe(error)
    expect(mockAxiosPost).not.toHaveBeenCalled()
    expect(tokenStorage.clear).toHaveBeenCalled()
  })
})
