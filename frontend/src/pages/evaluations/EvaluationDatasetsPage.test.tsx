import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { EvaluationDatasetsPage } from './EvaluationDatasetsPage'
import { evaluationsApi } from '../../api/evaluations'
import { agentsApi } from '../../api/agents'
import type { EvaluationDatasetResponse } from '../../types/evaluation'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/evaluations', () => ({
  evaluationsApi: {
    listDatasets: vi.fn(),
    createDataset: vi.fn(),
    getDataset: vi.fn(),
    listCases: vi.fn(),
    addCase: vi.fn(),
    run: vi.fn(),
    listRuns: vi.fn(),
    getRun: vi.fn(),
    getResults: vi.fn(),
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

const DATASET: EvaluationDatasetResponse = {
  id: 'dataset-1',
  agentId: 'agent-1',
  name: 'Booking regression',
  description: null,
  createdAt: '2026-08-01T00:00:00',
}

describe('EvaluationDatasetsPage', () => {
  it('shows an empty state when there are no datasets', async () => {
    vi.mocked(evaluationsApi.listDatasets).mockResolvedValue([])
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])

    render(
      <MemoryRouter>
        <EvaluationDatasetsPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('No evaluation datasets yet')).toBeInTheDocument()
  })

  it('lists a dataset with its agent name', async () => {
    vi.mocked(evaluationsApi.listDatasets).mockResolvedValue([DATASET])
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])

    render(
      <MemoryRouter>
        <EvaluationDatasetsPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('Booking regression')).toBeInTheDocument()
    expect(screen.getByText('Support Agent')).toBeInTheDocument()
  })

  it('creating a dataset calls the API with the selected agent and name', async () => {
    vi.mocked(evaluationsApi.listDatasets).mockResolvedValueOnce([]).mockResolvedValueOnce([DATASET])
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])
    vi.mocked(evaluationsApi.createDataset).mockResolvedValue(DATASET)
    const user = userEvent.setup()

    render(
      <MemoryRouter>
        <EvaluationDatasetsPage />
      </MemoryRouter>,
    )

    await user.click(await screen.findByRole('button', { name: 'New dataset' }))
    await user.selectOptions(screen.getByRole('combobox'), 'agent-1')
    await user.type(screen.getByPlaceholderText('Booking regression suite'), 'Booking regression')
    await user.click(screen.getByRole('button', { name: 'Create dataset' }))

    expect(evaluationsApi.createDataset).toHaveBeenCalledWith('org-1', {
      agentId: 'agent-1',
      name: 'Booking regression',
      description: undefined,
    })
  })
})
