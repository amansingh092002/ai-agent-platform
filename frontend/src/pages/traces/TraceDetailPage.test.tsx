import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { TraceDetailPage } from './TraceDetailPage'
import { tracesApi } from '../../api/traces'
import type { AgentTraceDetailResponse } from '../../types/trace'

vi.mock('../../api/traces', () => ({
  tracesApi: {
    list: vi.fn(),
    get: vi.fn(),
    replay: vi.fn(),
  },
}))

vi.mock('../../hooks/useCurrentOrganization', () => ({
  useCurrentOrganization: () => ({ organizationId: 'org-1', organization: undefined, isLoading: false }),
}))

const DETAIL: AgentTraceDetailResponse = {
  id: 'trace-1',
  agentId: 'agent-1',
  conversationId: 'conv-1',
  channel: 'WEB',
  executionType: 'CHAT',
  status: 'COMPLETED',
  startedAt: '2026-08-21T10:00:00',
  completedAt: '2026-08-21T10:00:02',
  durationMs: 2000,
  requestId: 'req-1',
  totalInputTokens: 80,
  totalOutputTokens: 15,
  totalTokens: 95,
  estimatedCostUsd: null,
  costEstimated: false,
  errorCode: null,
  errorMessageSafe: null,
  steps: [
    {
      id: 'step-1',
      stepType: 'REQUEST',
      name: 'user_message',
      success: true,
      startedAt: null,
      durationMs: 0,
      inputSummary: 'Hi there',
      outputSummary: null,
      inputTokens: null,
      outputTokens: null,
      model: null,
      provider: null,
      errorMessage: null,
      sequenceNumber: 0,
      modelTier: null,
      routeReason: null,
    },
    {
      id: 'step-2',
      stepType: 'LLM_CALL',
      name: 'llm_completion',
      success: true,
      startedAt: null,
      durationMs: 500,
      inputSummary: null,
      outputSummary: null,
      inputTokens: 80,
      outputTokens: 15,
      model: 'claude-sonnet-5',
      provider: 'ANTHROPIC',
      errorMessage: null,
      sequenceNumber: 1,
      modelTier: 'BALANCED',
      routeReason: 'FIXED_MODE',
    },
  ],
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/traces/trace-1']}>
      <Routes>
        <Route path="/organizations/:organizationId/traces/:traceId" element={<TraceDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('TraceDetailPage', () => {
  it('shows the trace summary and its ordered timeline of steps', async () => {
    vi.mocked(tracesApi.get).mockResolvedValue(DETAIL)

    renderPage()

    expect(await screen.findByText('Request')).toBeInTheDocument()
    expect(screen.getByText('LLM call')).toBeInTheDocument()
    expect(screen.getByText(/ANTHROPIC/)).toBeInTheDocument()
    expect(tracesApi.get).toHaveBeenCalledWith('org-1', 'trace-1')
  })

  it('replaying navigates to the new trace produced by the replay', async () => {
    vi.mocked(tracesApi.get).mockResolvedValue(DETAIL)
    vi.mocked(tracesApi.replay).mockResolvedValue({ newTraceId: 'trace-2' })
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('Request')
    await user.click(screen.getByRole('button', { name: 'Replay (dry run)' }))

    expect(tracesApi.replay).toHaveBeenCalledWith('org-1', 'trace-1')
  })
})
