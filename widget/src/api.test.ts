import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchWidgetConfig, sendChatMessage, WidgetApiError } from './api'

describe('api', () => {
  let fetchMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('fetchWidgetConfig calls the public config endpoint for the given publicId', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        publicId: 'abc',
        title: 'T',
        welcomeMessage: null,
        launcherPosition: 'BOTTOM_RIGHT',
        themeColor: '#000000',
        placeholderText: 'P',
        avatarUrl: null,
      }),
    })

    const config = await fetchWidgetConfig('abc')

    expect(config.publicId).toBe('abc')
    expect(fetchMock.mock.calls[0][0]).toContain('/api/public/widgets/abc/config')
  })

  it('throws WidgetApiError with the server message and status on a non-ok response', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 404,
      json: async () => ({
        status: 404,
        message: 'Widget not found',
        errorCode: null,
        timestamp: '2026-01-01T00:00:00Z',
        requestId: 'r1',
      }),
    })

    await expect(fetchWidgetConfig('unknown')).rejects.toMatchObject(
      new WidgetApiError(404, 'Widget not found', null),
    )
  })

  it('falls back to a generic message when the error response body is not valid JSON', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 502,
      json: async () => {
        throw new Error('not json')
      },
    })

    await expect(fetchWidgetConfig('abc')).rejects.toThrow('Something went wrong. Please try again.')
  })

  it('sendChatMessage posts conversationId and message to the widget chat endpoint', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        conversationId: 'conv-1',
        message: { id: 'm1', role: 'ASSISTANT', content: 'hi', createdAt: '2026-01-01T00:00:00' },
      }),
    })

    await sendChatMessage('abc', 'conv-1', 'hello')

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(url).toContain('/api/public/widgets/abc/chat')
    expect(init.method).toBe('POST')
    expect(JSON.parse(init.body as string)).toEqual({ conversationId: 'conv-1', message: 'hello' })
  })
})
