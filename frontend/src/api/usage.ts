import { apiClient } from './client'
import type { UsageFilters, UsageSummaryResponse } from '../types/usage'

/** Mirrors UsageController exactly (/api/organizations/{organizationId}/usage) -- filtering and pagination are entirely server-side. */
export const usageApi = {
  get: (organizationId: string, filters: UsageFilters) =>
    apiClient
      .get<UsageSummaryResponse>(`/api/organizations/${organizationId}/usage`, { params: filters })
      .then((r) => r.data),
}
