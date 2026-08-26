import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AgentGuardrailsTab } from './AgentGuardrailsTab'
import { guardrailsApi } from '../../api/guardrails'
import type { AgentGuardrailPolicyResponse } from '../../types/guardrail'

vi.mock('../../api/guardrails', () => ({
  guardrailsApi: {
    getOrganizationPolicy: vi.fn(),
    updateOrganizationPolicy: vi.fn(),
    getAgentPolicy: vi.fn(),
    updateAgentPolicy: vi.fn(),
  },
}))

const EMPTY_POLICY: AgentGuardrailPolicyResponse = {
  blockedTopics: [],
  escalationTopics: [],
  piiAction: null,
  maxResponseLength: null,
  requireApprovalForAllTools: null,
  transferToHumanEnabled: null,
}

describe('AgentGuardrailsTab', () => {
  beforeEach(() => {
    vi.mocked(guardrailsApi.getAgentPolicy).mockReset()
    vi.mocked(guardrailsApi.updateAgentPolicy).mockReset()
  })

  it('shows existing overrides and saves an updated one', async () => {
    vi.mocked(guardrailsApi.getAgentPolicy).mockResolvedValue({ ...EMPTY_POLICY, blockedTopics: ['unsafe medical advice'] })
    vi.mocked(guardrailsApi.updateAgentPolicy).mockResolvedValue(EMPTY_POLICY)
    const user = userEvent.setup()

    render(<AgentGuardrailsTab organizationId="org-1" agentId="agent-1" />)
    expect(await screen.findByDisplayValue('unsafe medical advice')).toBeInTheDocument()

    await user.click(screen.getByRole('checkbox', { name: /Require human approval before ANY tool runs/ }))
    await user.click(screen.getByRole('button', { name: 'Save guardrails' }))

    await waitFor(() =>
      expect(guardrailsApi.updateAgentPolicy).toHaveBeenCalledWith(
        'org-1',
        'agent-1',
        expect.objectContaining({ requireApprovalForAllTools: true }),
      ),
    )
    expect(await screen.findByText('Guardrails saved.')).toBeInTheDocument()
  })
})
