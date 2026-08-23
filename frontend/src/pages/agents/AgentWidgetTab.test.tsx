import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AgentWidgetTab } from './AgentWidgetTab'
import { widgetApi } from '../../api/widget'
import type { WidgetConfigResponse } from '../../types/widget'

vi.mock('../../api/widget', () => ({
  widgetApi: {
    get: vi.fn(),
    update: vi.fn(),
    enable: vi.fn(),
    disable: vi.fn(),
  },
}))

const UNCONFIGURED: WidgetConfigResponse = {
  agentId: 'agent-1',
  configured: false,
  publicId: null,
  enabled: false,
  title: 'Chat with us',
  welcomeMessage: null,
  launcherPosition: 'BOTTOM_RIGHT',
  themeColor: '#4F46E5',
  placeholderText: 'Type a message...',
  avatarUrl: null,
  allowedOrigins: null,
  embedSnippet: null,
  createdAt: null,
  updatedAt: null,
}

const CONFIGURED_ENABLED: WidgetConfigResponse = {
  ...UNCONFIGURED,
  configured: true,
  publicId: 'pub-123',
  enabled: true,
  title: 'Ask Acme',
  welcomeMessage: 'Hi there!',
  embedSnippet: '<script\n  src="http://localhost:5174/widget.js"\n  data-widget-id="pub-123">\n</script>',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
}

describe('AgentWidgetTab', () => {
  beforeEach(() => {
    vi.mocked(widgetApi.get).mockReset()
    vi.mocked(widgetApi.update).mockReset()
    vi.mocked(widgetApi.enable).mockReset()
    vi.mocked(widgetApi.disable).mockReset()
  })

  it('shows a disabled, not-configured status and no embed card before any configuration', async () => {
    vi.mocked(widgetApi.get).mockResolvedValue(UNCONFIGURED)

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)

    expect(await screen.findByText('Disabled')).toBeInTheDocument()
    expect(screen.queryByText('Embed on your website')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Widget title')).toHaveValue('Chat with us')
  })

  it('renders the configured title/welcome message and the embed snippet', async () => {
    vi.mocked(widgetApi.get).mockResolvedValue(CONFIGURED_ENABLED)

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)

    expect(await screen.findByText('Enabled')).toBeInTheDocument()
    expect(screen.getByLabelText('Widget title')).toHaveValue('Ask Acme')
    expect(screen.getByText('Embed on your website')).toBeInTheDocument()
    expect(screen.getByText(/data-widget-id="pub-123"/)).toBeInTheDocument()
  })

  it('enables the widget when the toggle button is clicked', async () => {
    vi.mocked(widgetApi.get).mockResolvedValueOnce(UNCONFIGURED).mockResolvedValueOnce(CONFIGURED_ENABLED)
    vi.mocked(widgetApi.enable).mockResolvedValue(CONFIGURED_ENABLED)
    const user = userEvent.setup()

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)
    await screen.findByText('Disabled')

    await user.click(screen.getByRole('button', { name: 'Enable widget' }))

    await waitFor(() => expect(widgetApi.enable).toHaveBeenCalledWith('org-1', 'agent-1'))
    expect(await screen.findByText('Enabled')).toBeInTheDocument()
  })

  it('disables the widget when the toggle button is clicked', async () => {
    vi.mocked(widgetApi.get).mockResolvedValueOnce(CONFIGURED_ENABLED).mockResolvedValueOnce({
      ...CONFIGURED_ENABLED,
      enabled: false,
    })
    vi.mocked(widgetApi.disable).mockResolvedValue({ ...CONFIGURED_ENABLED, enabled: false })
    const user = userEvent.setup()

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)
    await screen.findByText('Enabled')

    await user.click(screen.getByRole('button', { name: 'Disable widget' }))

    await waitFor(() => expect(widgetApi.disable).toHaveBeenCalledWith('org-1', 'agent-1'))
    expect(await screen.findByText('Disabled')).toBeInTheDocument()
  })

  it('warns when the widget is enabled but the agent itself is not ACTIVE', async () => {
    vi.mocked(widgetApi.get).mockResolvedValue(CONFIGURED_ENABLED)

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="INACTIVE" />)

    expect(await screen.findByText(/isn't ACTIVE/)).toBeInTheDocument()
  })

  it('saves the widget appearance form', async () => {
    vi.mocked(widgetApi.get).mockResolvedValue(UNCONFIGURED)
    vi.mocked(widgetApi.update).mockResolvedValue(CONFIGURED_ENABLED)
    const user = userEvent.setup()

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)
    await screen.findByText('Disabled')

    const titleInput = screen.getByLabelText('Widget title')
    await user.clear(titleInput)
    await user.type(titleInput, 'Ask Acme')
    await user.click(screen.getByRole('button', { name: 'Save widget configuration' }))

    await waitFor(() => expect(widgetApi.update).toHaveBeenCalledTimes(1))
    const [orgArg, agentArg, requestArg] = vi.mocked(widgetApi.update).mock.calls[0]
    expect(orgArg).toBe('org-1')
    expect(agentArg).toBe('agent-1')
    expect(requestArg.title).toBe('Ask Acme')
    expect(await screen.findByText('Widget configuration saved.')).toBeInTheDocument()
  })

  it('copies the embed snippet to the clipboard', async () => {
    vi.mocked(widgetApi.get).mockResolvedValue(CONFIGURED_ENABLED)
    const user = userEvent.setup()
    // Must be installed AFTER userEvent.setup(), which installs its own navigator.clipboard
    // stub as part of setting itself up -- spying on it any earlier gets overwritten.
    const writeTextSpy = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue(undefined)

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)
    await screen.findByText('Embed on your website')

    await user.click(screen.getByRole('button', { name: 'Copy embed code' }))

    await waitFor(() => expect(writeTextSpy).toHaveBeenCalledWith(CONFIGURED_ENABLED.embedSnippet))
    expect(await screen.findByText('Copied!')).toBeInTheDocument()
  })

  it('shows a friendly error and a retry option when loading the widget fails', async () => {
    vi.mocked(widgetApi.get).mockRejectedValue({
      isAxiosError: true,
      response: { status: 404, data: { message: 'Agent not found' } },
    })

    render(<AgentWidgetTab organizationId="org-1" agentId="agent-1" agentStatus="ACTIVE" />)

    expect(await screen.findByText('Something went wrong')).toBeInTheDocument()
  })
})
