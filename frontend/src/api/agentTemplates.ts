import { apiClient } from './client'
import type { AgentTemplate, AgentTemplateKey } from '../types/agentTemplate'

/** Mirrors AgentTemplateController exactly (/api/organizations/{organizationId}/agent-templates/**) -- read-only, any active member. */
export const agentTemplatesApi = {
  list: (organizationId: string) =>
    apiClient.get<AgentTemplate[]>(`/api/organizations/${organizationId}/agent-templates`).then((r) => r.data),

  get: (organizationId: string, key: AgentTemplateKey) =>
    apiClient.get<AgentTemplate>(`/api/organizations/${organizationId}/agent-templates/${key}`).then((r) => r.data),
}
