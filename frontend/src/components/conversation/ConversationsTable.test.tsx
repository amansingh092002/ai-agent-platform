import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { ConversationsTable } from './ConversationsTable'
import type { ConversationSummaryResponse } from '../../types/conversation'

const WEB_CONVERSATION: ConversationSummaryResponse = {
  id: 'conv-1',
  organizationId: 'org-1',
  agentId: 'agent-1',
  visitorId: 'visitor-1',
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
  channel: 'WEB',
  customerId: null,
}

const LINKED_CONVERSATION: ConversationSummaryResponse = {
  ...WEB_CONVERSATION,
  id: 'conv-2',
  channel: 'WHATSAPP',
  customerId: 'customer-1',
}

function renderTable(props: Partial<React.ComponentProps<typeof ConversationsTable>> = {}) {
  return render(
    <MemoryRouter>
      <ConversationsTable organizationId="org-1" conversations={[WEB_CONVERSATION, LINKED_CONVERSATION]} {...props} />
    </MemoryRouter>,
  )
}

describe('ConversationsTable -- Client/Admin conversation list', () => {
  it('admin mode shows the raw conversation id column, unchanged', () => {
    renderTable({ mode: 'admin' })

    expect(screen.getByText('Conversation ID')).toBeInTheDocument()
    expect(screen.getByText('conv-1')).toBeInTheDocument()
  })

  it('client mode replaces the raw id with Channel + Customer, never a raw conversation id', () => {
    renderTable({ mode: 'client' })

    expect(screen.getByText('Channel')).toBeInTheDocument()
    expect(screen.getByText('Customer')).toBeInTheDocument()
    expect(screen.queryByText('Conversation ID')).not.toBeInTheDocument()
    expect(screen.queryByText('conv-1')).not.toBeInTheDocument()
    expect(screen.queryByText('conv-2')).not.toBeInTheDocument()

    expect(screen.getByText('Website visitor')).toBeInTheDocument()
    expect(screen.getByText('View customer')).toBeInTheDocument()
  })

  it('client mode resolves the agent column to a name, never a raw agent id', () => {
    renderTable({ mode: 'client', showAgentColumn: true, agentNameById: { 'agent-1': 'Sales Assistant' } })

    expect(screen.getAllByText('Sales Assistant').length).toBe(2)
    expect(screen.queryByText('agent-1')).not.toBeInTheDocument()
  })
})
