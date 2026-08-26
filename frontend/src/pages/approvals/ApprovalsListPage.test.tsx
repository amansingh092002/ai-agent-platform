import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AxiosError } from 'axios'
import { ApprovalsListPage } from './ApprovalsListPage'
import { approvalsApi } from '../../api/approvals'
import { agentsApi } from '../../api/agents'
import type { ApprovalSummaryResponse } from '../../types/approval'
import type { AgentResponse } from '../../types/agent'

vi.mock('../../api/approvals', () => ({
  approvalsApi: {
    list: vi.fn(),
    get: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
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

const AGENT: AgentResponse = {
  id: 'agent-1',
  organizationId: 'org-1',
  name: 'Scheduling Agent',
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
}

const PENDING_APPROVAL: ApprovalSummaryResponse = {
  id: 'approval-1',
  organizationId: 'org-1',
  agentId: 'agent-1',
  conversationId: 'conv-1',
  toolName: 'book_appointment',
  riskLevel: 'HIGH_RISK',
  status: 'PENDING',
  argumentsSummary: 'customerName: Jane Doe, startTime: 2027-01-01T10:00:00Z',
  requestedAt: '2026-01-01T10:00:00',
  reviewedBy: null,
  reviewedAt: null,
  expiresAt: '2026-01-01T10:30:00',
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/approvals']}>
      <Routes>
        <Route path="/organizations/:organizationId/approvals" element={<ApprovalsListPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('ApprovalsListPage', () => {
  beforeEach(() => {
    vi.mocked(approvalsApi.list).mockReset()
    vi.mocked(approvalsApi.approve).mockReset()
    vi.mocked(approvalsApi.reject).mockReset()
    vi.mocked(agentsApi.list).mockReset().mockResolvedValue([AGENT])
  })

  it('shows a loading state before approvals resolve', () => {
    vi.mocked(approvalsApi.list).mockReturnValue(new Promise(() => {}))

    renderPage()

    expect(screen.getByText('Loading approvals...')).toBeInTheDocument()
  })

  it('shows an empty state when there is nothing pending', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([])

    renderPage()

    expect(await screen.findByText('No approvals')).toBeInTheDocument()
  })

  it('lists a pending approval with agent name, risk, and a safe summary', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([PENDING_APPROVAL])

    renderPage()

    expect(await screen.findByText('book appointment')).toBeInTheDocument()
    expect(screen.getByText('Scheduling Agent')).toBeInTheDocument()
    expect(screen.getByText('HIGH RISK')).toBeInTheDocument()
    expect(screen.getByText('customerName: Jane Doe, startTime: 2027-01-01T10:00:00Z')).toBeInTheDocument()
    expect(screen.getByText('PENDING')).toBeInTheDocument()
  })

  it('does not show approve/reject actions for a non-pending approval', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([{ ...PENDING_APPROVAL, status: 'EXECUTED' }])

    renderPage()
    await screen.findByText('book appointment')

    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  })

  it('shows a retryable error state when loading fails', async () => {
    vi.mocked(approvalsApi.list).mockRejectedValue(
      new AxiosError('fail', undefined, undefined, undefined, { status: 500, data: {} } as never),
    )

    renderPage()

    expect(await screen.findByText('Something went wrong')).toBeInTheDocument()
  })

  it('approving calls the API and shows the resulting message', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([PENDING_APPROVAL])
    vi.mocked(approvalsApi.approve).mockResolvedValue({
      approvalId: 'approval-1',
      state: 'COMPLETED',
      message: { id: 'msg-1', role: 'ASSISTANT', content: 'You are all set for 10am.', createdAt: '2026-01-01T10:01:00' },
      chainedApprovalId: null,
      safeMessage: null,
    })
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('book appointment')

    await user.click(screen.getByRole('button', { name: 'Approve' }))

    await waitFor(() => expect(approvalsApi.approve).toHaveBeenCalledWith('org-1', 'approval-1'))
    expect(await screen.findByText(/You are all set for 10am\./)).toBeInTheDocument()
  })

  it('rejecting prompts for a reason and calls the API with it', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([PENDING_APPROVAL])
    vi.mocked(approvalsApi.reject).mockResolvedValue({
      approvalId: 'approval-1',
      state: 'COMPLETED',
      message: { id: 'msg-2', role: 'ASSISTANT', content: "Sorry, I couldn't do that.", createdAt: '2026-01-01T10:01:00' },
      chainedApprovalId: null,
      safeMessage: null,
    })
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('book appointment')

    await user.click(screen.getByRole('button', { name: 'Reject' }))
    await user.type(screen.getByLabelText('Rejection reason'), 'double-booked')
    await user.click(screen.getByRole('button', { name: 'Confirm reject' }))

    await waitFor(() =>
      expect(approvalsApi.reject).toHaveBeenCalledWith('org-1', 'approval-1', { reason: 'double-booked' }),
    )
  })

  it('a permission error while approving shows the friendly forbidden message', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([PENDING_APPROVAL])
    vi.mocked(approvalsApi.approve).mockRejectedValue(
      new AxiosError('fail', undefined, undefined, undefined, { status: 403, data: {} } as never),
    )
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('book appointment')

    await user.click(screen.getByRole('button', { name: 'Approve' }))

    expect(await screen.findByText("You don't have permission to perform this action.")).toBeInTheDocument()
  })

  it('filtering by status re-fetches with the selected status', async () => {
    vi.mocked(approvalsApi.list).mockResolvedValue([])
    const user = userEvent.setup()

    renderPage()
    await waitFor(() => expect(approvalsApi.list).toHaveBeenCalledWith('org-1', 'PENDING'))

    await user.selectOptions(screen.getByLabelText('Filter by status'), 'EXECUTED')

    await waitFor(() => expect(approvalsApi.list).toHaveBeenCalledWith('org-1', 'EXECUTED'))
  })
})
