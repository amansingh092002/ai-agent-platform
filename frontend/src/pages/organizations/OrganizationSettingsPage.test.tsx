import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { OrganizationSettingsPage } from './OrganizationSettingsPage'

vi.mock('../../hooks/useCurrentOrganization', () => ({ useCurrentOrganization: vi.fn() }))
vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))

vi.mock('./GeneralSettingsTab', () => ({ GeneralSettingsTab: () => <div>General Tab Content</div> }))
vi.mock('./MembersSettingsTab', () => ({ MembersSettingsTab: () => <div>Members Tab Content</div> }))
vi.mock('./QuotaSettingsTab', () => ({ QuotaSettingsTab: () => <div>Quota Tab Content</div> }))
vi.mock('./BillingTab', () => ({ BillingTab: () => <div>Billing Tab Content</div> }))
vi.mock('./GuardrailsTab', () => ({ GuardrailsTab: () => <div>Guardrails Tab Content</div> }))
vi.mock('./CalendarIntegrationTab', () => ({ CalendarIntegrationTab: () => <div>Calendar Integration</div> }))
vi.mock('./CrmIntegrationTab', () => ({ CrmIntegrationTab: () => <div>Crm Integration</div> }))
vi.mock('./EmailIntegrationTab', () => ({ EmailIntegrationTab: () => <div>Email Integration</div> }))
vi.mock('./WhatsAppIntegrationTab', () => ({ WhatsAppIntegrationTab: () => <div>WhatsApp Integration</div> }))
vi.mock('./InstagramIntegrationTab', () => ({ InstagramIntegrationTab: () => <div>Instagram Integration</div> }))
vi.mock('./VoiceIntegrationTab', () => ({ VoiceIntegrationTab: () => <div>Voice Integration</div> }))
vi.mock('./LeadIntakeTab', () => ({ LeadIntakeTab: () => <div>Lead Intake</div> }))
vi.mock('./ClientChannelsTab', () => ({ ClientChannelsTab: () => <div>Client Channels Content</div> }))

import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useUiMode } from '../../context/UiModeContext'

const ORG = { id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' as const, createdAt: '', updatedAt: '' }

function renderPage(mode: 'client' | 'admin') {
  vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: ORG, isLoading: false })
  vi.mocked(useUiMode).mockReturnValue({
    roleName: mode === 'admin' ? 'OWNER' : 'MEMBER',
    permissions: new Set(),
    hasPermission: vi.fn(() => mode === 'admin'),
    canAccessAdmin: mode === 'admin',
    mode,
    isLoading: false,
    error: null,
  })

  return render(
    <MemoryRouter>
      <OrganizationSettingsPage />
    </MemoryRouter>,
  )
}

describe('OrganizationSettingsPage -- Client/Admin settings surface', () => {
  it('shows only General, Team, and Billing tabs in client mode -- Quota/Integrations/Guardrails are hidden', () => {
    renderPage('client')

    expect(screen.getByRole('tab', { name: 'General' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Team' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Channels' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Billing' })).toBeInTheDocument()

    expect(screen.queryByRole('tab', { name: 'Quota' })).not.toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Integrations' })).not.toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Guardrails' })).not.toBeInTheDocument()
  })

  it('shows every tab, unchanged, in admin mode', () => {
    renderPage('admin')

    expect(screen.getByRole('tab', { name: 'General' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Members' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Quota' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Billing' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Integrations' })).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: 'Guardrails' })).toBeInTheDocument()
  })

  it('clicking the client-mode Channels tab renders the business-friendly channel status view', async () => {
    renderPage('client')
    const user = userEvent.setup()

    await user.click(screen.getByRole('tab', { name: 'Channels' }))

    expect(screen.getByText('Client Channels Content')).toBeInTheDocument()
  })
})
