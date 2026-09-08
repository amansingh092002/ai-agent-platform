import { apiClient } from './client'
import type { CustomerProfileResponse, CustomerSummary, CustomerTimelineResponse } from '../types/customer'

/** Mirrors CustomerController exactly (/api/organizations/{organizationId}/customers/**). */
export const customersApi = {
  list: (organizationId: string) => apiClient.get<CustomerSummary[]>(`/api/organizations/${organizationId}/customers`).then((r) => r.data),

  getProfile: (organizationId: string, customerId: string) =>
    apiClient.get<CustomerProfileResponse>(`/api/organizations/${organizationId}/customers/${customerId}`).then((r) => r.data),

  getTimeline: (organizationId: string, customerId: string, page = 0, size = 20) =>
    apiClient
      .get<CustomerTimelineResponse>(`/api/organizations/${organizationId}/customers/${customerId}/timeline`, { params: { page, size } })
      .then((r) => r.data),
}
