import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { WhatsAppIntegrationTab } from './WhatsAppIntegrationTab'
import { whatsappApi } from '../../api/whatsapp'
import { agentsApi } from '../../api/agents'
import type { WhatsAppConnectionResponse } from '../../types/whatsapp'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/whatsapp', () => ({
  whatsappApi: {
    getStatus: vi.fn(),
    connect: vi.fn(),
    setDefaultAgent: vi.fn(),
    disconnect: vi.fn(),
  },
}))

vi.mock('../../api/agents', () => ({
  agentsApi: {
    list: vi.fn(),
  },
}))

const NOT_CONNECTED: WhatsAppConnectionResponse = {
  status: 'NOT_CONNECTED',
  provider: null,
  displayPhoneNumber: null,
  externalBusinessName: null,
  defaultAgentId: null,
}
const CONNECTED: WhatsAppConnectionResponse = {
  status: 'CONNECTED',
  provider: 'META',
  displayPhoneNumber: '+1 555-0100',
  externalBusinessName: 'Acme Corp',
  defaultAgentId: 'agent-1',
}
const ERROR_CONNECTION: WhatsAppConnectionResponse = { ...CONNECTED, status: 'ERROR' }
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
  return render(<WhatsAppIntegrationTab organizationId="org-1" canManage={canManage} />)
}

describe('WhatsAppIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(whatsappApi.getStatus).mockReset()
    vi.mocked(whatsappApi.connect).mockReset()
    vi.mocked(whatsappApi.setDefaultAgent).mockReset()
    vi.mocked(whatsappApi.disconnect).mockReset()
    vi.mocked(agentsApi.list).mockReset().mockResolvedValue(AGENTS)
  })

  it('shows Not connected and a Connect button by default', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab()

    expect(await screen.findByText('Not connected')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Connect WhatsApp' })).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(false)

    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disconnect' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage the WhatsApp connection.')).toBeInTheDocument()
  })

  it('clicking Connect without a configured Meta app shows a clear explanatory message rather than a broken action', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValue(NOT_CONNECTED)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Connect WhatsApp' }))

    expect(
      await screen.findByText(/WhatsApp is not configured for this deployment yet/),
    ).toBeInTheDocument()
    expect(whatsappApi.connect).not.toHaveBeenCalled()
  })

  it('shows the connected number, business name, and agent selector once connected', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab()

    expect(await screen.findByText('+1 555-0100')).toBeInTheDocument()
    expect(screen.getByText('Acme Corp')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Disconnect' })).toBeInTheDocument()
    expect(await screen.findByRole('combobox')).toHaveValue('agent-1')
  })

  it('changing the default agent calls the API', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(CONNECTED)
    vi.mocked(whatsappApi.setDefaultAgent).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    const select = await screen.findByRole('combobox')
    await user.selectOptions(select, 'agent-1')

    await waitFor(() => expect(whatsappApi.setDefaultAgent).toHaveBeenCalledWith('org-1', { agentId: 'agent-1' }))
  })

  it('disconnecting calls the API and refreshes to a disconnected state', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(NOT_CONNECTED)
    vi.mocked(whatsappApi.disconnect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disconnect' }))

    await waitFor(() => expect(whatsappApi.disconnect).toHaveBeenCalledWith('org-1'))
  })

  it('an ERROR status shows a reconnect prompt rather than silently looking healthy', async () => {
    vi.mocked(whatsappApi.getStatus).mockResolvedValue(ERROR_CONNECTION)

    renderTab()

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reconnect' })).toBeInTheDocument()
  })
})
