import { apiClient } from './client'
import type {
  AgentGuardrailPolicyResponse,
  OrganizationGuardrailPolicyResponse,
  UpdateAgentGuardrailPolicyRequest,
  UpdateOrganizationGuardrailPolicyRequest,
} from '../types/guardrail'

/** Mirrors GuardrailController exactly. */
export const guardrailsApi = {
  getOrganizationPolicy: (organizationId: string) =>
    apiClient.get<OrganizationGuardrailPolicyResponse>(`/api/organizations/${organizationId}/guardrails`).then((r) => r.data),

  updateOrganizationPolicy: (organizationId: string, request: UpdateOrganizationGuardrailPolicyRequest) =>
    apiClient.put<OrganizationGuardrailPolicyResponse>(`/api/organizations/${organizationId}/guardrails`, request).then((r) => r.data),

  getAgentPolicy: (organizationId: string, agentId: string) =>
    apiClient
      .get<AgentGuardrailPolicyResponse>(`/api/organizations/${organizationId}/guardrails/agents/${agentId}`)
      .then((r) => r.data),

  updateAgentPolicy: (organizationId: string, agentId: string, request: UpdateAgentGuardrailPolicyRequest) =>
    apiClient
      .put<AgentGuardrailPolicyResponse>(`/api/organizations/${organizationId}/guardrails/agents/${agentId}`, request)
      .then((r) => r.data),
}
