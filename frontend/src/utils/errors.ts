import { AxiosError } from 'axios'
import type { ApiError } from '../types/common'

export interface FriendlyError {
  message: string
  status?: number
  errorCode?: string | null
  /** Present only for 400 validation errors -- parsed from GlobalExceptionHandler's "field: message; field2: message2" format. */
  fieldErrors?: Record<string, string>
}

/**
 * The single place every page/form maps a caught error to user-facing text. Mirrors
 * GlobalExceptionHandler's status mapping exactly (401/403/404/409/429/502 + validation) so the
 * UI never has to guess what a status code means. Never surfaces a raw stack trace -- only
 * `ApiError.message`, which the backend already guarantees is safe to show.
 */
export function toFriendlyError(error: unknown): FriendlyError {
  if (error instanceof AxiosError) {
    if (!error.response) {
      return { message: 'Unable to reach the server. Check your connection and try again.' }
    }

    const status = error.response.status
    const body = error.response.data as ApiError | undefined
    const backendMessage = body?.message

    switch (status) {
      case 400:
        return {
          message: backendMessage ?? 'Please check the highlighted fields.',
          status,
          fieldErrors: parseFieldErrors(backendMessage),
        }
      case 401:
        return { message: 'Your session has expired. Please log in again.', status }
      case 403:
        return { message: "You don't have permission to perform this action.", status }
      case 404:
        return { message: backendMessage ?? 'Resource not found.', status }
      case 409:
        return { message: backendMessage ?? 'This conflicts with existing data.', status }
      case 429:
        return { message: 'Usage quota exceeded.', status, errorCode: body?.errorCode }
      case 502:
        return { message: 'The AI provider is currently unavailable.', status }
      default:
        return { message: backendMessage ?? 'An unexpected error occurred.', status }
    }
  }

  return { message: 'An unexpected error occurred.' }
}

function parseFieldErrors(message?: string): Record<string, string> | undefined {
  if (!message) {
    return undefined
  }
  const result: Record<string, string> = {}
  for (const part of message.split(';')) {
    const trimmed = part.trim()
    const separatorIndex = trimmed.indexOf(':')
    if (separatorIndex === -1) {
      continue
    }
    const field = trimmed.slice(0, separatorIndex).trim()
    const fieldMessage = trimmed.slice(separatorIndex + 1).trim()
    if (field && fieldMessage) {
      result[field] = fieldMessage
    }
  }
  return Object.keys(result).length > 0 ? result : undefined
}
