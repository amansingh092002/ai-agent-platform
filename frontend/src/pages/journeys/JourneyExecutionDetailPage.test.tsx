import { describe, it, expect, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { JourneyExecutionDetailPage } from './JourneyExecutionDetailPage'

vi.mock('../../hooks/useCurrentOrganization', () => ({ useCurrentOrganization: vi.fn() }))
vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))
vi.mock('../../api/journeys', () => ({
  journeysApi: {
    getExecution: vi.fn(),
    listActionAttempts: vi.fn(),
    listConditionEvaluations: vi.fn(),
    cancelExecution: vi.fn(),
  },
}))

import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useUiMode } from '../../context/UiModeContext'
import { journeysApi } from '../../api/journeys'

const EXECUTION = {
  id: 'exec-1',
  journeyId: 'journey-1',
  customerId: 'customer-1',
  leadId: null,
  agentId: 'agent-1',
  sourceChannel: 'WHATSAPP' as const,
  primaryChannel: 'WHATSAPP' as const,
  stage: 'FOLLOW_UP' as const,
  currentStepOrder: 1,
  status: 'PENDING' as const,
  nextRunAt: '2026-01-02T00:00:00',
  attemptCount: 1,
  transitionCount: 2,
  startedAt: '2026-01-01T00:00:00',
  expiresAt: '2026-01-10T00:00:00',
  endedReason: null,
}

const ATTEMPT = {
  id: 'attempt-1',
  stepId: 'step-1',
  attemptNumber: 1,
  requestedChannel: 'WHATSAPP' as const,
  selectedChannel: 'WHATSAPP' as const,
  decision: 'AVAILABLE' as const,
  reasonCode: 'SOURCE_ELIGIBLE',
  fallbackAttempted: false,
  outcome: 'SUCCESS' as const,
  selectionReason: 'WhatsApp has the strongest response history',
  createdAt: '2026-01-01T00:00:00',
}

const CONDITION_EVALUATION = {
  id: 'cond-1',
  stepId: 'step-2',
  conditionField: 'CUSTOMER_CHANNEL' as const,
  conditionOperator: 'EQUALS' as const,
  conditionValue: 'WHATSAPP',
  result: true,
  nextStepId: 'step-3',
  createdAt: '2026-01-01T00:00:00',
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

function renderPage() {
  vi.mocked(useCurrentOrganization).mockReturnValue({ organizationId: 'org-1', organization: undefined, isLoading: false })
  vi.mocked(journeysApi.getExecution).mockResolvedValue(EXECUTION)
  vi.mocked(journeysApi.listActionAttempts).mockResolvedValue([ATTEMPT])
  vi.mocked(journeysApi.listConditionEvaluations).mockResolvedValue([CONDITION_EVALUATION])

  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/journeys/executions/exec-1']}>
      <Routes>
        <Route path="/organizations/:organizationId/journeys/executions/:executionId" element={<JourneyExecutionDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('JourneyExecutionDetailPage -- Client/Admin processing internals', () => {
  it('client mode hides condition-DSL evaluations, scheduler internals, and per-attempt decision/reasoning columns', async () => {
    mockMode('client')
    renderPage()

    await waitFor(() => expect(screen.getByText('Recent activity')).toBeInTheDocument())

    expect(screen.queryByText('Condition evaluations')).not.toBeInTheDocument()
    expect(screen.queryByText('CUSTOMER CHANNEL')).not.toBeInTheDocument()
    expect(screen.queryByText('Next run')).not.toBeInTheDocument()
    expect(screen.queryByText('Expires')).not.toBeInTheDocument()
    expect(screen.queryByText('Decision')).not.toBeInTheDocument()
    expect(screen.queryByText('Smart selection reasoning')).not.toBeInTheDocument()
    expect(screen.queryByText('WhatsApp has the strongest response history')).not.toBeInTheDocument()
  })

  it('admin mode keeps the full technical detail unchanged', async () => {
    mockMode('admin')
    renderPage()

    await waitFor(() => expect(screen.getByText('Channel selection history')).toBeInTheDocument())

    expect(screen.getByText('Condition evaluations')).toBeInTheDocument()
    expect(screen.getByText('CUSTOMER CHANNEL')).toBeInTheDocument()
    expect(screen.getByText('Next run')).toBeInTheDocument()
    expect(screen.getByText('Decision')).toBeInTheDocument()
    expect(screen.getByText('WhatsApp has the strongest response history')).toBeInTheDocument()
  })
})
