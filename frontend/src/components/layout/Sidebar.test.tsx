import { describe, it, expect, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { Sidebar } from './Sidebar'

vi.mock('../../context/OrganizationsContext', () => ({
  useOrganizations: vi.fn(),
}))
vi.mock('../../context/UiModeContext', () => ({
  useUiMode: vi.fn(),
}))
vi.mock('../../context/AuthContext', () => ({
  useAuth: vi.fn(),
}))
vi.mock('../../api/billing', () => ({
  billingApi: { getBilling: vi.fn() },
}))

import { useOrganizations } from '../../context/OrganizationsContext'
import { useUiMode } from '../../context/UiModeContext'
import { useAuth } from '../../context/AuthContext'
import { billingApi } from '../../api/billing'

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

function mockAuth(platformRole: 'ADMIN' | 'CLIENT' | null) {
  vi.mocked(useAuth).mockReturnValue({
    isAuthenticated: true,
    user: null,
    platformRole,
    isPlatformRoleLoading: false,
    login: vi.fn(),
    register: vi.fn(),
    logout: vi.fn(),
  })
}

function renderSidebar() {
  vi.mocked(useOrganizations).mockReturnValue({
    organizations: [{ id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' }],
    isLoading: false,
    error: null,
    refresh: vi.fn(),
  })
  vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)

  return render(
    <MemoryRouter initialEntries={['/organizations/org-1']}>
      <Routes>
        <Route path="/organizations/:organizationId" element={<Sidebar isOpen onNavigate={() => {}} />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('Sidebar -- Client/Admin mode navigation (Phase R1.1: platformRole-driven, no mode switcher)', () => {
  it('ClientModeNavigation: shows the simplified, business-outcome nav and hides engineering/config surfaces', async () => {
    mockAuth('CLIENT')
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'MEMBER',
      permissions: new Set(['ORGANIZATION_VIEW', 'AGENT_VIEW', 'AGENT_MANAGE']),
      hasPermission: vi.fn(() => false),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })

    renderSidebar()
    await waitFor(() => expect(screen.getByText('AI Employees')).toBeInTheDocument())

    // Client-mode labels/links, all pointing at real existing routes
    expect(screen.getByText('Business Knowledge')).toBeInTheDocument()
    expect(screen.getByText('Follow-ups & Automations')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Results' })).toBeInTheDocument()
    expect(screen.getByText('Activity')).toBeInTheDocument()
    expect(screen.getByText('Pending Actions')).toBeInTheDocument()

    // Admin-only engineering/config surfaces are absent from the nav
    expect(screen.queryByText('Knowledge Bases')).not.toBeInTheDocument()
    expect(screen.queryByText('Evaluations')).not.toBeInTheDocument()
    expect(screen.queryByText('Usage')).not.toBeInTheDocument()
    expect(screen.queryByText('Traces')).not.toBeInTheDocument()

    // no "Clients" admin-management link for a CLIENT platform user
    expect(screen.queryByText('Clients')).not.toBeInTheDocument()
  })

  it('AdminModeNavigation: shows the full, unchanged advanced surface plus the top-level Clients link', async () => {
    mockAuth('ADMIN')
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'OWNER',
      permissions: new Set(['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'ORGANIZATION_DELETE']),
      hasPermission: vi.fn(() => true),
      canAccessAdmin: true,
      mode: 'admin',
      isLoading: false,
      error: null,
    })

    renderSidebar()
    await waitFor(() => expect(screen.getByText('Agents')).toBeInTheDocument())

    expect(screen.getByText('Knowledge Bases')).toBeInTheDocument()
    expect(screen.getByText('Evaluations')).toBeInTheDocument()
    expect(screen.getByText('Usage')).toBeInTheDocument()

    // Client-only relabeling does not leak into Admin mode
    expect(screen.queryByText('AI Employees')).not.toBeInTheDocument()
    expect(screen.queryByText('Business Knowledge')).not.toBeInTheDocument()
    expect(screen.queryByText('Follow-ups & Automations')).not.toBeInTheDocument()

    // the top-level client-management entry point is offered to a platform ADMIN
    expect(screen.getByText('Clients')).toBeInTheDocument()
  })

  it('a CLIENT who is OWNER of their own organization still gets client mode -- key regression (section 20)', async () => {
    mockAuth('CLIENT')
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'OWNER',
      permissions: new Set(['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'ORGANIZATION_DELETE', 'MEMBER_MANAGE']),
      hasPermission: vi.fn(() => true),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })

    renderSidebar()
    await waitFor(() => expect(screen.getByText('AI Employees')).toBeInTheDocument())

    expect(screen.queryByText('Agents')).not.toBeInTheDocument()
    expect(screen.queryByText('Clients')).not.toBeInTheDocument()
  })

  it('shows Calls as "Not included in your plan" in client mode when the plan lacks Voice, rather than hiding it outright', async () => {
    mockAuth('CLIENT')
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'MEMBER',
      permissions: new Set(['ORGANIZATION_VIEW', 'AGENT_VIEW']),
      hasPermission: vi.fn(() => false),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })
    vi.mocked(useOrganizations).mockReturnValue({
      organizations: [{ id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' }],
      isLoading: false,
      error: null,
      refresh: vi.fn(),
    })
    vi.mocked(billingApi.getBilling).mockResolvedValue({ ...FULL_PLAN_BILLING, plan: 'FREE', voiceEnabled: false })

    render(
      <MemoryRouter initialEntries={['/organizations/org-1']}>
        <Routes>
          <Route path="/organizations/:organizationId" element={<Sidebar isOpen onNavigate={() => {}} />} />
        </Routes>
      </MemoryRouter>,
    )

    await waitFor(() => expect(screen.getByText('Not included in your plan')).toBeInTheDocument())
    expect(screen.queryByRole('link', { name: /Calls/i })).not.toBeInTheDocument()
  })
})
