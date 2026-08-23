import type { ApiError, ChatResponse, PublicWidgetConfig } from './types'

/**
 * Base URL of the backend API this widget talks to -- baked in at build time, exactly like the
 * dashboard's VITE_API_BASE_URL. Deliberately a SEPARATE env var from the dashboard's: this
 * bundle is built and deployed independently (see the widget/ project's own README), and always
 * needs its own value even when the dashboard and widget happen to share the same backend.
 */
const API_BASE_URL = (import.meta.env.VITE_WIDGET_API_BASE_URL as string | undefined) ?? 'http://localhost:8089'

export class WidgetApiError extends Error {
  readonly status: number
  readonly errorCode: string | null

  constructor(status: number, message: string, errorCode: string | null) {
    super(message)
    this.status = status
    this.errorCode = errorCode
  }
}

async function parseErrorOrThrow(response: Response): Promise<never> {
  let message = 'Something went wrong. Please try again.'
  let errorCode: string | null = null
  try {
    const body = (await response.json()) as ApiError
    if (body.message) {
      message = body.message
    }
    errorCode = body.errorCode
  } catch {
    // Response body wasn't JSON (e.g. a proxy/gateway error page) -- fall back to the generic message.
  }
  throw new WidgetApiError(response.status, message, errorCode)
}

/**
 * A widget that doesn't exist, or is disabled, or was rejected by its own origin allowlist all
 * 404/403 here -- the caller (see widget.ts) treats every one of these identically: don't render
 * the launcher at all. This never happens for a legitimately configured, enabled widget on an
 * allowed page, so there is nothing for a real site owner to debug from this alone.
 */
export async function fetchWidgetConfig(publicId: string): Promise<PublicWidgetConfig> {
  const response = await fetch(`${API_BASE_URL}/api/public/widgets/${encodeURIComponent(publicId)}/config`, {
    method: 'GET',
    headers: { Accept: 'application/json' },
  })
  if (!response.ok) {
    return parseErrorOrThrow(response)
  }
  return (await response.json()) as PublicWidgetConfig
}

export async function sendChatMessage(
  publicId: string,
  conversationId: string | null,
  message: string,
): Promise<ChatResponse> {
  const response = await fetch(`${API_BASE_URL}/api/public/widgets/${encodeURIComponent(publicId)}/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ conversationId, message }),
  })
  if (!response.ok) {
    return parseErrorOrThrow(response)
  }
  return (await response.json()) as ChatResponse
}
