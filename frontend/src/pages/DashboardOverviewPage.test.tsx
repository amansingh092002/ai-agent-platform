import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { DashboardOverviewPage } from './DashboardOverviewPage'

vi.mock('../hooks/useCurrentOrganization', () => ({ useCurrentOrganization: vi.fn() }))
vi.mock('../context/UiModeContext', () => ({ useUiMode: vi.fn() }))
vi.mock('../api/dashboard', () => ({ dashboardApi: { overview: vi.fn() } }))
vi.mock('../api/customers', () => ({ customersApi: { list: vi.fn() } }))
vi.mock('../api/approvals', () => ({ approvalsApi: { list: vi.fn() } }))

import { useCurrentOrganization } from '../hooks/useCurrentOrganization'
import { useUiMode } from '../context/UiModeContext'
import { dashboardApi } from '../api/dashboard'
import { customersApi } from '../api/customers'
import { approvalsApi } from '../api/approvals'

const OVERVIEW = {
  organization: { id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' as const, createdAt: '', updatedAt: '' },
  currentUserRole: 'OWNER',
  totalAgents: 3,
  activeAgents: 2,
  totalConversations: 40,
  currentMonthTokenUsage: 1000,
  currentMonthRequestUsage: 50,
  monthlyTokenLimit: 5000,
  monthlyRequestLimit: 500,
}

function mockMode(mode: 'client' | 'admin') {
  vi.mocked(useUiMode).mockReturnValue({
    roleName: null,
    permissions: new Set(),
    hasPermission: vi.fn(),
    canAccessAdmin: mode === 'admin',
    mode,
    isLoading: false,
    error: null,
  })
}

function renderPage(mode: 'client' | 'admin', overrides: Partial<typeof OVERVIEW> = {}) {
  vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
  mockMode(mode)
  vi.mocked(dashboardApi.overview).mockResolvedValue({ ...OVERVIEW, ...overrides })
  vi.mocked(customersApi.list).mockResolvedValue([])
  vi.mocked(approvalsApi.list).mockResolvedValue([])

  return render(
    <MemoryRouter>
      <DashboardOverviewPage />
    </MemoryRouter>,
  )
}

describe('DashboardOverviewPage -- AI-workforce-first hierarchy, Client/Admin', () => {
  it('leads with the AI-workforce framing and hides raw quota/slug internals in client mode', async () => {
    renderPage('client')

    expect(await screen.findByText('Your AI Workforce')).toBeInTheDocument()
    expect(screen.getByText('Acme')).toBeInTheDocument()
    expect(screen.getByText('AI Employees active')).toBeInTheDocument()
    expect(screen.queryByText('Requests this month')).not.toBeInTheDocument()
    expect(screen.queryByText('Tokens this month')).not.toBeInTheDocument()
    expect(screen.queryByText('Slug:', { exact: false })).not.toBeInTheDocument()
  })

  it('keeps the full unchanged overview, including raw quota and slug, in admin mode', async () => {
    renderPage('admin')

    expect(await screen.findByText('Agents active')).toBeInTheDocument()
    expect(screen.getByText('Requests this month')).toBeInTheDocument()
    expect(screen.getByText('Tokens this month')).toBeInTheDocument()
    expect(screen.getByText('Slug:', { exact: false })).toBeInTheDocument()
  })

  it('shows the real captured customer/lead count -- never a fabricated number', async () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
    mockMode('client')
    vi.mocked(dashboardApi.overview).mockResolvedValue(OVERVIEW)
    vi.mocked(customersApi.list).mockResolvedValue([
      { id: 'c-1', organizationId: 'org-1', displayName: 'Jane', primaryLeadId: null, createdAt: '', updatedAt: '' },
      { id: 'c-2', organizationId: 'org-1', displayName: 'John', primaryLeadId: null, createdAt: '', updatedAt: '' },
    ])
    vi.mocked(approvalsApi.list).mockResolvedValue([])

    render(
      <MemoryRouter>
        <DashboardOverviewPage />
      </MemoryRouter>,
    )

    const label = await screen.findByText('Leads & customers')
    expect(label.closest('div')).toHaveTextContent('2')
  })

  it('shows a calm "All caught up" state when there are no pending approvals', async () => {
    renderPage('client')

    expect(await screen.findByText('All caught up')).toBeInTheDocument()
  })

  it('shows real pending approvals with a link to the approvals page, never fabricated activity', async () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
    mockMode('client')
    vi.mocked(dashboardApi.overview).mockResolvedValue(OVERVIEW)
    vi.mocked(customersApi.list).mockResolvedValue([])
    vi.mocked(approvalsApi.list).mockResolvedValue([
      {
        id: 'a-1',
        organizationId: 'org-1',
        agentId: 'agent-1',
        conversationId: 'conv-1',
        toolName: 'send_email',
        riskLevel: 'MEDIUM',
        status: 'PENDING',
        argumentsSummary: 'Send an email',
        requestedAt: '2026-01-01T00:00:00',
        reviewedBy: null,
        reviewedAt: null,
        expiresAt: '2026-01-02T00:00:00',
      },
    ])

    render(
      <MemoryRouter>
        <DashboardOverviewPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('send_email')).toBeInTheDocument()
    expect(screen.getByText('View all 1 pending approval →')).toBeInTheDocument()
    expect(screen.queryByText('All caught up')).not.toBeInTheDocument()
  })

  it('shows a "create your first agent" nudge with a link to the agents page when there are no agents yet', async () => {
    renderPage('admin', { totalAgents: 0, activeAgents: 0 })

    expect(await screen.findByText('Create your first agent')).toBeInTheDocument()
    const link = screen.getByRole('link', { name: 'Create agent' })
    expect(link).toHaveAttribute('href', '/organizations/org-1/agents')
  })

  it('does not show the nudge once at least one agent exists', async () => {
    renderPage('admin')

    await screen.findByText('Agents active')
    expect(screen.queryByText('Create your first agent')).not.toBeInTheDocument()
  })
})
