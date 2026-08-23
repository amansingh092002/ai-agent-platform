import { describe, expect, it } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'
import { toFriendlyError } from './errors'
import type { ApiError } from '../types/common'

function axiosErrorWithResponse(status: number, body: Partial<ApiError>): AxiosError {
  const error = new AxiosError('Request failed', String(status))
  error.response = {
    status,
    data: body,
    statusText: '',
    headers: new AxiosHeaders(),
    config: { headers: new AxiosHeaders() },
  }
  return error
}

describe('toFriendlyError', () => {
  it('maps a network error (no response) to a connectivity message', () => {
    const error = new AxiosError('Network Error')
    const friendly = toFriendlyError(error)
    expect(friendly.message).toMatch(/unable to reach the server/i)
    expect(friendly.status).toBeUndefined()
  })

  it('maps 401 to a session-expired message', () => {
    const friendly = toFriendlyError(axiosErrorWithResponse(401, { message: 'Unauthorized', status: 401, errorCode: null, timestamp: '' }))
    expect(friendly.status).toBe(401)
    expect(friendly.message).toMatch(/session has expired/i)
  })

  it('maps 403 to a permission message', () => {
    const friendly = toFriendlyError(axiosErrorWithResponse(403, { message: 'Forbidden', status: 403, errorCode: null, timestamp: '' }))
    expect(friendly.message).toMatch(/don't have permission/i)
  })

  it('maps 404 to the backend message', () => {
    const friendly = toFriendlyError(
      axiosErrorWithResponse(404, { message: 'Agent not found', status: 404, errorCode: null, timestamp: '' }),
    )
    expect(friendly.message).toBe('Agent not found')
  })

  it('maps 409 to the backend conflict message', () => {
    const friendly = toFriendlyError(
      axiosErrorWithResponse(409, { message: 'This user is already a member', status: 409, errorCode: null, timestamp: '' }),
    )
    expect(friendly.message).toBe('This user is already a member')
  })

  it('maps 429 to a quota-exceeded message and surfaces the error code', () => {
    const friendly = toFriendlyError(
      axiosErrorWithResponse(429, {
        message: 'LLM usage quota exceeded',
        status: 429,
        errorCode: 'LLM_QUOTA_EXCEEDED',
        timestamp: '',
      }),
    )
    expect(friendly.message).toMatch(/usage quota exceeded/i)
    expect(friendly.errorCode).toBe('LLM_QUOTA_EXCEEDED')
  })

  it('maps 502 to a provider-unavailable message', () => {
    const friendly = toFriendlyError(
      axiosErrorWithResponse(502, { message: 'The AI provider request failed', status: 502, errorCode: null, timestamp: '' }),
    )
    expect(friendly.message).toMatch(/provider is currently unavailable/i)
  })

  it('parses field-level validation errors out of a 400 message', () => {
    const friendly = toFriendlyError(
      axiosErrorWithResponse(400, {
        message: 'name: must not be blank; email: must be a well-formed email address',
        status: 400,
        errorCode: null,
        timestamp: '',
      }),
    )
    expect(friendly.fieldErrors).toEqual({
      name: 'must not be blank',
      email: 'must be a well-formed email address',
    })
  })

  it('falls back to a generic message for a non-axios error', () => {
    const friendly = toFriendlyError(new Error('boom'))
    expect(friendly.message).toMatch(/unexpected error/i)
  })
})
