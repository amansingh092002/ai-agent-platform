import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { LeadIntakeTab } from './LeadIntakeTab'
import { leadIntakeApi } from '../../api/leadIntake'
import { agentsApi } from '../../api/agents'
import type { LeadIntakeStatusResponse } from '../../types/leadIntake'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/leadIntake', () => ({
  leadIntakeApi: {
    getStatus: vi.fn(),
    enable: vi.fn(),
    disable: vi.fn(),
  },
}))

vi.mock('../../api/agents', () => ({
  agentsApi: {
    list: vi.fn(),
  },
}))

const NOT_ENABLED: LeadIntakeStatusResponse = { enabled: false, defaultAgentId: null }
const ENABLED: LeadIntakeStatusResponse = { enabled: true, defaultAgentId: 'agent-1' }
const AGENTS: AgentResponse[] = [
  {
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
  },
]

function renderTab(canManage = true) {
  return render(<LeadIntakeTab organizationId="org-1" canManage={canManage} />)
}

describe('LeadIntakeTab', () => {
  beforeEach(() => {
    vi.mocked(leadIntakeApi.getStatus).mockReset()
    vi.mocked(leadIntakeApi.enable).mockReset()
    vi.mocked(leadIntakeApi.disable).mockReset()
    vi.mocked(agentsApi.list).mockReset().mockResolvedValue(AGENTS)
  })

  it('shows Not enabled by default', async () => {
    vi.mocked(leadIntakeApi.getStatus).mockResolvedValue(NOT_ENABLED)

    renderTab()

    expect(await screen.findByText('Not enabled')).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(leadIntakeApi.getStatus).mockResolvedValue(ENABLED)

    renderTab(false)

    expect(await screen.findByText('Enabled')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Rotate key' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage lead intake.')).toBeInTheDocument()
  })

  it('enabling without selecting an agent shows a validation error rather than calling the API', async () => {
    vi.mocked(leadIntakeApi.getStatus).mockResolvedValue(NOT_ENABLED)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Enable' }))

    expect(await screen.findByText('Select a default agent first.')).toBeInTheDocument()
    expect(leadIntakeApi.enable).not.toHaveBeenCalled()
  })

  it('enabling with an agent selected shows the one-time plaintext key', async () => {
    vi.mocked(leadIntakeApi.getStatus).mockResolvedValue(NOT_ENABLED)
    vi.mocked(leadIntakeApi.enable).mockResolvedValue({ apiKey: 'super-secret-key-value' })
    const user = userEvent.setup()

    renderTab()
    await user.selectOptions(await screen.findByRole('combobox'), 'agent-1')
    await user.click(screen.getByRole('button', { name: 'Enable' }))

    expect(await screen.findByText(/super-secret-key-value/)).toBeInTheDocument()
    expect(leadIntakeApi.enable).toHaveBeenCalledWith('org-1', 'agent-1')
  })

  it('disabling calls the API and refreshes to a not-enabled state', async () => {
    vi.mocked(leadIntakeApi.getStatus).mockResolvedValueOnce(ENABLED).mockResolvedValueOnce(NOT_ENABLED)
    vi.mocked(leadIntakeApi.disable).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disable' }))

    await waitFor(() => expect(leadIntakeApi.disable).toHaveBeenCalledWith('org-1'))
  })
})
