/** Mirrors com.aiagent.platform.calendar.dto.* / CalendarConnectionStatus exactly. */

export type CalendarConnectionStatus = 'NOT_CONNECTED' | 'CONNECTED' | 'ERROR' | 'DISCONNECTED'

export interface CalendarConnectionResponse {
  status: CalendarConnectionStatus
  externalAccountId: string | null
  selectedCalendarId: string | null
  selectedCalendarSummary: string | null
  selectedCalendarTimezone: string | null
}

export interface GoogleCalendarListItemResponse {
  id: string
  summary: string | null
  timezone: string | null
  primary: boolean
}

export interface ConnectGoogleCalendarResponse {
  authorizationUrl: string
}

export interface SelectCalendarRequest {
  calendarId: string
}
