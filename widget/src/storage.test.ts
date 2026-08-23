import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { loadConversationId, saveConversationId } from './storage'
import { createFakeLocalStorage } from './test-support/fakeLocalStorage'

describe('storage', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', createFakeLocalStorage())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('returns null when nothing has been saved for a widget yet', () => {
    expect(loadConversationId('widget-a')).toBeNull()
  })

  it('round-trips a saved conversation id', () => {
    saveConversationId('widget-a', 'conv-123')
    expect(loadConversationId('widget-a')).toBe('conv-123')
  })

  it('keeps different widgets fully independent', () => {
    saveConversationId('widget-a', 'conv-a')
    saveConversationId('widget-b', 'conv-b')

    expect(loadConversationId('widget-a')).toBe('conv-a')
    expect(loadConversationId('widget-b')).toBe('conv-b')
  })

  it('overwrites a previously saved conversation id for the same widget', () => {
    saveConversationId('widget-a', 'conv-old')
    saveConversationId('widget-a', 'conv-new')

    expect(loadConversationId('widget-a')).toBe('conv-new')
  })

  it('never throws even if localStorage access itself throws (e.g. private browsing)', () => {
    vi.stubGlobal('localStorage', {
      getItem: () => {
        throw new Error('SecurityError')
      },
      setItem: () => {
        throw new Error('SecurityError')
      },
    })

    expect(() => saveConversationId('widget-a', 'conv-1')).not.toThrow()
    expect(loadConversationId('widget-a')).toBeNull()
  })
})
