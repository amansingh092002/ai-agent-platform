import { apiClient } from './client'
import type { DashboardOverviewResponse } from '../types/dashboard'

/** Mirrors DashboardController exactly (/api/dashboard/overview). */
export const dashboardApi = {
  overview: (organizationId: string) =>
    apiClient
      .get<DashboardOverviewResponse>('/api/dashboard/overview', { params: { organizationId } })
      .then((r) => r.data),
}
