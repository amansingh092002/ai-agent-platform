import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AgentListPage } from './AgentListPage'

vi.mock('../../hooks/useCurrentOrganization', () => ({ useCurrentOrganization: vi.fn() }))
vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))
vi.mock('../../api/agents', () => ({ agentsApi: { list: vi.fn() } }))

import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useUiMode } from '../../context/UiModeContext'
import { agentsApi } from '../../api/agents'
import type { AgentResponse } from '../../types/agent'

const AGENT: AgentResponse = {
  id: 'agent-1',
  organizationId: 'org-1',
  name: 'Sales Assistant',
  description: 'Handles inbound leads',
  systemPrompt: 'You are a helpful sales assistant.',
  provider: 'ANTHROPIC',
  model: 'claude-sonnet-5',
  temperature: 0.7,
  maxTokens: 1024,
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
  modelRoutingMode: 'FIXED',
  preferredModelTier: null,
  maxModelTier: null,
}

function renderPage(mode: 'client' | 'admin') {
  vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
  vi.mocked(useUiMode).mockReturnValue({
    roleName: null,
    permissions: new Set(),
    hasPermission: vi.fn(),
    canAccessAdmin: mode === 'admin',
    mode,
    isLoading: false,
    error: null,
  })
  vi.mocked(agentsApi.list).mockResolvedValue([AGENT])

  return render(
    <MemoryRouter>
      <AgentListPage />
    </MemoryRouter>,
  )
}

describe('AgentListPage -- Client/Admin terminology and column visibility', () => {
  it('shows business-friendly "AI Workforce" framing and hides raw Provider/Model columns in client mode', async () => {
    renderPage('client')

    expect(await screen.findByText('Sales Assistant')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'AI Workforce' })).toBeInTheDocument()
    expect(screen.getByText('Add an AI Employee')).toBeInTheDocument()
    expect(screen.queryByText('Provider')).not.toBeInTheDocument()
    expect(screen.queryByText('ANTHROPIC')).not.toBeInTheDocument()
  })

  it('keeps the full unchanged Agents surface, including Provider/Model, in admin mode', async () => {
    renderPage('admin')

    expect(await screen.findByText('Sales Assistant')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Agents' })).toBeInTheDocument()
    expect(screen.getByText('Create agent')).toBeInTheDocument()
    expect(screen.getByText('Provider')).toBeInTheDocument()
    expect(screen.getByText('ANTHROPIC')).toBeInTheDocument()
  })

  it('client mode\'s "Add an AI Employee" opens the guided builder, not the raw technical form', async () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
    vi.mocked(useUiMode).mockReturnValue({
      roleName: null,
      permissions: new Set(),
      hasPermission: vi.fn(),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])
    const user = userEvent.setup()

    render(
      <MemoryRouter initialEntries={['/organizations/org-1/agents']}>
        <Routes>
          <Route path="/organizations/:organizationId/agents" element={<AgentListPage />} />
          <Route path="/organizations/:organizationId/agents/build" element={<div>Builder Page</div>} />
          <Route path="/organizations/:organizationId/agents/new" element={<div>Raw Create Form</div>} />
        </Routes>
      </MemoryRouter>,
    )

    await user.click(await screen.findByText('Add an AI Employee'))
    expect(await screen.findByText('Builder Page')).toBeInTheDocument()
  })

  it('admin mode\'s "Create agent" still opens the raw technical form, not the builder', async () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
    vi.mocked(useUiMode).mockReturnValue({
      roleName: null,
      permissions: new Set(),
      hasPermission: vi.fn(),
      canAccessAdmin: true,
      mode: 'admin',
      isLoading: false,
      error: null,
    })
    vi.mocked(agentsApi.list).mockResolvedValue([AGENT])
    const user = userEvent.setup()

    render(
      <MemoryRouter initialEntries={['/organizations/org-1/agents']}>
        <Routes>
          <Route path="/organizations/:organizationId/agents" element={<AgentListPage />} />
          <Route path="/organizations/:organizationId/agents/build" element={<div>Builder Page</div>} />
          <Route path="/organizations/:organizationId/agents/new" element={<div>Raw Create Form</div>} />
        </Routes>
      </MemoryRouter>,
    )

    await user.click(await screen.findByText('Create agent'))
    expect(await screen.findByText('Raw Create Form')).toBeInTheDocument()
  })
})
