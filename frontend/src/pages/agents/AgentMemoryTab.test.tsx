import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AgentMemoryTab } from './AgentMemoryTab'
import { memoryApi } from '../../api/memory'
import { toolsApi } from '../../api/tools'
import type { AgentMemoryResponse } from '../../types/memory'
import type { AvailableToolResponse } from '../../types/tool'

vi.mock('../../api/memory', () => ({
  memoryApi: {
    list: vi.fn(),
    delete: vi.fn(),
  },
}))

vi.mock('../../api/tools', () => ({
  toolsApi: {
    listAvailable: vi.fn(),
  },
}))

const SAVE_MEMORY_TOOL_ENABLED: AvailableToolResponse = {
  toolName: 'save_memory',
  displayName: 'Save Memory',
  description: 'Save a durable fact.',
  category: 'MEMORY',
  riskLevel: 'LOW_RISK',
  requiresConfiguration: false,
  configurationSchema: null,
  enabled: true,
  configurationJson: null,
  policy: null,
  effectivePolicy: 'AUTO_EXECUTE',
}

const SAVE_MEMORY_TOOL_DISABLED: AvailableToolResponse = { ...SAVE_MEMORY_TOOL_ENABLED, enabled: false }

const BUDGET_MEMORY: AgentMemoryResponse = {
  id: 'mem-1',
  memoryType: 'PREFERENCE',
  key: 'budget',
  value: '80 lakh',
  source: 'CONVERSATION',
  confidence: 'HIGH',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
}

function renderTab() {
  return render(<AgentMemoryTab organizationId="org-1" agentId="agent-1" />)
}

describe('AgentMemoryTab', () => {
  beforeEach(() => {
    vi.mocked(memoryApi.list).mockReset()
    vi.mocked(memoryApi.delete).mockReset()
    vi.mocked(toolsApi.listAvailable).mockReset()
  })

  it('shows Enabled when save_memory is enabled for the agent', async () => {
    vi.mocked(memoryApi.list).mockResolvedValue([])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_ENABLED])

    renderTab()

    expect(await screen.findByText('Enabled')).toBeInTheDocument()
  })

  it('shows Disabled and a hint when save_memory is not enabled', async () => {
    vi.mocked(memoryApi.list).mockResolvedValue([])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_DISABLED])

    renderTab()

    expect(await screen.findByText('Disabled')).toBeInTheDocument()
    expect(screen.getByText(/Enable the "Save Memory"/)).toBeInTheDocument()
  })

  it('shows an empty state when nothing has been learned yet', async () => {
    vi.mocked(memoryApi.list).mockResolvedValue([])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_ENABLED])

    renderTab()

    expect(await screen.findByText('No memory yet')).toBeInTheDocument()
  })

  it('lists learned facts with their key and value', async () => {
    vi.mocked(memoryApi.list).mockResolvedValue([BUDGET_MEMORY])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_ENABLED])

    const { container } = renderTab()

    await waitFor(() => expect(container.textContent).toContain('80 lakh'))
    expect(container.textContent).toContain('budget')
  })

  it('deleting a fact calls the API and refreshes the list', async () => {
    vi.mocked(memoryApi.list).mockResolvedValueOnce([BUDGET_MEMORY]).mockResolvedValueOnce([])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_ENABLED])
    vi.mocked(memoryApi.delete).mockResolvedValue(undefined)
    const user = userEvent.setup()

    renderTab()
    await screen.findByRole('button', { name: 'Delete' })
    await user.click(screen.getByRole('button', { name: 'Delete' }))

    await waitFor(() => expect(memoryApi.delete).toHaveBeenCalledWith('org-1', 'agent-1', 'mem-1'))
    await waitFor(() => expect(screen.getByText('No memory yet')).toBeInTheDocument())
  })

  it('a failed deletion shows a friendly error without crashing', async () => {
    vi.mocked(memoryApi.list).mockResolvedValue([BUDGET_MEMORY])
    vi.mocked(toolsApi.listAvailable).mockResolvedValue([SAVE_MEMORY_TOOL_ENABLED])
    vi.mocked(memoryApi.delete).mockRejectedValue(new Error('network error'))
    const user = userEvent.setup()

    renderTab()
    await screen.findByRole('button', { name: 'Delete' })
    await user.click(screen.getByRole('button', { name: 'Delete' }))

    await waitFor(() => expect(screen.getByText('An unexpected error occurred.')).toBeInTheDocument())
  })
})
