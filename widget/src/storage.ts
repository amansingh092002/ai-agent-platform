/**
 * Persists only the server-issued, opaque {@code conversationId} -- never a name, email, or any
 * other visitor-identifying detail (there is nothing else to store: the backend never asks this
 * widget for one, see {@code ChatRequest}'s Javadoc). Scoped per {@code publicId} so a visitor
 * mid-conversation with one widget on a page never bleeds into a different widget embedded
 * elsewhere on the same site/origin. Message history itself is intentionally NOT persisted here
 * -- only kept in memory for the current page view -- so a page reload starts a fresh-looking
 * chat window while the underlying conversation (and its history sent to the LLM) continues
 * unchanged server-side once the visitor sends another message.
 *
 * <p>Every operation is wrapped: {@code localStorage} can throw (private browsing in some
 * browsers, disabled site data, a full quota) and this widget must keep working -- just without
 * cross-reload continuity -- rather than crash the host page.
 */
const STORAGE_PREFIX = 'aap-widget:'

function storageKey(publicId: string): string {
  return `${STORAGE_PREFIX}${publicId}:conversationId`
}

export function loadConversationId(publicId: string): string | null {
  try {
    return window.localStorage.getItem(storageKey(publicId))
  } catch {
    return null
  }
}

export function saveConversationId(publicId: string, conversationId: string): void {
  try {
    window.localStorage.setItem(storageKey(publicId), conversationId)
  } catch {
    // Best-effort only -- see class-level note above.
  }
}
