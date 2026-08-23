/**
 * The only module allowed to touch token storage directly. Access/refresh tokens live in
 * localStorage (the backend issues the refresh token as a plain JSON field, not an httpOnly
 * cookie, so this is the only persistence option without a backend contract change -- and this
 * phase must not add backend changes for frontend convenience). Everything else in the app goes
 * through `api/client.ts` (for request signing / refresh) or `AuthContext` (for read access to
 * "am I logged in") -- application code never reads a token directly.
 */

const ACCESS_TOKEN_KEY = 'aap.accessToken'
const REFRESH_TOKEN_KEY = 'aap.refreshToken'

export const tokenStorage = {
  getAccessToken(): string | null {
    return localStorage.getItem(ACCESS_TOKEN_KEY)
  },
  getRefreshToken(): string | null {
    return localStorage.getItem(REFRESH_TOKEN_KEY)
  },
  setTokens(accessToken: string, refreshToken: string): void {
    localStorage.setItem(ACCESS_TOKEN_KEY, accessToken)
    localStorage.setItem(REFRESH_TOKEN_KEY, refreshToken)
  },
  clear(): void {
    localStorage.removeItem(ACCESS_TOKEN_KEY)
    localStorage.removeItem(REFRESH_TOKEN_KEY)
  },
}
