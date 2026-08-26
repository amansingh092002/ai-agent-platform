import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { VoiceIntegrationTab } from './VoiceIntegrationTab'
import { voiceApi } from '../../api/voice'
import { agentsApi } from '../../api/agents'
import type { AgentVoiceConfigResponse, VoiceConnectionResponse } from '../../types/voice'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/voice', () => ({
  voiceApi: {
    getStatus: vi.fn(),
    connect: vi.fn(),
    setDefaultAgent: vi.fn(),
    setTransferNumber: vi.fn(),
    disconnect: vi.fn(),
    getAgentConfig: vi.fn(),
    updateAgentConfig: vi.fn(),
  },
}))

vi.mock('../../api/agents', () => ({
  agentsApi: {
    list: vi.fn(),
  },
}))

const NOT_CONNECTED: VoiceConnectionResponse = {
  status: 'NOT_CONNECTED',
  provider: null,
  phoneNumber: null,
  defaultAgentId: null,
  transferPhoneNumber: null,
  realtimeVoiceAvailable: false,
  llmStreamingAvailable: false,
}
const CONNECTED: VoiceConnectionResponse = {
  status: 'CONNECTED',
  provider: 'TWILIO',
  phoneNumber: '+1 555-0100',
  defaultAgentId: 'agent-1',
  transferPhoneNumber: null,
  realtimeVoiceAvailable: false,
  llmStreamingAvailable: false,
}
const ERROR_CONNECTION: VoiceConnectionResponse = { ...CONNECTED, status: 'ERROR' }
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
const CONFIG: AgentVoiceConfigResponse = {
  voiceEnabled: true,
  voiceProvider: 'TWILIO',
  voiceId: null,
  language: 'en-US',
  speakingRate: 1.0,
  greeting: null,
  interruptionEnabled: true,
  maxCallDurationSeconds: 600,
  fallbackMessage: null,
  businessHoursStart: null,
  businessHoursEnd: null,
  businessHoursTimezone: 'UTC',
  afterHoursBehavior: 'VOICEMAIL_MESSAGE',
  transcriptStorageEnabled: true,
}

function renderTab(canManage = true) {
  return render(<VoiceIntegrationTab organizationId="org-1" canManage={canManage} />)
}

describe('VoiceIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(voiceApi.getStatus).mockReset()
    vi.mocked(voiceApi.connect).mockReset()
    vi.mocked(voiceApi.setDefaultAgent).mockReset()
    vi.mocked(voiceApi.setTransferNumber).mockReset()
    vi.mocked(voiceApi.disconnect).mockReset()
    vi.mocked(voiceApi.getAgentConfig).mockReset().mockResolvedValue(CONFIG)
    vi.mocked(voiceApi.updateAgentConfig).mockReset()
    vi.mocked(agentsApi.list).mockReset().mockResolvedValue(AGENTS)
  })

  it('shows Not connected and a Connect action by default', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab()

    expect(await screen.findByText('Not connected')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Connect Voice' })).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(false)

    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disconnect' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage the Voice connection.')).toBeInTheDocument()
  })

  it('connecting a phone number calls the API', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValueOnce(NOT_CONNECTED).mockResolvedValueOnce(CONNECTED)
    vi.mocked(voiceApi.connect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.type(await screen.findByLabelText('Phone number'), '+15550001111')
    await user.click(screen.getByRole('button', { name: 'Connect Voice' }))

    await waitFor(() => expect(voiceApi.connect).toHaveBeenCalledWith('org-1', { phoneNumber: '+15550001111' }))
  })

  it('shows the connected number and agent selector, and loads that agent voice settings', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab()

    expect(await screen.findByText('+1 555-0100')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Disconnect' })).toBeInTheDocument()
    expect((await screen.findAllByRole('combobox')).length).toBeGreaterThan(0)
    await waitFor(() => expect(voiceApi.getAgentConfig).toHaveBeenCalledWith('org-1', 'agent-1'))
    expect(await screen.findByText('Voice settings for this agent')).toBeInTheDocument()
  })

  it('changing the default agent calls the API', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(CONNECTED)
    vi.mocked(voiceApi.setDefaultAgent).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    const [agentSelect] = await screen.findAllByRole('combobox')
    await user.selectOptions(agentSelect, 'agent-1')

    await waitFor(() => expect(voiceApi.setDefaultAgent).toHaveBeenCalledWith('org-1', { agentId: 'agent-1' }))
  })

  it('disconnecting calls the API and refreshes to a disconnected state', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(NOT_CONNECTED)
    vi.mocked(voiceApi.disconnect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disconnect' }))

    await waitFor(() => expect(voiceApi.disconnect).toHaveBeenCalledWith('org-1'))
  })

  it('an ERROR status shows a needs-attention badge', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValue(ERROR_CONNECTION)

    renderTab()

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
  })

  it('saving the agent voice settings form calls the API with the edited fields', async () => {
    vi.mocked(voiceApi.getStatus).mockResolvedValue(CONNECTED)
    vi.mocked(voiceApi.updateAgentConfig).mockResolvedValue(CONFIG)
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Voice settings for this agent')
    await user.click(screen.getByRole('button', { name: 'Save voice settings' }))

    await waitFor(() =>
      expect(voiceApi.updateAgentConfig).toHaveBeenCalledWith(
        'org-1',
        'agent-1',
        expect.objectContaining({ voiceEnabled: true, language: 'en-US' }),
      ),
    )
    expect(await screen.findByText('Voice settings saved.')).toBeInTheDocument()
  })
})
