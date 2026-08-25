import { apiClient } from './client'
import type {
  CalendarConnectionResponse,
  ConnectGoogleCalendarResponse,
  GoogleCalendarListItemResponse,
  SelectCalendarRequest,
} from '../types/calendar'

/** Mirrors CalendarConnectionController exactly -- the OAuth callback itself is never called from the frontend (Google redirects the browser to it directly). */
export const calendarApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<CalendarConnectionResponse>(`/api/organizations/${organizationId}/calendar`).then((r) => r.data),

  connect: (organizationId: string) =>
    apiClient
      .get<ConnectGoogleCalendarResponse>(`/api/organizations/${organizationId}/calendar/google/connect`)
      .then((r) => r.data),

  listCalendars: (organizationId: string) =>
    apiClient
      .get<GoogleCalendarListItemResponse[]>(`/api/organizations/${organizationId}/calendar/google/calendars`)
      .then((r) => r.data),

  selectCalendar: (organizationId: string, request: SelectCalendarRequest) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/calendar/google/calendar`, request).then((r) => r.data),

  disconnect: (organizationId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/calendar/google`).then((r) => r.data),
}
