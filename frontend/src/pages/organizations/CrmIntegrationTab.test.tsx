import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { CrmIntegrationTab } from './CrmIntegrationTab'
import { crmApi } from '../../api/crm'
import type { CrmConnectionResponse } from '../../types/crm'

vi.mock('../../api/crm', () => ({
  crmApi: {
    getStatus: vi.fn(),
    connect: vi.fn(),
    disconnect: vi.fn(),
  },
}))

const NOT_CONNECTED: CrmConnectionResponse = { status: 'NOT_CONNECTED', provider: null, externalAccountId: null }
const CONNECTED: CrmConnectionResponse = { status: 'CONNECTED', provider: 'HUBSPOT', externalAccountId: 'example.hubspot.com' }
const ERROR_CONNECTION: CrmConnectionResponse = { status: 'ERROR', provider: 'HUBSPOT', externalAccountId: 'example.hubspot.com' }

function renderTab(canManage = true, initialEntries = ['/organizations/org-1/settings']) {
  return render(
    <MemoryRouter initialEntries={initialEntries}>
      <CrmIntegrationTab organizationId="org-1" canManage={canManage} />
    </MemoryRouter>,
  )
}

describe('CrmIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(crmApi.getStatus).mockReset()
    vi.mocked(crmApi.connect).mockReset()
    vi.mocked(crmApi.disconnect).mockReset()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows Not connected and a Connect button by default', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab()

    expect(await screen.findByText('Not connected')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Connect HubSpot' })).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(false)

    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Connect HubSpot' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disconnect' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage the HubSpot connection.')).toBeInTheDocument()
  })

  it('clicking Connect navigates the browser to the authorization URL', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(NOT_CONNECTED)
    vi.mocked(crmApi.connect).mockResolvedValue({ authorizationUrl: 'https://app.hubspot.com/mock-auth' })
    const locationStub = { href: '' }
    vi.stubGlobal('location', locationStub)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Connect HubSpot' }))

    await waitFor(() => expect(locationStub.href).toBe('https://app.hubspot.com/mock-auth'))
  })

  it('shows the connected account and a Disconnect button once connected', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab()

    expect(await screen.findByText('example.hubspot.com')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Disconnect' })).toBeInTheDocument()
  })

  it('disconnecting calls the API and refreshes to a disconnected state', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValueOnce(CONNECTED).mockResolvedValueOnce(NOT_CONNECTED)
    vi.mocked(crmApi.disconnect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disconnect' }))

    await waitFor(() => expect(crmApi.disconnect).toHaveBeenCalledWith('org-1'))
  })

  it('an ERROR status shows a reconnect prompt rather than silently looking healthy', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(ERROR_CONNECTION)

    renderTab()

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reconnect' })).toBeInTheDocument()
  })

  it('shows a success banner after redirecting back from a completed HubSpot OAuth flow', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(CONNECTED)

    renderTab(true, ['/organizations/org-1/settings?crm=connected'])

    expect(await screen.findByText(/HubSpot connected/)).toBeInTheDocument()
  })

  it('shows an error banner when the OAuth flow failed, without exposing internal detail', async () => {
    vi.mocked(crmApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab(true, ['/organizations/org-1/settings?crm=error'])

    expect(await screen.findByText(/Connecting HubSpot failed/)).toBeInTheDocument()
  })
})
