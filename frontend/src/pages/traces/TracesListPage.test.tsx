import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { TracesListPage } from './TracesListPage'
import { tracesApi } from '../../api/traces'
import { agentsApi } from '../../api/agents'
import type { AgentTraceSummaryResponse } from '../../types/trace'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/traces', () => ({
  tracesApi: {
    list: vi.fn(),
    get: vi.fn(),
    replay: vi.fn(),
  },
}))

vi.mock('../../api/agents', () => ({
  agentsApi: {
    list: vi.fn(),
  },
}))

vi.mock('../../hooks/useCurrentOrganization', () => ({
  useCurrentOrganization: () => ({ organizationId: 'org-1', organization: undefined, isLoading: false }),
}))

const AGENT: AgentResponse = {
  id: 'agent-1',
  organizationId: 'org-1',
  name: 'Support Agent',
  description: null,
  systemPrompt: 'You are helpful.',
  provider: 'ANTHROPIC',
  model: 'claude-sonnet-5',
  temperature: 0.7,
  maxTokens: 500,
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
  modelRoutingMode: 'FIXED',
  preferredModelTier: null,
  maxModelTier: null,
}

const TRACE: AgentTraceSummaryResponse = {
  id: 'trace-1',
  agentId: 'agent-1',
  conversationId: 'conv-1',
  channel: 'WEB',
  executionType: 'CHAT',
  status: 'COMPLETED',
  startedAt: '2026-08-21T10:00:00',
  completedAt: '2026-08-21T10:00:02',
  durationMs: 2000,
  totalTokens: 95,
  estimatedCostUsd: null,
  costEstimated: false,
  errorCode: null,
}

describe('TracesListPage', () => {
  it('shows an empty state when there are no traces', async () => {
    vi.mocked(tracesApi.list).mockResolvedValue([])
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])

    render(
      <MemoryRouter>
        <TracesListPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('No traces yet')).toBeInTheDocument()
  })

  it('lists a trace with its agent name, channel, and status', async () => {
    vi.mocked(tracesApi.list).mockResolvedValue([TRACE])
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])

    render(
      <MemoryRouter>
        <TracesListPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('Support Agent')).toBeInTheDocument()
    expect(screen.getByText('WEB')).toBeInTheDocument()
    expect(screen.getByText('COMPLETED')).toBeInTheDocument()
  })
})
