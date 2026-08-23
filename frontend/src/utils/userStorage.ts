/**
 * There is no GET /api/auth/me (or any profile-fetch) endpoint on the backend, so the frontend
 * cannot look up "who am I" after the fact -- it can only remember what it already knew at the
 * moment of register/login. This stores that best-effort display identity (see AuthContext);
 * it is never used for any authorization decision.
 */
export interface StoredUser {
  id: string
  label: string
}

const USER_KEY = 'aap.user'

export const userStorage = {
  get(): StoredUser | null {
    const raw = localStorage.getItem(USER_KEY)
    if (!raw) {
      return null
    }
    try {
      return JSON.parse(raw) as StoredUser
    } catch {
      return null
    }
  },
  set(user: StoredUser): void {
    localStorage.setItem(USER_KEY, JSON.stringify(user))
  },
  clear(): void {
    localStorage.removeItem(USER_KEY)
  },
}
