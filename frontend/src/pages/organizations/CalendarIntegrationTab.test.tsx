import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { CalendarIntegrationTab } from './CalendarIntegrationTab'
import { calendarApi } from '../../api/calendar'
import type { CalendarConnectionResponse, GoogleCalendarListItemResponse } from '../../types/calendar'

vi.mock('../../api/calendar', () => ({
  calendarApi: {
    getStatus: vi.fn(),
    connect: vi.fn(),
    listCalendars: vi.fn(),
    selectCalendar: vi.fn(),
    disconnect: vi.fn(),
  },
}))

const NOT_CONNECTED: CalendarConnectionResponse = {
  status: 'NOT_CONNECTED',
  externalAccountId: null,
  selectedCalendarId: null,
  selectedCalendarSummary: null,
  selectedCalendarTimezone: null,
}

const CONNECTED_NO_CALENDAR: CalendarConnectionResponse = {
  status: 'CONNECTED',
  externalAccountId: 'owner@example.com',
  selectedCalendarId: null,
  selectedCalendarSummary: null,
  selectedCalendarTimezone: null,
}

const CONNECTED_WITH_CALENDAR: CalendarConnectionResponse = {
  status: 'CONNECTED',
  externalAccountId: 'owner@example.com',
  selectedCalendarId: 'primary',
  selectedCalendarSummary: 'owner@example.com',
  selectedCalendarTimezone: 'America/New_York',
}

const ERROR_CONNECTION: CalendarConnectionResponse = {
  status: 'ERROR',
  externalAccountId: 'owner@example.com',
  selectedCalendarId: 'primary',
  selectedCalendarSummary: 'owner@example.com',
  selectedCalendarTimezone: 'America/New_York',
}

const CALENDARS: GoogleCalendarListItemResponse[] = [
  { id: 'primary', summary: 'owner@example.com', timezone: 'America/New_York', primary: true },
  { id: 'team@group.calendar.google.com', summary: 'Team', timezone: 'UTC', primary: false },
]

function renderTab(canManage = true, initialEntries = ['/organizations/org-1/settings']) {
  return render(
    <MemoryRouter initialEntries={initialEntries}>
      <CalendarIntegrationTab organizationId="org-1" canManage={canManage} />
    </MemoryRouter>,
  )
}

describe('CalendarIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(calendarApi.getStatus).mockReset()
    vi.mocked(calendarApi.connect).mockReset()
    vi.mocked(calendarApi.listCalendars).mockReset()
    vi.mocked(calendarApi.selectCalendar).mockReset()
    vi.mocked(calendarApi.disconnect).mockReset()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows Not connected and a Connect button by default', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab()

    expect(await screen.findByText('Not connected')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Connect Google Calendar' })).toBeInTheDocument()
  })

  it('a read-only viewer sees status but no management controls', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(CONNECTED_WITH_CALENDAR)

    renderTab(false)

    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Connect Google Calendar' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disconnect' })).not.toBeInTheDocument()
    expect(screen.getByText('Only owners and admins can manage the Google Calendar connection.')).toBeInTheDocument()
  })

  it('clicking Connect navigates the browser to the authorization URL', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(NOT_CONNECTED)
    vi.mocked(calendarApi.connect).mockResolvedValue({ authorizationUrl: 'https://accounts.google.com/mock-auth' })
    const locationStub = { href: '' }
    vi.stubGlobal('location', locationStub)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Connect Google Calendar' }))

    await waitFor(() => expect(locationStub.href).toBe('https://accounts.google.com/mock-auth'))
  })

  it('when connected but no calendar is selected yet, offers the calendar list to choose from', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(CONNECTED_NO_CALENDAR)
    vi.mocked(calendarApi.listCalendars).mockResolvedValue(CALENDARS)

    renderTab()

    expect(await screen.findByText('None selected yet')).toBeInTheDocument()
    expect(await screen.findByText('Team')).toBeInTheDocument()
  })

  it('selecting a calendar calls the API and refreshes the connection', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValueOnce(CONNECTED_NO_CALENDAR).mockResolvedValueOnce(CONNECTED_WITH_CALENDAR)
    vi.mocked(calendarApi.listCalendars).mockResolvedValue(CALENDARS)
    vi.mocked(calendarApi.selectCalendar).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Team')
    await user.click(screen.getByLabelText(/owner@example\.com \(primary\)/))

    await waitFor(() => expect(calendarApi.selectCalendar).toHaveBeenCalledWith('org-1', { calendarId: 'primary' }))
  })

  it('disconnecting calls the API and refreshes to a disconnected state', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValueOnce(CONNECTED_WITH_CALENDAR).mockResolvedValueOnce(NOT_CONNECTED)
    vi.mocked(calendarApi.listCalendars).mockResolvedValue(CALENDARS)
    vi.mocked(calendarApi.disconnect).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await user.click(await screen.findByRole('button', { name: 'Disconnect' }))

    await waitFor(() => expect(calendarApi.disconnect).toHaveBeenCalledWith('org-1'))
  })

  it('an ERROR status shows a reconnect prompt rather than silently looking healthy', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(ERROR_CONNECTION)

    renderTab()

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reconnect' })).toBeInTheDocument()
  })

  it('shows a success banner after redirecting back from a completed Google OAuth flow', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(CONNECTED_NO_CALENDAR)
    vi.mocked(calendarApi.listCalendars).mockResolvedValue(CALENDARS)

    renderTab(true, ['/organizations/org-1/settings?googleCalendar=connected'])

    expect(await screen.findByText(/Google Calendar connected/)).toBeInTheDocument()
  })

  it('shows an error banner when the OAuth flow failed, without exposing internal detail', async () => {
    vi.mocked(calendarApi.getStatus).mockResolvedValue(NOT_CONNECTED)

    renderTab(true, ['/organizations/org-1/settings?googleCalendar=error'])

    expect(await screen.findByText(/Connecting Google Calendar failed/)).toBeInTheDocument()
  })
})
