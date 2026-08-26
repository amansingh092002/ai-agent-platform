import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { GuardrailsTab } from './GuardrailsTab'
import { guardrailsApi } from '../../api/guardrails'
import type { OrganizationGuardrailPolicyResponse } from '../../types/guardrail'

vi.mock('../../api/guardrails', () => ({
  guardrailsApi: {
    getOrganizationPolicy: vi.fn(),
    updateOrganizationPolicy: vi.fn(),
    getAgentPolicy: vi.fn(),
    updateAgentPolicy: vi.fn(),
  },
}))

const EMPTY_POLICY: OrganizationGuardrailPolicyResponse = {
  blockedTopics: [],
  escalationTopics: [],
  piiAction: null,
  forbiddenOutputPhrases: [],
  requiredDisclaimer: null,
  maxResponseLength: null,
  maxEmailRecipients: null,
  blockedEmailDomains: [],
  transferToHumanEnabled: null,
  businessHoursEnabled: null,
  businessHoursStart: null,
  businessHoursEnd: null,
  businessHoursTimezone: null,
  requireApprovalForAllTools: null,
  promptInjectionAction: null,
}

describe('GuardrailsTab', () => {
  beforeEach(() => {
    vi.mocked(guardrailsApi.getOrganizationPolicy).mockReset()
    vi.mocked(guardrailsApi.updateOrganizationPolicy).mockReset()
  })

  it('a read-only viewer sees a message instead of the form', async () => {
    vi.mocked(guardrailsApi.getOrganizationPolicy).mockResolvedValue(EMPTY_POLICY)

    render(<GuardrailsTab organizationId="org-1" canManage={false} />)

    expect(await screen.findByText('Only owners and admins can manage guardrail settings.')).toBeInTheDocument()
  })

  it('an owner can edit and save blocked topics', async () => {
    vi.mocked(guardrailsApi.getOrganizationPolicy).mockResolvedValue(EMPTY_POLICY)
    vi.mocked(guardrailsApi.updateOrganizationPolicy).mockResolvedValue(EMPTY_POLICY)
    const user = userEvent.setup()

    render(<GuardrailsTab organizationId="org-1" canManage={true} />)
    await user.type(await screen.findByLabelText('Topics to refuse'), 'cryptocurrency advice')
    await user.click(screen.getByRole('button', { name: 'Save guardrails' }))

    await waitFor(() =>
      expect(guardrailsApi.updateOrganizationPolicy).toHaveBeenCalledWith(
        'org-1',
        expect.objectContaining({ blockedTopics: ['cryptocurrency advice'] }),
      ),
    )
    expect(await screen.findByText('Guardrails saved.')).toBeInTheDocument()
  })
})
