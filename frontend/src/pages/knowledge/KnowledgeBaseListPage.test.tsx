import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { KnowledgeBaseListPage } from './KnowledgeBaseListPage'
import { knowledgeApi } from '../../api/knowledge'
import type { KnowledgeBaseResponse } from '../../types/knowledge'

vi.mock('../../api/knowledge', () => ({
  knowledgeApi: {
    listKnowledgeBases: vi.fn(),
    createKnowledgeBase: vi.fn(),
  },
}))

vi.mock('../../hooks/useCurrentOrganization', () => ({
  useCurrentOrganization: () => ({ organizationId: 'org-1', organization: undefined, isLoading: false }),
}))

vi.mock('../../context/UiModeContext', () => ({
  useUiMode: () => ({
    roleName: 'OWNER',
    permissions: new Set(),
    hasPermission: () => true,
    canAccessAdmin: true,
    mode: 'admin',
    isLoading: false,
    error: null,
  }),
}))

const mockNavigate = vi.fn()
vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom')
  return { ...actual, useNavigate: () => mockNavigate }
})

const KB: KnowledgeBaseResponse = {
  id: 'kb-1',
  organizationId: 'org-1',
  name: 'Support Docs',
  description: 'Answers for common support questions',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-02T00:00:00',
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/knowledge-bases']}>
      <Routes>
        <Route path="/organizations/:organizationId/knowledge-bases" element={<KnowledgeBaseListPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('KnowledgeBaseListPage', () => {
  beforeEach(() => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockReset()
    vi.mocked(knowledgeApi.createKnowledgeBase).mockReset()
    mockNavigate.mockReset()
  })

  it('shows an empty state with a create action when there are no knowledge bases', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([])

    renderPage()

    expect(await screen.findByText('No knowledge bases yet')).toBeInTheDocument()
  })

  it('lists existing knowledge bases', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([KB])

    renderPage()

    expect(await screen.findByText('Support Docs')).toBeInTheDocument()
    expect(screen.getByText('Answers for common support questions')).toBeInTheDocument()
  })

  it('creates a knowledge base and navigates to its detail page', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockResolvedValue([])
    vi.mocked(knowledgeApi.createKnowledgeBase).mockResolvedValue(KB)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('No knowledge bases yet')

    await user.click(screen.getByRole('button', { name: 'Create your first knowledge base' }))
    await user.type(screen.getByLabelText('Name'), 'Support Docs')
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Create knowledge base' }))

    await waitFor(() =>
      expect(knowledgeApi.createKnowledgeBase).toHaveBeenCalledWith('org-1', { name: 'Support Docs', description: null }),
    )
    await waitFor(() => expect(mockNavigate).toHaveBeenCalledWith('/organizations/org-1/knowledge-bases/kb-1'))
  })

  it('shows a friendly error and a retry option when loading fails', async () => {
    vi.mocked(knowledgeApi.listKnowledgeBases).mockRejectedValue({
      isAxiosError: true,
      response: { status: 500, data: { message: 'boom' } },
    })

    renderPage()

    expect(await screen.findByText('Something went wrong')).toBeInTheDocument()
  })
})
