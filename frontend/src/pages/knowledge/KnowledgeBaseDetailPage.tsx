import { useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { knowledgeApi } from '../../api/knowledge'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { EmptyState } from '../../components/ui/EmptyState'
import { toFriendlyError } from '../../utils/errors'
import { formatDateTime } from '../../utils/formatters'
import type { KnowledgeDocumentResponse, KnowledgeDocumentStatus } from '../../types/knowledge'
import styles from './KnowledgeBaseDetailPage.module.css'

const STATUS_TONE: Record<KnowledgeDocumentStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'info'> = {
  PENDING: 'neutral',
  PROCESSING: 'info',
  COMPLETED: 'success',
  FAILED: 'danger',
}

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

export function KnowledgeBaseDetailPage() {
  const { organizationId, knowledgeBaseId } = useParams<{ organizationId: string; knowledgeBaseId: string }>()
  const navigate = useNavigate()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const fileInputRef = useRef<HTMLInputElement>(null)
  const [isUploading, setIsUploading] = useState(false)
  const [uploadError, setUploadError] = useState<string | null>(null)
  const [isDeletingKb, setIsDeletingKb] = useState(false)

  const {
    data: knowledgeBase,
    isLoading: isKbLoading,
    error: kbError,
    reload: reloadKb,
  } = useAsync(() => knowledgeApi.getKnowledgeBase(organizationId!, knowledgeBaseId!), [organizationId, knowledgeBaseId])

  const {
    data: documents,
    isLoading: areDocumentsLoading,
    error: documentsError,
    reload: reloadDocuments,
  } = useAsync(() => knowledgeApi.listDocuments(organizationId!, knowledgeBaseId!), [organizationId, knowledgeBaseId])

  async function handleFileSelected(event: React.ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) {
      return
    }
    setUploadError(null)
    setIsUploading(true)
    try {
      await knowledgeApi.uploadDocument(organizationId!, knowledgeBaseId!, file)
      await reloadDocuments()
    } catch (error) {
      setUploadError(toFriendlyError(error).message)
    } finally {
      setIsUploading(false)
    }
  }

  async function handleDeleteDocument(document: KnowledgeDocumentResponse) {
    if (!window.confirm(`Delete "${document.originalFilename}"? This cannot be undone.`)) {
      return
    }
    try {
      await knowledgeApi.deleteDocument(organizationId!, knowledgeBaseId!, document.id)
      await reloadDocuments()
    } catch (error) {
      setUploadError(toFriendlyError(error).message)
    }
  }

  async function handleDeleteKnowledgeBase() {
    if (!window.confirm('Delete this knowledge base and all of its documents? This cannot be undone.')) {
      return
    }
    setIsDeletingKb(true)
    try {
      await knowledgeApi.deleteKnowledgeBase(organizationId!, knowledgeBaseId!)
      navigate(`/organizations/${organizationId}/knowledge-bases`)
    } catch (error) {
      setUploadError(toFriendlyError(error).message)
      setIsDeletingKb(false)
    }
  }

  return (
    <div>
      <AsyncBoundary data={knowledgeBase} isLoading={isKbLoading} error={kbError} onRetry={reloadKb} loadingLabel="Loading knowledge base...">
        {(kb) => (
          <PageHeader
            title={kb.name}
            description={kb.description ?? undefined}
            actions={
              <div className={styles.headerActions}>
                <input
                  ref={fileInputRef}
                  type="file"
                  accept=".pdf,.txt,.md,application/pdf,text/plain,text/markdown"
                  className={styles.hiddenFileInput}
                  onChange={handleFileSelected}
                />
                <Button isLoading={isUploading} onClick={() => fileInputRef.current?.click()}>
                  Upload document
                </Button>
                <Button variant="danger" isLoading={isDeletingKb} onClick={handleDeleteKnowledgeBase}>
                  Delete knowledge base
                </Button>
              </div>
            }
          />
        )}
      </AsyncBoundary>

      {uploadError && <p className={styles.error}>{uploadError}</p>}

      <AsyncBoundary
        data={documents}
        isLoading={areDocumentsLoading}
        error={documentsError}
        onRetry={reloadDocuments}
        loadingLabel="Loading documents..."
      >
        {(documentList) =>
          documentList.length === 0 ? (
            <EmptyState
              title="No documents yet"
              description="Upload a PDF, TXT, or Markdown file to give agents attached to this knowledge base something to ground their answers in."
            />
          ) : (
            <Card>
              <div className={styles.tableScroll}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Filename</th>
                      <th>Status</th>
                      {!isClient && <th>Chunks</th>}
                      <th>Size</th>
                      <th>Uploaded</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {documentList.map((document) => (
                      <tr key={document.id}>
                        <td className={styles.nameCell}>{document.originalFilename}</td>
                        <td>
                          <Badge tone={STATUS_TONE[document.status]}>{document.status}</Badge>
                          {document.status === 'FAILED' && (isClient || document.processingError) && (
                            <p className={styles.processingError}>
                              {isClient ? 'This document needs attention.' : document.processingError}
                            </p>
                          )}
                        </td>
                        {!isClient && <td>{document.chunkCount}</td>}
                        <td>{formatFileSize(document.fileSize)}</td>
                        <td>{formatDateTime(document.createdAt)}</td>
                        <td>
                          <Button variant="ghost" onClick={() => handleDeleteDocument(document)}>
                            Delete
                          </Button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
          )
        }
      </AsyncBoundary>
    </div>
  )
}
