import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError } from 'axios'
import { AgentToolsTab } from './AgentToolsTab'
import { toolsApi } from '../../api/tools'
import { useUiMode } from '../../context/UiModeContext'
import type { AvailableToolResponse } from '../../types/tool'

vi.mock('../../api/tools', () => ({
  toolsApi: {
    listAvailable: vi.fn(),
    listConfigured: vi.fn(),
    replace: vi.fn(),
    patch: vi.fn(),
  },
}))

vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))

function mockMode(mode: 'client' | 'admin') {
  vi.mocked(useUiMode).mockReturnValue({
    roleName: null,
    permissions: new Set(),
    hasPermission: vi.fn(),
    canAccessAdmin: mode === 'admin',
    mode,
    isLoading: false,
    error: null,
  })
}

const KNOWLEDGE_TOOL: AvailableToolResponse = {
  toolName: 'search_knowledge_base',
  displayName: 'Knowledge Search',
  description: 'Search this agent\'s attached knowledge base.',
  category: 'KNOWLEDGE',
  riskLevel: 'READ_ONLY',
  requiresConfiguration: false,
  configurationSchema: null,
  enabled: false,
  configurationJson: null,
  policy: null,
  effectivePolicy: 'AUTO_EXECUTE',
}

const LEAD_TOOL: AvailableToolResponse = {
  toolName: 'capture_lead',
  displayName: 'Lead Capture',
  description: 'Capture a qualified sales lead.',
  category: 'LEAD_MANAGEMENT',
  riskLevel: 'LOW_RISK',
  requiresConfiguration: false,
  configurationSchema: null,
  enabled: true,
  configurationJson: null,
  policy: null,
  effectivePolicy: 'AUTO_EXECUTE',
}

const AVAILABILITY_TOOL: AvailableToolResponse = {
  toolName: 'check_availability',
  displayName: 'Check Availability',
  description: 'Check appointment availability.',
  category: 'CALENDAR',
  riskLevel: 'READ_ONLY',
  requiresConfiguration: true,
  configurationSchema: { type: 'object', properties: {} },
  enabled: false,
  configurationJson: '{"timezone":"America/New_York","businessStartHour":8,"businessEndHour":18,"slotDurationMinutes":45,"workingDays":["MONDAY","TUESDAY"]}',
  policy: null,
  effectivePolicy: 'AUTO_EXECUTE',
}

const BOOKING_TOOL: AvailableToolResponse = {
  toolName: 'book_appointment',
  displayName: 'Book Appointment',
  description: 'Book an appointment.',
  category: 'CALENDAR',
  riskLevel: 'HIGH_RISK',
  requiresConfiguration: false,
  configurationSchema: null,
  enabled: true,
  configurationJson: null,
  policy: null,
  effectivePolicy: 'REQUIRE_APPROVAL',
}

function renderTab() {
  return render(<AgentToolsTab organizationId="org-1" agentId="agent-1" />)
}

describe('AgentToolsTab', () => {
  beforeEach(() => {
    vi.mocked(toolsApi.listAvailable).mockReset()
    vi.mocked(toolsApi.patch).mockReset()
    mockMode('admin')
  })

  it('shows a loading state before the tools resolve', () => {
    vi.mocked(toolsApi.listAvailable).mockReturnValue(new Promise(() => {}))

    renderTab()

    expect(screen.getByText('Loading tools...')).toBeInTheDocument()
  })

  it('displays every available tool with its category, risk, and on/off state', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([KNOWLEDGE_TOOL, LEAD_TOOL])

    renderTab()

    expect(await screen.findByText('Knowledge Search')).toBeInTheDocument()
    expect(screen.getByText('Lead Capture')).toBeInTheDocument()
    expect(screen.getByText('KNOWLEDGE')).toBeInTheDocument()
    expect(screen.getByText('LEAD_MANAGEMENT')).toBeInTheDocument()
    expect(screen.getByText('READ ONLY')).toBeInTheDocument()
    expect(screen.getByText('LOW RISK')).toBeInTheDocument()
    expect(screen.getByText('OFF')).toBeInTheDocument()
    expect(screen.getByText('ON')).toBeInTheDocument()
  })

  it('shows a retryable error state when loading fails', async () => {
    vi.mocked(toolsApi.listAvailable).mockRejectedValue(
      new AxiosError('fail', undefined, undefined, undefined, { status: 500, data: {} } as never),
    )

    renderTab()

    expect(await screen.findByText('Something went wrong')).toBeInTheDocument()
  })

  it('enabling a disabled tool calls patch with enabled true and refreshes the list', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([KNOWLEDGE_TOOL]);
    vi.mocked(toolsApi.patch).mockResolvedValue({
      id: 'id-1',
      agentId: 'agent-1',
      toolName: 'search_knowledge_base',
      enabled: true,
      configurationJson: null,
      policy: null,
      createdAt: '2026-01-01T00:00:00',
      updatedAt: '2026-01-01T00:00:00',
    })
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Knowledge Search')

    await user.click(screen.getByRole('button', { name: 'Enable' }))

    await waitFor(() =>
      expect(toolsApi.patch).toHaveBeenCalledWith('org-1', 'agent-1', 'search_knowledge_base', { enabled: true }),
    )
    expect(toolsApi.listAvailable).toHaveBeenCalledTimes(2) // initial load + reload after the toggle
  })

  it('disabling an enabled tool calls patch with enabled false', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([LEAD_TOOL])
    vi.mocked(toolsApi.patch).mockResolvedValue({
      id: 'id-2',
      agentId: 'agent-1',
      toolName: 'capture_lead',
      enabled: false,
      configurationJson: null,
      policy: null,
      createdAt: '2026-01-01T00:00:00',
      updatedAt: '2026-01-01T00:00:00',
    })
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Lead Capture')

    await user.click(screen.getByRole('button', { name: 'Disable' }))

    await waitFor(() => expect(toolsApi.patch).toHaveBeenCalledWith('org-1', 'agent-1', 'capture_lead', { enabled: false }))
  })

  it('a permission error while toggling shows the friendly forbidden message', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([KNOWLEDGE_TOOL])
    vi.mocked(toolsApi.patch).mockRejectedValue(
      new AxiosError('fail', undefined, undefined, undefined, { status: 403, data: {} } as never),
    )
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Knowledge Search')

    await user.click(screen.getByRole('button', { name: 'Enable' }))

    expect(await screen.findByText("You don't have permission to perform this action.")).toBeInTheDocument()
  })

  it('only shows a Configure button for tools that require configuration', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([KNOWLEDGE_TOOL, AVAILABILITY_TOOL])

    renderTab()
    await screen.findByText('Knowledge Search')

    expect(screen.getAllByRole('button', { name: 'Configure' })).toHaveLength(1)
  })

  it('client mode: renders as "Actions" and hides raw-JSON configuration for any tool other than the one with a purpose-built form', async () => {
    mockMode('client')
    const rawJsonConfigTool: AvailableToolResponse = {
      ...LEAD_TOOL,
      toolName: 'some_other_tool',
      displayName: 'Some Other Tool',
      requiresConfiguration: true,
      configurationJson: '{"secretInternalSetting":"value"}',
    }
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([AVAILABILITY_TOOL, rawJsonConfigTool])

    renderTab()
    await screen.findByText('Check Availability')

    expect(screen.getByRole('heading', { name: 'Actions' })).toBeInTheDocument()
    // the availability tool keeps its business-friendly (timezone/hours/days) Configure form
    expect(screen.getAllByRole('button', { name: 'Configure' })).toHaveLength(1)
    // never a route to the raw-JSON fallback form for any other tool in client mode
    expect(screen.queryByText('Some Other Tool')).toBeInTheDocument()
  })

  it('opens the configuration modal pre-filled from the saved configuration and saves edits', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([AVAILABILITY_TOOL])
    vi.mocked(toolsApi.patch).mockResolvedValue({
      id: 'id-3',
      agentId: 'agent-1',
      toolName: 'check_availability',
      enabled: false,
      configurationJson: '{}',
      policy: null,
      createdAt: '2026-01-01T00:00:00',
      updatedAt: '2026-01-01T00:00:00',
    })
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Check Availability')
    await user.click(screen.getByRole('button', { name: 'Configure' }))

    expect(await screen.findByDisplayValue('America/New_York')).toBeInTheDocument()
    expect(screen.getByDisplayValue('45')).toBeInTheDocument()

    await user.clear(screen.getByLabelText('Timezone'))
    await user.type(screen.getByLabelText('Timezone'), 'UTC')
    await user.click(screen.getByRole('button', { name: 'Save configuration' }))

    await waitFor(() => expect(toolsApi.patch).toHaveBeenCalledWith('org-1', 'agent-1', 'check_availability', {
      configurationJson: JSON.stringify({
        timezone: 'UTC',
        businessStartHour: 8,
        businessEndHour: 18,
        slotDurationMinutes: 45,
        workingDays: ['MONDAY', 'TUESDAY'],
      }),
    }))
  })

  it('cancelling the configuration modal does not call patch', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([AVAILABILITY_TOOL])
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Check Availability')
    await user.click(screen.getByRole('button', { name: 'Configure' }))
    await user.click(screen.getByRole('button', { name: 'Cancel' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(toolsApi.patch).not.toHaveBeenCalled()
  })

  it('shows each tool\'s current effective policy in its selector', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([KNOWLEDGE_TOOL, BOOKING_TOOL])

    renderTab()

    expect(await screen.findByLabelText('Knowledge Search policy')).toHaveValue('AUTO_EXECUTE')
    expect(screen.getByLabelText('Book Appointment policy')).toHaveValue('REQUIRE_APPROVAL')
  })

  it('changing a tool\'s policy calls patch with the new policy and refreshes', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([BOOKING_TOOL])
    vi.mocked(toolsApi.patch).mockResolvedValue({
      id: 'id-4',
      agentId: 'agent-1',
      toolName: 'book_appointment',
      enabled: true,
      configurationJson: null,
      policy: 'AUTO_EXECUTE',
      createdAt: '2026-01-01T00:00:00',
      updatedAt: '2026-01-01T00:00:00',
    })
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Book Appointment')

    await user.selectOptions(screen.getByLabelText('Book Appointment policy'), 'AUTO_EXECUTE')

    await waitFor(() =>
      expect(toolsApi.patch).toHaveBeenCalledWith('org-1', 'agent-1', 'book_appointment', { policy: 'AUTO_EXECUTE' }),
    )
    expect(toolsApi.listAvailable).toHaveBeenCalledTimes(2)
  })

  it('a permission error while changing policy shows the friendly forbidden message', async () => {
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([BOOKING_TOOL])
    vi.mocked(toolsApi.patch).mockRejectedValue(
      new AxiosError('fail', undefined, undefined, undefined, { status: 403, data: {} } as never),
    )
    const user = userEvent.setup()

    renderTab()
    await screen.findByText('Book Appointment')

    await user.selectOptions(screen.getByLabelText('Book Appointment policy'), 'DENY')

    expect(await screen.findByText("You don't have permission to perform this action.")).toBeInTheDocument()
  })
})
