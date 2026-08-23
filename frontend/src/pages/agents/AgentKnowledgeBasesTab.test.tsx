import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { AgentKnowledgeBasesTab } from './AgentKnowledgeBasesTab'
import { knowledgeApi } from '../../api/knowledge'
import type { KnowledgeBaseResponse } from '../../types/knowledge'

vi.mock('../../api/knowledge', () => ({
  knowledgeApi: {
    listKnowledgeBases: vi.fn(),
    listAgentKnowledgeBases: vi.fn(),
    updateAgentKnowledgeBases: vi.fn(),
  },
}))

const KB_A: KnowledgeBaseResponse = {
  id: 'kb-a',
  organizationId: 'org-1',
  name: 'Support Docs',
  description: 'FAQ content',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
}

const KB_B: KnowledgeBaseResponse = {
  id: 'kb-b',
  organizationId: 'org-1',
  name: 'Product Specs',
  description: null,
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
}

function renderTab(organizationId: string, agentId: string) {
  return render(
    <MemoryRouter>
      <AgentKnowledgeBasesTab organizationId={organizationId} agentId={agentId} />
    </MemoryRouter>,
  )
}

describe('AgentKnowledgeBasesTab', () => {
  beforeEach(() => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockReset()
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockReset()
    vi.mocked(knowledgeApi.updateAgentKnowledgeBases).mockReset()
  })

  it('shows every organization knowledge base with none checked when the agent has no attachments', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([])

    renderTab('org-1', 'agent-1')

    expect(await screen.findByText('Support Docs')).toBeInTheDocument()
    expect(screen.getByText('Product Specs')).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: /Support Docs/ })).not.toBeChecked()
    expect(screen.getByRole('checkbox', { name: /Product Specs/ })).not.toBeChecked()
  })

  it('pre-checks the knowledge bases already attached to the agent', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([KB_A])

    renderTab('org-1', 'agent-1')

    await screen.findByText('Support Docs')
    expect(screen.getByRole('checkbox', { name: /Support Docs/ })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: /Product Specs/ })).not.toBeChecked()
  })

  it('saves the full replacement selection when toggled and saved', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([KB_A])
    vi.mocked(knowledgeApi.updateAgentKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    const user = userEvent.setup()

    renderTab('org-1', 'agent-1')
    await screen.findByText('Support Docs')

    await user.click(screen.getByRole('checkbox', { name: /Product Specs/ }))
    await user.click(screen.getByRole('button', { name: 'Save selection' }))

    await waitFor(() =>
      expect(knowledgeApi.updateAgentKnowledgeBases).toHaveBeenCalledWith('org-1', 'agent-1', {
        knowledgeBaseIds: ['kb-a', 'kb-b'],
      }),
    )
    expect(await screen.findByText('Knowledge base selection saved.')).toBeInTheDocument()
  })

  it('unchecking a previously attached knowledge base removes it from the saved selection', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([KB_A, KB_B])
    vi.mocked(knowledgeApi.updateAgentKnowledgeBases).mockResolvedValue([KB_B])
    const user = userEvent.setup()

    renderTab('org-1', 'agent-1')
    await screen.findByText('Support Docs')

    await user.click(screen.getByRole('checkbox', { name: /Support Docs/ }))
    await user.click(screen.getByRole('button', { name: 'Save selection' }))

    await waitFor(() =>
      expect(knowledgeApi.updateAgentKnowledgeBases).toHaveBeenCalledWith('org-1', 'agent-1', {
        knowledgeBaseIds: ['kb-b'],
      }),
    )
  })

  it('shows an empty state with a link to Knowledge Bases when the organization has none', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([])
    vi.mocked(knowledgeApi.listAgentKnowledgeBases).mockResolvedValue([])

    renderTab('org-1', 'agent-1')

    expect(await screen.findByText('No knowledge bases in this organization yet')).toBeInTheDocument()
  })
})
