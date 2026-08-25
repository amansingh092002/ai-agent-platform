import { apiClient } from './client'
import type {
  BillingResponse,
  BillingUsageResponse,
  CheckoutRequest,
  CheckoutResponse,
  PlanCatalogEntry,
  PortalResponse,
} from '../types/billing'

/** Mirrors BillingController exactly. Every write (checkout/portal/cancel) requires ORGANIZATION_MANAGE server-side -- this client never computes or sends an authoritative plan/price/subscription value itself, only which plan the customer picked. */
export const billingApi = {
  getBilling: (organizationId: string) =>
    apiClient.get<BillingResponse>(`/api/organizations/${organizationId}/billing`).then((r) => r.data),

  getUsage: (organizationId: string) =>
    apiClient.get<BillingUsageResponse>(`/api/organizations/${organizationId}/billing/usage`).then((r) => r.data),

  getPlanCatalog: (organizationId: string) =>
    apiClient.get<PlanCatalogEntry[]>(`/api/organizations/${organizationId}/billing/plans`).then((r) => r.data),

  checkout: (organizationId: string, request: CheckoutRequest) =>
    apiClient.post<CheckoutResponse>(`/api/organizations/${organizationId}/billing/checkout`, request).then((r) => r.data),

  portal: (organizationId: string) =>
    apiClient.post<PortalResponse>(`/api/organizations/${organizationId}/billing/portal`).then((r) => r.data),

  cancel: (organizationId: string) =>
    apiClient.post<BillingResponse>(`/api/organizations/${organizationId}/billing/cancel`).then((r) => r.data),
}
