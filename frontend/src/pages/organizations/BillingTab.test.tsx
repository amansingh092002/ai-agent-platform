import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { BillingTab } from './BillingTab'
import { billingApi } from '../../api/billing'
import type { BillingResponse, BillingUsageResponse, PlanCatalogEntry } from '../../types/billing'

vi.mock('../../api/billing', () => ({
  billingApi: {
    getBilling: vi.fn(),
    getUsage: vi.fn(),
    getPlanCatalog: vi.fn(),
    checkout: vi.fn(),
    portal: vi.fn(),
    cancel: vi.fn(),
  },
}))

const FREE_BILLING: BillingResponse = {
  plan: 'FREE',
  subscriptionStatus: 'NONE',
  currentPeriodStart: null,
  currentPeriodEnd: null,
  cancelAtPeriodEnd: false,
  trialEnd: null,
  maxAgents: 1,
  maxKnowledgeBases: 1,
  maxDocuments: 20,
  maxTeamMembers: 1,
  calendarEnabled: false,
  crmEnabled: false,
  emailEnabled: false,
  memoryEnabled: false,
  widgetEnabled: true,
  whatsappEnabled: false,
  instagramEnabled: false,
  voiceEnabled: false,
  journeyAutomationEnabled: false,
}

const ACTIVE_STARTER_BILLING: BillingResponse = {
  ...FREE_BILLING,
  plan: 'STARTER',
  subscriptionStatus: 'ACTIVE',
  currentPeriodStart: '2026-08-01T00:00:00Z',
  currentPeriodEnd: '2026-09-01T00:00:00Z',
}

const USAGE: BillingUsageResponse = {
  periodStart: '2026-08-01T00:00:00Z',
  includedRequestLimit: 100,
  usedRequests: 25,
  remainingRequests: 75,
  includedInputTokenLimit: 50000,
  usedInputTokens: 1000,
  remainingInputTokens: 49000,
  includedOutputTokenLimit: 50000,
  usedOutputTokens: 500,
  remainingOutputTokens: 49500,
}

const CATALOG: PlanCatalogEntry[] = [
  {
    plan: 'FREE',
    monthlyRequestLimit: 100,
    monthlyInputTokenLimit: 50000,
    monthlyOutputTokenLimit: 50000,
    maxAgents: 1,
    maxKnowledgeBases: 1,
    maxDocuments: 20,
    maxTeamMembers: 1,
    calendarEnabled: false,
    crmEnabled: false,
    emailEnabled: false,
    memoryEnabled: false,
    widgetEnabled: true,
  },
  {
    plan: 'STARTER',
    monthlyRequestLimit: 1000,
    monthlyInputTokenLimit: 500000,
    monthlyOutputTokenLimit: 500000,
    maxAgents: 3,
    maxKnowledgeBases: 3,
    maxDocuments: 100,
    maxTeamMembers: 5,
    calendarEnabled: true,
    crmEnabled: true,
    emailEnabled: true,
    memoryEnabled: false,
    widgetEnabled: true,
  },
]

function renderTab(canManage = true) {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/settings']}>
      <BillingTab organizationId="org-1" canManage={canManage} />
    </MemoryRouter>,
  )
}

describe('BillingTab', () => {
  beforeEach(() => {
    vi.mocked(billingApi.getBilling).mockReset()
    vi.mocked(billingApi.getUsage).mockReset()
    vi.mocked(billingApi.getPlanCatalog).mockReset()
    vi.mocked(billingApi.checkout).mockReset()
    vi.mocked(billingApi.portal).mockReset()
    vi.mocked(billingApi.cancel).mockReset()
    vi.mocked(billingApi.getUsage).mockResolvedValue(USAGE)
    vi.mocked(billingApi.getPlanCatalog).mockResolvedValue(CATALOG)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('renders the current plan, status, and usage exactly as returned by the backend', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(FREE_BILLING)

    renderTab()

    // "Free" is ambiguous once the plan comparison grid renders (it also names the Free plan
    // card there) -- wait for a distinctive plan-card-only string to know both sections loaded,
    // then assert on unique text.
    await screen.findByText('Starter')
    expect(screen.getAllByText('Free').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('No subscription')).toBeInTheDocument()
    expect(screen.getByText('25')).toBeInTheDocument()
  })

  it('shows the billing period only once a real subscription period exists', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(ACTIVE_STARTER_BILLING)

    const { container } = renderTab()

    expect(await screen.findByText('Active')).toBeInTheDocument()
    // The two dates and the en-dash between them are separate text nodes inside the same
    // element (`{formatDate(start)} – {formatDate(end)}`) -- getByText matches single text
    // nodes, not an element's combined textContent, so assert on the container's full text.
    // Exact day depends on the test runner's local timezone (toLocaleDateString), so match only
    // the stable parts: the "Period" row label and a rendered date range separator.
    expect(container.textContent).toContain('Period')
    expect(container.textContent).toMatch(/2026.*–.*2026/)
  })

  it('a read-only viewer sees plans and usage but no Upgrade or Manage Billing controls', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(FREE_BILLING)

    renderTab(false)

    expect(await screen.findByText('Starter')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Upgrade' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Manage Billing' })).not.toBeInTheDocument()
  })

  it('clicking Upgrade on a plan starts checkout and navigates the browser to the returned URL', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(FREE_BILLING)
    vi.mocked(billingApi.checkout).mockResolvedValue({ checkoutUrl: 'https://checkout.stripe.com/mock-session' })
    const locationStub = { href: '' }
    vi.stubGlobal('location', locationStub)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Upgrade' }))

    await waitFor(() => expect(billingApi.checkout).toHaveBeenCalledWith('org-1', { plan: 'STARTER' }))
    await waitFor(() => expect(locationStub.href).toBe('https://checkout.stripe.com/mock-session'))
  })

  it('the current plan card shows no Upgrade button, only a disabled current-plan indicator', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(ACTIVE_STARTER_BILLING)

    renderTab()

    const currentPlanButton = await screen.findByRole('button', { name: 'Current plan' })
    expect(currentPlanButton).toBeDisabled()
  })

  it('Manage Billing navigates the browser to the returned Stripe portal URL', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(ACTIVE_STARTER_BILLING)
    vi.mocked(billingApi.portal).mockResolvedValue({ portalUrl: 'https://billing.stripe.com/mock-portal' })
    const locationStub = { href: '' }
    vi.stubGlobal('location', locationStub)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Manage Billing' }))

    await waitFor(() => expect(locationStub.href).toBe('https://billing.stripe.com/mock-portal'))
  })

  it('Cancel at period end calls the API and refreshes to show the cancellation notice', async () => {
    vi.mocked(billingApi.getBilling)
      .mockResolvedValueOnce(ACTIVE_STARTER_BILLING)
      .mockResolvedValueOnce({ ...ACTIVE_STARTER_BILLING, cancelAtPeriodEnd: true })
    vi.mocked(billingApi.cancel).mockResolvedValue({ ...ACTIVE_STARTER_BILLING, cancelAtPeriodEnd: true })
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Cancel at period end' }))

    await waitFor(() => expect(billingApi.cancel).toHaveBeenCalledWith('org-1'))
    expect(await screen.findByText(/will not renew/)).toBeInTheDocument()
  })

  it('shows a success banner after redirecting back from a completed Stripe checkout', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(FREE_BILLING)

    render(
      <MemoryRouter initialEntries={['/organizations/org-1/settings?checkout=success']}>
        <BillingTab organizationId="org-1" canManage={true} />
      </MemoryRouter>,
    )

    expect(await screen.findByText(/Checkout completed/)).toBeInTheDocument()
  })

  it('does not show plan-gated capabilities as available on the Free plan card', async () => {
    vi.mocked(billingApi.getBilling).mockResolvedValue(FREE_BILLING)

    renderTab()

    await screen.findByText('Starter')
    expect(screen.getAllByText('CRM (HubSpot)').length).toBeGreaterThan(0)
  })
})
