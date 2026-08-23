/**
 * Decodes only the unsigned payload of a JWT for display purposes (e.g. the subject/user id) --
 * never used for any trust or authorization decision. The backend is the only party that ever
 * verifies a token's signature; the frontend has no key to do so and must not pretend otherwise.
 */
export function decodeJwtSubject(token: string): string | null {
  try {
    const payload = token.split('.')[1]
    if (!payload) {
      return null
    }
    const normalized = payload.replace(/-/g, '+').replace(/_/g, '/')
    const json = JSON.parse(atob(normalized)) as { sub?: unknown }
    return typeof json.sub === 'string' ? json.sub : null
  } catch {
    return null
  }
}
