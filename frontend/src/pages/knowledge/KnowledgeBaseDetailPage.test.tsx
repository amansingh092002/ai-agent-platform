import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AxiosError, AxiosHeaders } from 'axios'
import { KnowledgeBaseDetailPage } from './KnowledgeBaseDetailPage'
import { knowledgeApi } from '../../api/knowledge'
import type { KnowledgeBaseResponse, KnowledgeDocumentResponse } from '../../types/knowledge'

function axiosErrorWithResponse(status: number, message: string): AxiosError {
  const error = new AxiosError('Request failed', String(status))
  error.response = {
    status,
    data: { message, status, errorCode: null, timestamp: '' },
    statusText: '',
    headers: new AxiosHeaders(),
    config: { headers: new AxiosHeaders() },
  }
  return error
}

vi.mock('../../api/knowledge', () => ({
  knowledgeApi: {
    getKnowledgeBase: vi.fn(),
    listDocuments: vi.fn(),
    uploadDocument: vi.fn(),
    deleteDocument: vi.fn(),
    deleteKnowledgeBase: vi.fn(),
  },
}))

vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))

import { useUiMode } from '../../context/UiModeContext'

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

const COMPLETED_DOC: KnowledgeDocumentResponse = {
  id: 'doc-1',
  knowledgeBaseId: 'kb-1',
  originalFilename: 'refund-policy.txt',
  contentType: 'text/plain',
  fileSize: 512,
  status: 'COMPLETED',
  processingError: null,
  chunkCount: 3,
  createdAt: '2026-01-03T00:00:00',
  updatedAt: '2026-01-03T00:00:00',
}

const FAILED_DOC: KnowledgeDocumentResponse = {
  ...COMPLETED_DOC,
  id: 'doc-2',
  originalFilename: 'corrupted.pdf',
  status: 'FAILED',
  processingError: 'Document processing failed due to an unexpected error',
  chunkCount: 0,
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/knowledge-bases/kb-1']}>
      <Routes>
        <Route path="/organizations/:organizationId/knowledge-bases/:knowledgeBaseId" element={<KnowledgeBaseDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('KnowledgeBaseDetailPage', () => {
  beforeEach(() => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockReset()
    vi.mocked(knowledgeApi.listDocuments).mockReset()
    vi.mocked(knowledgeApi.uploadDocument).mockReset()
    vi.mocked(knowledgeApi.deleteDocument).mockReset()
    vi.mocked(knowledgeApi.deleteKnowledgeBase).mockReset()
    mockNavigate.mockReset()
    mockMode('admin')
  })

  it('shows the knowledge base name/description and an empty document state', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([])

    renderPage()

    expect(await screen.findByText('Support Docs')).toBeInTheDocument()
    expect(screen.getByText('No documents yet')).toBeInTheDocument()
  })

  it('lists documents with their processing status', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([COMPLETED_DOC, FAILED_DOC])

    renderPage()

    expect(await screen.findByText('refund-policy.txt')).toBeInTheDocument()
    expect(screen.getByText('COMPLETED')).toBeInTheDocument()
    expect(screen.getByText('corrupted.pdf')).toBeInTheDocument()
    expect(screen.getByText('FAILED')).toBeInTheDocument()
    // Errors are shown safely (no stack trace, just the backend's already-safe message).
    expect(screen.getByText('Document processing failed due to an unexpected error')).toBeInTheDocument()
  })

  it('uploads a document and refreshes the list', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValueOnce([]).mockResolvedValueOnce([COMPLETED_DOC])
    vi.mocked(knowledgeApi.uploadDocument).mockResolvedValue(COMPLETED_DOC)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('No documents yet')

    const file = new File(['hello world'], 'refund-policy.txt', { type: 'text/plain' })
    const input = document.querySelector('input[type="file"]') as HTMLInputElement
    await user.upload(input, file)

    await waitFor(() => expect(knowledgeApi.uploadDocument).toHaveBeenCalledWith('org-1', 'kb-1', file))
    expect(await screen.findByText('refund-policy.txt')).toBeInTheDocument()
  })

  it('shows a safe error message when upload fails', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([])
    vi.mocked(knowledgeApi.uploadDocument).mockRejectedValue(
      axiosErrorWithResponse(413, 'The uploaded file exceeds the maximum allowed size'),
    )
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('No documents yet')

    const file = new File(['x'.repeat(20)], 'big.txt', { type: 'text/plain' })
    const input = document.querySelector('input[type="file"]') as HTMLInputElement
    await user.upload(input, file)

    expect(await screen.findByText('The uploaded file exceeds the maximum allowed size')).toBeInTheDocument()
  })

  it('deletes a document after confirmation', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValueOnce([COMPLETED_DOC]).mockResolvedValueOnce([])
    vi.mocked(knowledgeApi.deleteDocument).mockResolvedValue(undefined)
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('refund-policy.txt')

    await user.click(screen.getByRole('button', { name: 'Delete' }))

    await waitFor(() => expect(knowledgeApi.deleteDocument).toHaveBeenCalledWith('org-1', 'kb-1', 'doc-1'))
    expect(await screen.findByText('No documents yet')).toBeInTheDocument()
  })

  it('does not delete the document when the confirmation is declined', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([COMPLETED_DOC])
    vi.spyOn(window, 'confirm').mockReturnValue(false)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('refund-policy.txt')

    await user.click(screen.getByRole('button', { name: 'Delete' }))

    expect(knowledgeApi.deleteDocument).not.toHaveBeenCalled()
  })

  it('client mode hides the Chunks column and shows a safe message instead of the raw processing error', async () => {
    mockMode('client')
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([COMPLETED_DOC, FAILED_DOC])

    renderPage()

    expect(await screen.findByText('corrupted.pdf')).toBeInTheDocument()
    expect(screen.getByText('This document needs attention.')).toBeInTheDocument()
    expect(screen.queryByText('Document processing failed due to an unexpected error')).not.toBeInTheDocument()
    expect(screen.queryByText('Chunks')).not.toBeInTheDocument()
  })

  it('deletes the knowledge base after confirmation and navigates back to the list', async () => {
    vi.mocked(knowledgeApi.getKnowledgeBase).mockResolvedValue(KB)
    vi.mocked(knowledgeApi.listDocuments).mockResolvedValue([])
    vi.mocked(knowledgeApi.deleteKnowledgeBase).mockResolvedValue(undefined)
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('Support Docs')

    await user.click(screen.getByRole('button', { name: 'Delete knowledge base' }))

    await waitFor(() => expect(knowledgeApi.deleteKnowledgeBase).toHaveBeenCalledWith('org-1', 'kb-1'))
    expect(mockNavigate).toHaveBeenCalledWith('/organizations/org-1/knowledge-bases')
  })
})
