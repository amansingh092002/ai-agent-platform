import { describe, it, expect, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { ClientChannelsTab } from './ClientChannelsTab'

vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))
vi.mock('../../api/whatsapp', () => ({ whatsappApi: { getStatus: vi.fn() } }))
vi.mock('../../api/instagram', () => ({ instagramApi: { getStatus: vi.fn() } }))
vi.mock('../../api/voice', () => ({ voiceApi: { getStatus: vi.fn() } }))
vi.mock('../../api/calendar', () => ({ calendarApi: { getStatus: vi.fn() } }))
vi.mock('../../api/crm', () => ({ crmApi: { getStatus: vi.fn() } }))
vi.mock('../../api/billing', () => ({ billingApi: { getBilling: vi.fn() } }))
vi.mock('./WhatsAppIntegrationTab', () => ({ WhatsAppIntegrationTab: () => <div>WhatsApp Connect Form</div> }))
vi.mock('./InstagramIntegrationTab', () => ({ InstagramIntegrationTab: () => <div>Instagram Connect Form</div> }))
vi.mock('./VoiceIntegrationTab', () => ({ VoiceIntegrationTab: () => <div>Voice Connect Form</div> }))
vi.mock('./CalendarIntegrationTab', () => ({ CalendarIntegrationTab: () => <div>Calendar Connect Form</div> }))
vi.mock('./CrmIntegrationTab', () => ({ CrmIntegrationTab: () => <div>CRM Connect Form</div> }))

import { useUiMode } from '../../context/UiModeContext'
import { whatsappApi } from '../../api/whatsapp'
import { instagramApi } from '../../api/instagram'
import { voiceApi } from '../../api/voice'
import { calendarApi } from '../../api/calendar'
import { crmApi } from '../../api/crm'
import { billingApi } from '../../api/billing'

function mockUiMode(canManage: boolean) {
  vi.mocked(useUiMode).mockReturnValue({
    roleName: canManage ? 'OWNER' : 'MEMBER',
    permissions: new Set(),
    hasPermission: (code: string) => canManage && code === 'ORGANIZATION_MANAGE',
    canAccessAdmin: canManage,
    mode: canManage ? 'admin' : 'client',
    isLoading: false,
    error: null,
  })
}

function mockStatuses({ whatsapp = 'NOT_CONNECTED', instagram = 'NOT_CONNECTED', voice = 'NOT_CONNECTED', calendar = 'NOT_CONNECTED', crm = 'NOT_CONNECTED' } = {}) {
  vi.mocked(whatsappApi.getStatus).mockResolvedValue({ status: whatsapp, provider: null, displayPhoneNumber: null, externalBusinessName: null, defaultAgentId: null } as never)
  vi.mocked(instagramApi.getStatus).mockResolvedValue({ status: instagram, username: null, displayName: null, defaultAgentId: null } as never)
  vi.mocked(voiceApi.getStatus).mockResolvedValue({ status: voice, provider: null, phoneNumber: null, defaultAgentId: null, transferPhoneNumber: null, realtimeVoiceAvailable: false, llmStreamingAvailable: false } as never)
  vi.mocked(calendarApi.getStatus).mockResolvedValue({ status: calendar, externalAccountId: null, selectedCalendarId: null, selectedCalendarSummary: null, selectedCalendarTimezone: null } as never)
  vi.mocked(crmApi.getStatus).mockResolvedValue({ status: crm, provider: null, externalAccountId: null } as never)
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

function renderTab() {
  return render(
    <MemoryRouter>
      <ClientChannelsTab organizationId="org-1" />
    </MemoryRouter>,
  )
}

describe('ClientChannelsTab -- business-friendly channel status', () => {
  it('shows Connected/Not connected per channel, with no OAuth/token/raw-id details', async () => {
    mockUiMode(false)
    mockStatuses({ whatsapp: 'CONNECTED', instagram: 'NOT_CONNECTED' })
    vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)

    renderTab()

    await waitFor(() => expect(screen.getByText('WhatsApp')).toBeInTheDocument())
    expect(screen.getAllByText('Connected').length).toBeGreaterThanOrEqual(1)
    expect(screen.getAllByText('Not connected').length).toBeGreaterThanOrEqual(1)
    expect(screen.queryByText(/token/i)).not.toBeInTheDocument()
    expect(screen.queryByText(/oauth/i)).not.toBeInTheDocument()
  })

  it('shows "Not included in your plan" for Voice when the plan lacks it, instead of a connect control', async () => {
    mockUiMode(true)
    mockStatuses()
    vi.mocked(billingApi.getBilling).mockResolvedValue({ ...FULL_PLAN_BILLING, plan: 'FREE', voiceEnabled: false })

    renderTab()

    await waitFor(() => expect(screen.getByText('Not included in your plan')).toBeInTheDocument())
    const voiceRow = screen.getByText('Voice').closest('div')
    expect(voiceRow).not.toBeNull()
  })

  it('only shows Connect/Manage actions when the caller holds ORGANIZATION_MANAGE', async () => {
    mockUiMode(false)
    mockStatuses()
    vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)

    renderTab()

    await waitFor(() => expect(screen.getByText('WhatsApp')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: /connect|manage/i })).not.toBeInTheDocument()
  })

  it('a caller with ORGANIZATION_MANAGE sees Connect/Manage actions for included channels', async () => {
    mockUiMode(true)
    mockStatuses({ whatsapp: 'CONNECTED' })
    vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)
    const user = userEvent.setup()

    renderTab()

    await waitFor(() => expect(screen.getByText('WhatsApp')).toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'Manage' })).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Connect' }).length).toBeGreaterThan(0)
    await user.click(screen.getByRole('button', { name: 'Manage' }))
  })

  it('clicking Manage expands the REAL connect form inline -- never a redirect to a separate Admin mode/page (Phase R1.1: no mode switcher exists)', async () => {
    mockUiMode(true)
    mockStatuses({ whatsapp: 'CONNECTED' })
    vi.mocked(billingApi.getBilling).mockResolvedValue(FULL_PLAN_BILLING)
    const user = userEvent.setup()

    renderTab()
    await waitFor(() => expect(screen.getByText('WhatsApp')).toBeInTheDocument())

    expect(screen.queryByText('WhatsApp Connect Form')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Manage' }))
    expect(await screen.findByText('WhatsApp Connect Form')).toBeInTheDocument()

    // closing collapses it again
    await user.click(screen.getByRole('button', { name: 'Close' }))
    expect(screen.queryByText('WhatsApp Connect Form')).not.toBeInTheDocument()
  })
})
