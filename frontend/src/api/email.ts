import { apiClient } from './client'
import type { EmailConfigResponse } from '../types/email'

/** Mirrors EmailConfigController exactly -- read-only, since SMTP is environment-configured server-wide (see that controller's Javadoc), not a per-organization connection. */
export const emailApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<EmailConfigResponse>(`/api/organizations/${organizationId}/integrations/email`).then((r) => r.data),
}
