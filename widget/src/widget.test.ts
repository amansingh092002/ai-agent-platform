import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createFakeLocalStorage } from './test-support/fakeLocalStorage'
import { ChatWidget } from './widget'
import type { ChatResponse, PublicWidgetConfig } from './types'

const CONFIG: PublicWidgetConfig = {
  publicId: 'test-widget-id',
  title: 'Ask Acme',
  welcomeMessage: 'Hi! How can we help?',
  launcherPosition: 'BOTTOM_RIGHT',
  themeColor: '#4F46E5',
  placeholderText: 'Type a message...',
  avatarUrl: null,
}

function query<T extends Element>(widget: ChatWidget, selector: string): T {
  const el = widget.root.querySelector<T>(selector)
  if (!el) {
    throw new Error(`Expected to find "${selector}" in the widget's shadow root`)
  }
  return el
}

describe('ChatWidget', () => {
  let widget: ChatWidget | null = null
  let fetchMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('localStorage', createFakeLocalStorage())
  })

  afterEach(() => {
    widget?.destroy()
    widget = null
    vi.unstubAllGlobals()
  })

  it('renders a floating launcher and a closed panel', () => {
    widget = new ChatWidget(CONFIG)

    expect(query(widget, '.aap-launcher')).toBeTruthy()
    expect(query(widget, '.aap-panel').getAttribute('data-open')).toBe('false')
  })

  it('renders the configured title, welcome message, and placeholder', () => {
    widget = new ChatWidget(CONFIG)

    expect(query(widget, '.aap-header-title').textContent).toBe('Ask Acme')
    expect(query(widget, '.aap-welcome').textContent).toBe('Hi! How can we help?')
    expect(query<HTMLTextAreaElement>(widget, '.aap-input').placeholder).toBe('Type a message...')
  })

  it('applies the configured launcher position and theme color', () => {
    widget = new ChatWidget({ ...CONFIG, launcherPosition: 'BOTTOM_LEFT', themeColor: '#FF0000' })

    const root = query<HTMLDivElement>(widget, '.aap-root')
    expect(root.getAttribute('data-position')).toBe('BOTTOM_LEFT')
    expect(root.style.getPropertyValue('--aap-theme-color')).toBe('#FF0000')
  })

  it('opens the panel when the launcher is clicked, and closes it via the close button', () => {
    widget = new ChatWidget(CONFIG)

    query<HTMLButtonElement>(widget, '.aap-launcher').click()
    expect(query(widget, '.aap-panel').getAttribute('data-open')).toBe('true')

    query<HTMLButtonElement>(widget, '.aap-close-button').click()
    expect(query(widget, '.aap-panel').getAttribute('data-open')).toBe('false')
  })

  it('sends a message and renders the assistant reply', async () => {
    const response: ChatResponse = {
      conversationId: 'conv-1',
      state: 'COMPLETED',
      message: { id: 'msg-1', role: 'ASSISTANT', content: 'Hello there!', createdAt: '2026-01-01T00:00:00' },
      approvalId: null,
      safeMessage: null,
    }
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => response })

    widget = new ChatWidget(CONFIG)
    const input = query<HTMLTextAreaElement>(widget, '.aap-input')
    input.value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    // The user message renders synchronously, before the fetch promise resolves.
    const userMessages = widget.root.querySelectorAll('.aap-message[data-role="USER"]')
    expect(userMessages).toHaveLength(1)
    expect(userMessages[0].textContent).toBe('Hi')
    expect(input.value).toBe('')

    await vi.waitFor(() => {
      const assistantMessages = widget!.root.querySelectorAll('.aap-message[data-role="ASSISTANT"]')
      expect(assistantMessages).toHaveLength(1)
      expect(assistantMessages[0].textContent).toBe('Hello there!')
    })

    const [, requestInit] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(fetchMock.mock.calls[0][0]).toContain('/api/public/widgets/test-widget-id/chat')
    expect(JSON.parse(requestInit.body as string)).toEqual({ conversationId: null, message: 'Hi' })
  })

  it('shows a loading indicator while a message is in flight, then removes it', async () => {
    let resolveFetch!: (value: unknown) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => (resolveFetch = resolve)))

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    expect(query(widget, '.aap-loading')).toBeTruthy()
    expect(query<HTMLButtonElement>(widget, '.aap-send-button').disabled).toBe(true)

    resolveFetch({
      ok: true,
      json: async () => ({
        conversationId: 'conv-1',
        state: 'COMPLETED',
        message: { id: 'm1', role: 'ASSISTANT', content: 'ok', createdAt: '2026-01-01T00:00:00' },
        approvalId: null,
        safeMessage: null,
      }),
    })

    await vi.waitFor(() => {
      expect(widget!.root.querySelector('.aap-loading')).toBeNull()
    })
  })

  it('shows an inline error message and never crashes when the API call fails', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 429,
      json: async () => ({
        status: 429,
        message: 'Too many requests. Please try again later.',
        errorCode: 'RATE_LIMIT_EXCEEDED',
        timestamp: '2026-01-01T00:00:00Z',
        requestId: 'req-1',
      }),
    })

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    await vi.waitFor(() => {
      expect(query(widget!, '.aap-error').textContent).toBe('Too many requests. Please try again later.')
    })
    // The failed send never leaves the UI stuck disabled.
    expect(query<HTMLButtonElement>(widget, '.aap-send-button').disabled).toBe(false)
  })

  it('shows a generic error message (not the raw server message) for a 500', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 500,
      json: async () => ({
        status: 500,
        message: 'An unexpected error occurred',
        errorCode: null,
        timestamp: '2026-01-01T00:00:00Z',
        requestId: 'req-1',
      }),
    })

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    await vi.waitFor(() => {
      expect(query(widget!, '.aap-error').textContent).toBe('Sorry, something went wrong. Please try again.')
    })
  })

  it('shows the safe message and never crashes when a tool call needs human approval', async () => {
    const response: ChatResponse = {
      conversationId: 'conv-1',
      state: 'APPROVAL_REQUIRED',
      message: null,
      approvalId: 'approval-1',
      safeMessage: 'This request needs a quick review before it can be completed.',
    }
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => response })

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Book me for Saturday at 4pm'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    await vi.waitFor(() => {
      const assistantMessages = widget!.root.querySelectorAll('.aap-message[data-role="ASSISTANT"]')
      expect(assistantMessages).toHaveLength(1)
      expect(assistantMessages[0].textContent).toBe('This request needs a quick review before it can be completed.')
    })
    // Never exposed to the visitor: no tool name, no approvalId, no internal state.
    expect(widget!.root.textContent).not.toContain('approval-1')
    expect(widget!.root.textContent).not.toContain('book_appointment')
  })

  it('does not send a blank message', () => {
    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = '   '
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('persists and reuses the conversation id across widget instances (same publicId)', async () => {
    const response: ChatResponse = {
      conversationId: 'conv-persisted',
      state: 'COMPLETED',
      message: { id: 'm1', role: 'ASSISTANT', content: 'ok', createdAt: '2026-01-01T00:00:00' },
      approvalId: null,
      safeMessage: null,
    }
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => response })

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()
    await vi.waitFor(() => {
      expect(widget!.root.querySelectorAll('.aap-message[data-role="ASSISTANT"]')).toHaveLength(1)
    })

    widget.destroy()
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => response })

    // A fresh widget instance for the SAME publicId (e.g. after a page reload) picks the
    // previously issued conversationId back up from localStorage.
    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Second message'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    const [, secondRequestInit] = fetchMock.mock.calls[1] as [string, RequestInit]
    expect(JSON.parse(secondRequestInit.body as string).conversationId).toBe('conv-persisted')
  })

  it('never renders assistant content as HTML', async () => {
    const response: ChatResponse = {
      conversationId: 'conv-1',
      state: 'COMPLETED',
      message: {
        id: 'm1',
        role: 'ASSISTANT',
        content: '<img src=x onerror="window.__xss=true">',
        createdAt: '2026-01-01T00:00:00',
      },
      approvalId: null,
      safeMessage: null,
    }
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => response })

    widget = new ChatWidget(CONFIG)
    query<HTMLTextAreaElement>(widget, '.aap-input').value = 'Hi'
    query<HTMLButtonElement>(widget, '.aap-send-button').click()

    await vi.waitFor(() => {
      const assistantMessages = widget!.root.querySelectorAll('.aap-message[data-role="ASSISTANT"]')
      expect(assistantMessages).toHaveLength(1)
    })

    const assistantBubble = widget.root.querySelector('.aap-message[data-role="ASSISTANT"]')!
    // Rendered as literal text -- no <img> element was ever created from it.
    expect(assistantBubble.querySelector('img')).toBeNull()
    expect(assistantBubble.textContent).toBe('<img src=x onerror="window.__xss=true">')
    expect((window as unknown as { __xss?: boolean }).__xss).toBeUndefined()
  })
})
