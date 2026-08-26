import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { AnalyticsPage } from './AnalyticsPage'
import { analyticsApi } from '../../api/analytics'
import { agentsApi } from '../../api/agents'
import type { OutcomeSummaryResponse, FunnelResponse, OutcomeValueConfigResponse } from '../../types/analytics'

vi.mock('../../api/analytics', () => ({
  analyticsApi: {
    getSummary: vi.fn(),
    getFunnel: vi.fn(),
    getChannels: vi.fn(),
    getAgents: vi.fn(),
    getCost: vi.fn(),
    getPolicyInteractions: vi.fn(),
    searchOutcomeEvents: vi.fn(),
    getValueConfig: vi.fn(),
    updateValueConfig: vi.fn(),
  },
}))

vi.mock('../../api/agents', () => ({
  agentsApi: {
    list: vi.fn(),
  },
}))

vi.mock('../../hooks/useCurrentOrganization', () => ({
  useCurrentOrganization: () => ({ organizationId: 'org-1', organization: undefined, isLoading: false }),
}))

const SUMMARY: OutcomeSummaryResponse = {
  rangeFrom: '2026-08-01T00:00:00Z',
  rangeTo: '2026-08-21T00:00:00Z',
  totalConversations: 100,
  uniqueCustomers: 40,
  leadsCreated: 40,
  qualifiedLeads: 20,
  appointmentsBooked: 10,
  appointmentsCompleted: 5,
  appointmentsCanceled: 1,
  humanHandoffs: 8,
  callsCompleted: 3,
  emailsSent: 2,
  crmSynced: 15,
  leadConversionRate: 0.5,
  appointmentConversionRate: 0.1,
  aiHandledPercentage: 92.0,
  averageResponseLatencyMs: 850,
  aiCostUsd: null,
  costEstimated: false,
  costPerQualifiedLead: null,
  costPerAppointment: null,
  estimatedBusinessValue: null,
  estimatedBusinessValueLabel: null,
  currency: 'USD',
}

const FUNNEL: FunnelResponse = {
  conversations: 100,
  leadsCreated: 40,
  qualifiedLeads: 20,
  appointmentsBooked: 10,
  appointmentsCompleted: 5,
}

const VALUE_CONFIG: OutcomeValueConfigResponse = {
  currency: 'USD',
  estimatedValuePerLead: null,
  estimatedValuePerAppointment: null,
  estimatedValuePerConversion: null,
}

describe('AnalyticsPage', () => {
  it('renders core outcome metrics from the real API response', async () => {
    vi.mocked(analyticsApi.getSummary).mockResolvedValue(SUMMARY)
    vi.mocked(analyticsApi.getFunnel).mockResolvedValue(FUNNEL)
    vi.mocked(analyticsApi.getChannels).mockResolvedValue([])
    vi.mocked(analyticsApi.getAgents).mockResolvedValue([])
    vi.mocked(analyticsApi.getValueConfig).mockResolvedValue(VALUE_CONFIG)
    vi.mocked(agentsApi.list).mockResolvedValue([])

    render(
      <MemoryRouter>
        <AnalyticsPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('Outcome Analytics')).toBeInTheDocument()
    expect(screen.getAllByText('100').length).toBeGreaterThan(0)
    expect(screen.getAllByText('20').length).toBeGreaterThan(0)
    expect(screen.getAllByText('10').length).toBeGreaterThan(0)
    expect(screen.getByText('50%')).toBeInTheDocument()
    expect(screen.getByText('92%')).toBeInTheDocument()
  })

  it('never fabricates a cost figure when cost is unknown -- shows "--" instead of $0.00', async () => {
    vi.mocked(analyticsApi.getSummary).mockResolvedValue(SUMMARY)
    vi.mocked(analyticsApi.getFunnel).mockResolvedValue(FUNNEL)
    vi.mocked(analyticsApi.getChannels).mockResolvedValue([])
    vi.mocked(analyticsApi.getAgents).mockResolvedValue([])
    vi.mocked(analyticsApi.getValueConfig).mockResolvedValue(VALUE_CONFIG)
    vi.mocked(agentsApi.list).mockResolvedValue([])

    render(
      <MemoryRouter>
        <AnalyticsPage />
      </MemoryRouter>,
    )

    await screen.findByText('Outcome Analytics')
    expect(screen.getAllByText('--').length).toBeGreaterThan(0)
    expect(screen.queryByText('$0.00')).not.toBeInTheDocument()
  })
})
