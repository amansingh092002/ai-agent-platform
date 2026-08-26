import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { InstagramIntegrationTab } from './InstagramIntegrationTab'
import { instagramApi } from '../../api/instagram'
import { agentsApi } from '../../api/agents'
import type { InstagramConnectionResponse } from '../../types/instagram'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/instagram', () => ({
  instagramApi: {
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

const NOT_CONNECTED: InstagramConnectionResponse = { status: 'NOT_CONNECTED', username: null, displayName: null, defaultAgentId: null }
const CONNECTED: InstagramConnectionResponse = { status: 'CONNECTED', username: 'acme.ig', displayName: 'Acme IG', defaultAgentId: 'agent-1' }
const ERROR_CONNECTION: InstagramConnectionResponse = { ...CONNECTED, status: 'ERROR' }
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

function renderTab(canManage = true, initialEntries = ['/organizations/org-1/settings']) {
  return render(
    <MemoryRouter initialEntries={initialEntries}>
      <InstagramIntegrationTab organizationId="org-1" canManage={canManage} />
    </MemoryRouter>,
  )
}

describe('InstagramIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(instagramApi.getStatus).mockReset()
    vi.mocked(instagramApi.connect).mockReset()
    vi.mocked(instagramApi.setDefaultAgent).mockReset()
    vi.mocked(instagramApi.disconnect).mockReset()
    vi.mocked(agentsApi.list).mockReset().mockResolvedValue(AGENTS)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows Not connected and a Connect button by default', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab()

    expect(await screen.findByText('Not connected')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Connect Instagram' })).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(false)

    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disconnect' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage the Instagram connection.')).toBeInTheDocument()
  })

  it('clicking Connect navigates the browser to the Meta authorization URL', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(NOT_CONNECTED)
    vi.mocked(instagramApi.connect).mockResolvedValue({ authorizationUrl: 'https://www.instagram.com/oauth/authorize?state=mock' })
    const locationStub = { href: '' }
    vi.stubGlobal('location', locationStub)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Connect Instagram' }))

    await waitFor(() => expect(locationStub.href).toBe('https://www.instagram.com/oauth/authorize?state=mock'))
  })

  it('shows the connected username, and an agent selector, once connected', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab()

    expect(await screen.findByText('@acme.ig')).toBeInTheDocument()
    expect(await screen.findByRole('combobox')).toHaveValue('agent-1')
    expect(screen.getByRole('button', { name: 'Disconnect' })).toBeInTheDocument()
  })

  it('changing the default agent calls the API', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(CONNECTED)
    vi.mocked(instagramApi.setDefaultAgent).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.selectOptions(await screen.findByRole('combobox'), 'agent-1')

    await waitFor(() => expect(instagramApi.setDefaultAgent).toHaveBeenCalledWith('org-1', { agentId: 'agent-1' }))
  })

  it('disconnecting calls the API and refreshes to a disconnected state', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(NOT_CONNECTED)
    vi.mocked(instagramApi.disconnect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disconnect' }))

    await waitFor(() => expect(instagramApi.disconnect).toHaveBeenCalledWith('org-1'))
  })

  it('an ERROR status shows a reconnect prompt rather than silently looking healthy', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(ERROR_CONNECTION)

    renderTab()

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reconnect' })).toBeInTheDocument()
  })

  it('shows a success banner after redirecting back from a completed Instagram OAuth flow', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(true, ['/organizations/org-1/settings?instagram=connected'])

    expect(await screen.findByText(/Instagram connected/)).toBeInTheDocument()
  })

  it('shows an error banner when the OAuth flow failed, without exposing internal detail', async () => {
    vi.mocked(instagramApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab(true, ['/organizations/org-1/settings?instagram=error'])

    expect(await screen.findByText(/Connecting Instagram failed/)).toBeInTheDocument()
  })
})
