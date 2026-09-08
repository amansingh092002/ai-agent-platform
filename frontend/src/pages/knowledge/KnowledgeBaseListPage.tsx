import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { knowledgeApi } from '../../api/knowledge'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { Modal } from '../../components/ui/Modal'
import { FormField } from '../../components/ui/FormField'
import { Input, Textarea } from '../../components/ui/Input'
import { KnowledgeBaseIcon } from '../../components/ui/icons'
import { toFriendlyError } from '../../utils/errors'
import { formatDate } from '../../utils/formatters'
import styles from './KnowledgeBaseListPage.module.css'

export function KnowledgeBaseListPage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const [isCreateOpen, setIsCreateOpen] = useState(false)
  const {
    data: knowledgeBases,
    isLoading,
    error,
    reload,
  } = useAsync(() => knowledgeApi.listKnowledgeBases(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader
        title={isClient ? 'Business Knowledge' : 'Knowledge Bases'}
        description="Give your agents grounded knowledge from uploaded documents."
        actions={<Button onClick={() => setIsCreateOpen(true)}>{isClient ? 'Add business knowledge' : 'Create knowledge base'}</Button>}
      />

      <AsyncBoundary
        data={knowledgeBases}
        isLoading={isLoading}
        error={error}
        onRetry={reload}
        loadingLabel="Loading knowledge bases..."
      >
        {(list) =>
          list.length === 0 ? (
            <EmptyState
              icon={<KnowledgeBaseIcon width={22} height={22} />}
              title="No knowledge bases yet"
              description="Create a knowledge base, upload documents to it, then attach it to an agent so its answers can be grounded in your content."
              action={<Button onClick={() => setIsCreateOpen(true)}>Create your first knowledge base</Button>}
            />
          ) : (
            <div className={styles.grid}>
              {list.map((kb) => (
                <button
                  key={kb.id}
                  className={styles.card}
                  onClick={() => navigate(`/organizations/${organizationId}/knowledge-bases/${kb.id}`)}
                >
                  <span className={styles.icon} aria-hidden="true">
                    <KnowledgeBaseIcon width={20} height={20} />
                  </span>
                  <span className={styles.name}>{kb.name}</span>
                  <p className={styles.description}>{kb.description || 'No description'}</p>
                  <p className={styles.meta}>Updated {formatDate(kb.updatedAt)}</p>
                </button>
              ))}
            </div>
          )
        }
      </AsyncBoundary>

      {isCreateOpen && (
        <CreateKnowledgeBaseModal
          organizationId={organizationId!}
          onClose={() => setIsCreateOpen(false)}
          onCreated={async (knowledgeBaseId) => {
            setIsCreateOpen(false)
            await reload()
            navigate(`/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}`)
          }}
        />
      )}
    </div>
  )
}

function CreateKnowledgeBaseModal({
  organizationId,
  onClose,
  onCreated,
}: {
  organizationId: string
  onClose: () => void
  onCreated: (knowledgeBaseId: string) => void
}) {
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    setIsSubmitting(true)
    try {
      const knowledgeBase = await knowledgeApi.createKnowledgeBase(organizationId, {
        name,
        description: description.trim() || null,
      })
      onCreated(knowledgeBase.id)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Modal title="New knowledge base" onClose={onClose}>
      <form onSubmit={handleSubmit} className={styles.form}>
        {submitError && <p className={styles.formError}>{submitError}</p>}
        <FormField label="Name" htmlFor="kbName">
          <Input id="kbName" required maxLength={150} value={name} onChange={(e) => setName(e.target.value)} autoFocus />
        </FormField>
        <FormField label="Description" htmlFor="kbDescription" hint="Optional">
          <Textarea
            id="kbDescription"
            maxLength={1000}
            rows={3}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
          />
        </FormField>
        <div className={styles.formActions}>
          <Button type="button" variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" isLoading={isSubmitting}>
            Create knowledge base
          </Button>
        </div>
      </form>
    </Modal>
  )
}
