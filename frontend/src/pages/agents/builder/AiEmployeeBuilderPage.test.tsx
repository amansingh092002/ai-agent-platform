import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AiEmployeeBuilderPage } from './AiEmployeeBuilderPage'

vi.mock('../../../hooks/useCurrentOrganization', () => ({ useCurrentOrganization: vi.fn() }))
vi.mock('../../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))
vi.mock('../../../api/agentTemplates', () => ({ agentTemplatesApi: { list: vi.fn(), get: vi.fn() } }))
vi.mock('../../../api/agents', () => ({ agentsApi: { create: vi.fn(), update: vi.fn(), testChat: vi.fn() } }))
vi.mock('../../../api/knowledge', () => ({
  knowledgeApi: { listKnowledgeBases: vi.fn(), listAgentKnowledgeBases: vi.fn(), updateAgentKnowledgeBases: vi.fn() },
}))
vi.mock('../../../api/tools', () => ({ toolsApi: { listAvailable: vi.fn(), listConfigured: vi.fn(), patch: vi.fn() } }))
vi.mock('../../../api/guardrails', () => ({ guardrailsApi: { getAgentPolicy: vi.fn(), updateAgentPolicy: vi.fn() } }))
vi.mock('../../../api/whatsapp', () => ({ whatsappApi: { getStatus: vi.fn(), setDefaultAgent: vi.fn() } }))
vi.mock('../../../api/instagram', () => ({ instagramApi: { getStatus: vi.fn(), setDefaultAgent: vi.fn() } }))
vi.mock('../../../api/voice', () => ({ voiceApi: { getStatus: vi.fn(), setDefaultAgent: vi.fn() } }))
vi.mock('../../../api/billing', () => ({ billingApi: { getBilling: vi.fn() } }))

import { useCurrentOrganization } from '../../../hooks/useCurrentOrganization'
import { useUiMode } from '../../../context/UiModeContext'
import { agentTemplatesApi } from '../../../api/agentTemplates'
import { agentsApi } from '../../../api/agents'
import { knowledgeApi } from '../../../api/knowledge'
import { toolsApi } from '../../../api/tools'
import { guardrailsApi } from '../../../api/guardrails'
import { whatsappApi } from '../../../api/whatsapp'
import { instagramApi } from '../../../api/instagram'
import { voiceApi } from '../../../api/voice'
import { billingApi } from '../../../api/billing'

const AGENT = {
  id: 'agent-1',
  organizationId: 'org-1',
  name: 'New Employee',
  description: 'Qualify leads',
  systemPrompt: 'You are helpful.',
  provider: 'ANTHROPIC' as const,
  model: 'claude-sonnet-5',
  temperature: 0.7,
  maxTokens: 1024,
  status: 'ACTIVE' as const,
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
  modelRoutingMode: 'FIXED',
  preferredModelTier: null,
  maxModelTier: null,
}

const FULL_PLAN_BILLING = {
  plan: 'BUSINESS' as const,
  subscriptionStatus: 'ACTIVE' as const,
  currentPeriodStart: null,
  currentPeriodEnd: null,
  cancelAtPeriodEnd: false,
  trialEnd: null,
  maxAgents: 10,
  maxKnowledgeBases: 10,
  maxDocuments: 1000,
  maxTeamMembers: 20,
  calendarEnabled: true,
  crmEnabled: true,
  emailEnabled: true,
  memoryEnabled: true,
  widgetEnabled: true,
  whatsappEnabled: true,
  instagramEnabled: true,
  voiceEnabled: true,
  journeyAutomationEnabled: true,
}

function renderBuilder() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/agents/build']}>
      <Routes>
        <Route path="/organizations/:organizationId/agents/build" element={<AiEmployeeBuilderPage />} />
        <Route path="/organizations/:organizationId/agents" element={<div>Agents List Page</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
  vi.mocked(useUiMode).mockReturnValue({
    roleName: 'OWNER',
    permissions: new Set(),
    hasPermission: vi.fn(() => false),
    canAccessAdmin: false,
    mode: 'client',
    isLoading: false,
    error: null,
  })
  vi.mocked(agentTemplatesApi.list).mockResolvedValue([])
  // Echoes back the submitted name/description/systemPrompt, like the real backend would --
  // several later steps/assertions read `state.agent.name`, which must reflect what was typed.
  vi.mocked(agentsApi.create).mockImplementation((_organizationId, request) =>
    Promise.resolve({ ...AGENT, name: request.name, description: request.description, systemPrompt: request.systemPrompt }),
  )
  vi.mocked(agentsApi.update).mockImplementation((_organizationId, _agentId, request) =>
    Promise.resolve({ ...AGENT, name: request.name, description: request.description, systemPrompt: request.systemPrompt }),
  )
  vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([])
  vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([])
  vi.mocked(toolsApi.listAvailable).mockResolvedValue([])
  vi.mocked(toolsApi.listConfigured).mockResolvedValue([])
  vi.mocked(guardrailsApi.getAgentPolicy).mockResolvedValue({
    blockedTopics: [],
    escalationTopics: [],
    piiAction: null,
    maxResponseLength: null,
    requireApprovalForAllTools: false,
    transferToHumanEnabled: true,
  })
  vi.mocked(whatsappApi.getStatus).mockResolvedValue({ status: 'CONNECTED', provider: null, displayPhoneNumber: null, externalBusinessName: null, defaultAgentId: null })
  vi.mocked(instagramApi.getStatus).mockResolvedValue({ status: 'NOT_CONNECTED', username: null, displayName: null, defaultAgentId: null })
  vi.mocked(voiceApi.getStatus).mockResolvedValue({
    status: 'NOT_CONNECTED',
    provider: null,
    phoneNumber: null,
    defaultAgentId: null,
    transferPhoneNumber: null,
    realtimeVoiceAvailable: false,
    llmStreamingAvailable: false,
  })
  vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)
})

describe('AiEmployeeBuilderPage -- guided AI Employee builder', () => {
  it('walks through the whole wizard from scratch to a live deployment', async () => {
    const user = userEvent.setup()
    vi.mocked(agentsApi.testChat).mockResolvedValue({
      conversationId: 'conv-1',
      state: 'COMPLETED',
      message: { id: 'msg-1', role: 'ASSISTANT', content: 'Hi! How can I help?', createdAt: '2026-01-01T00:00:00' },
      approvalId: null,
      safeMessage: null,
    })
    vi.mocked(whatsappApi.setDefaultAgent).mockResolvedValue(undefined)

    renderBuilder()

    // Step 1: Choose -- start from scratch
    await screen.findByText('Choose your AI Employee')
    await user.click(screen.getByRole('button', { name: 'Start from scratch instead' }))

    // Step 2: Identity & Goal
    await screen.findByRole('heading', { name: 'Identity & Goal' })
    await user.type(screen.getByLabelText('AI Employee name'), 'Sales Helper')
    await user.type(screen.getByLabelText('Main goal'), 'Qualify inbound leads')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    await waitFor(() =>
      expect(agentsApi.create).toHaveBeenCalledWith(
        'org-1',
        expect.objectContaining({ name: 'Sales Helper', description: 'Qualify inbound leads' }),
      ),
    )

    // Step 3: Responsibilities
    await screen.findByRole('heading', { name: 'Responsibilities' })
    await user.click(screen.getByRole('button', { name: /Answer customer questions/ }))
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await waitFor(() => expect(agentsApi.update).toHaveBeenCalled())

    // Step 4: Knowledge (real AgentKnowledgeBasesTab, empty state)
    await screen.findByText('No knowledge bases in this organization yet')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    // Step 5: Tools (real AgentToolsTab, empty state renders just the hint + empty list)
    await screen.findByText('Actions')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    // Step 6: Channels -- WhatsApp is connected+entitled, Instagram/Voice are not
    await screen.findByRole('heading', { name: 'Channels' })
    const whatsappSwitch = screen.getByLabelText('Use this channel', { selector: `#channel-WHATSAPP` })
    expect(whatsappSwitch).not.toBeDisabled()
    await user.click(whatsappSwitch)
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    // Step 7: Working Rules (real AgentGuardrailsTab)
    await screen.findByRole('heading', { name: 'Working Rules' })
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    // Step 8: Test -- a real test message
    await screen.findByText('Test your AI Employee')
    await user.type(screen.getByPlaceholderText('Type a test message...'), 'Hello')
    await user.click(screen.getByRole('button', { name: 'Send' }))
    expect(await screen.findByText('Hi! How can I help?')).toBeInTheDocument()
    expect(agentsApi.testChat).toHaveBeenCalledWith('org-1', 'agent-1', { conversationId: null, message: 'Hello' })
    await user.click(screen.getByRole('button', { name: 'Looks good, continue' }))

    // Step 9: Review -- warns about no knowledge (channels ARE selected, so no channel warning)
    await screen.findByRole('heading', { name: 'Review' })
    expect(screen.getByText(/No knowledge source has been added/)).toBeInTheDocument()
    expect(screen.queryByText(/No channels selected/)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Continue to deploy' }))

    // Step 10: Deploy
    await screen.findByText('Deploy Sales Helper')
    await user.click(screen.getByRole('button', { name: 'Deploy AI Employee' }))

    expect(await screen.findByText('Your AI Employee is live')).toBeInTheDocument()
    expect(whatsappApi.setDefaultAgent).toHaveBeenCalledWith('org-1', { agentId: 'agent-1' })
    expect(instagramApi.setDefaultAgent).not.toHaveBeenCalled()

    await user.click(screen.getByRole('button', { name: 'Back to AI Employees' }))
    expect(await screen.findByText('Agents List Page')).toBeInTheDocument()
  })

  it('requires a name and goal before leaving the Identity step', async () => {
    const user = userEvent.setup()
    renderBuilder()

    await screen.findByText('Choose your AI Employee')
    await user.click(screen.getByRole('button', { name: 'Start from scratch instead' }))

    await screen.findByRole('heading', { name: 'Identity & Goal' })
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByText('Give your AI Employee a name and a main goal before continuing.')).toBeInTheDocument()
    expect(agentsApi.create).not.toHaveBeenCalled()
  })

  it('does not let the user jump ahead to a step they have not reached yet', async () => {
    const user = userEvent.setup()
    renderBuilder()

    await screen.findByText('Choose your AI Employee')
    const testStepButton = screen.getByRole('button', { name: /Test/ })
    expect(testStepButton).toBeDisabled()
    await user.click(testStepButton)
    // still on step 1 -- clicking a disabled stepper button does nothing
    expect(screen.getByText('Choose your AI Employee')).toBeInTheDocument()
  })

  it('picking a template pre-fills the name and suggested responsibilities', async () => {
    vi.mocked(agentTemplatesApi.list).mockResolvedValue([
      {
        key: 'SALES',
        displayName: 'Sales Employee',
        description: 'Answers pricing questions and books demos.',
        suggestedAgentName: 'Sales Assistant',
        suggestedSystemPrompt: 'You are a sales assistant.',
        defaultToolNames: ['capture_lead'],
        defaultPolicies: ['Never invent pricing.'],
        defaultWorkflowHints: ['Qualify budget, timeline, and preferred area before recommending listings.'],
        voiceDefaults: {
          greeting: 'Hi',
          language: 'en-US',
          fallbackMessage: 'Sorry',
          businessHoursStart: null,
          businessHoursEnd: null,
          businessHoursTimezone: 'UTC',
          afterHoursBehavior: 'VOICEMAIL_MESSAGE',
          maxCallDurationSeconds: 600,
        },
      },
    ])
    const user = userEvent.setup()
    renderBuilder()

    await screen.findByText('Sales Employee')
    await user.click(screen.getByText('Sales Employee'))

    await screen.findByRole('heading', { name: 'Identity & Goal' })
    expect(screen.getByLabelText('AI Employee name')).toHaveValue('Sales Assistant')
  })
})

describe('AiEmployeeBuilderPage -- error states', () => {
  async function reachIdentityStep(user: ReturnType<typeof userEvent.setup>) {
    renderBuilder()
    await screen.findByText('Choose your AI Employee')
    await user.click(screen.getByRole('button', { name: 'Start from scratch instead' }))
    await screen.findByRole('heading', { name: 'Identity & Goal' })
  }

  async function reachTestStep(user: ReturnType<typeof userEvent.setup>, selectWhatsapp = false) {
    await reachIdentityStep(user)
    await user.type(screen.getByLabelText('AI Employee name'), 'Sales Helper')
    await user.type(screen.getByLabelText('Main goal'), 'Qualify inbound leads')
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByRole('heading', { name: 'Responsibilities' })
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByText('No knowledge bases in this organization yet')
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByText('Actions')
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByRole('heading', { name: 'Channels' })
    if (selectWhatsapp) {
      await user.click(screen.getByLabelText('Use this channel', { selector: '#channel-WHATSAPP' }))
    }
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByRole('heading', { name: 'Working Rules' })
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByText('Test your AI Employee')
  }

  it('surfaces a friendly error and stays on the Identity step when agent creation fails', async () => {
    const user = userEvent.setup()
    vi.mocked(agentsApi.create).mockRejectedValueOnce(new Error('network down'))
    await reachIdentityStep(user)

    await user.type(screen.getByLabelText('AI Employee name'), 'Sales Helper')
    await user.type(screen.getByLabelText('Main goal'), 'Qualify inbound leads')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByText('An unexpected error occurred.')).toBeInTheDocument()
    // still on Identity -- did not advance to Responsibilities
    expect(screen.getByRole('heading', { name: 'Identity & Goal' })).toBeInTheDocument()
  })

  it('surfaces a friendly error in the Test step when the runtime test-chat call fails, without losing the wizard state', async () => {
    const user = userEvent.setup()
    vi.mocked(agentsApi.testChat).mockRejectedValueOnce(new Error('runtime unavailable'))
    await reachTestStep(user)

    await user.type(screen.getByPlaceholderText('Type a test message...'), 'Hello')
    await user.click(screen.getByRole('button', { name: 'Send' }))

    expect(await screen.findByText('An unexpected error occurred.')).toBeInTheDocument()
    // the step is still usable -- the user's own message is still shown and they can retry
    expect(screen.getByText('Hello')).toBeInTheDocument()
  })

  it('surfaces a friendly error on the Deploy step when channel wiring fails, without showing the live-deployment screen', async () => {
    const user = userEvent.setup()
    vi.mocked(agentsApi.testChat).mockResolvedValue({
      conversationId: 'conv-1',
      state: 'COMPLETED',
      message: { id: 'msg-1', role: 'ASSISTANT', content: 'Hi! How can I help?', createdAt: '2026-01-01T00:00:00' },
      approvalId: null,
      safeMessage: null,
    })
    vi.mocked(whatsappApi.setDefaultAgent).mockRejectedValueOnce(new Error('whatsapp wiring failed'))
    await reachTestStep(user, true)

    await user.click(screen.getByRole('button', { name: 'Looks good, continue' }))
    await screen.findByRole('heading', { name: 'Review' })
    await user.click(screen.getByRole('button', { name: 'Continue to deploy' }))

    await screen.findByText('Deploy Sales Helper')
    await user.click(screen.getByRole('button', { name: 'Deploy AI Employee' }))

    expect(await screen.findByText('An unexpected error occurred.')).toBeInTheDocument()
    expect(screen.queryByText('Your AI Employee is live')).not.toBeInTheDocument()
  })
})
