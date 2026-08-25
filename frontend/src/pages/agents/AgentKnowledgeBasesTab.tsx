import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { knowledgeApi } from '../../api/knowledge'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Button } from '../../components/ui/Button'
import { EmptyState } from '../../components/ui/EmptyState'
import { toFriendlyError } from '../../utils/errors'
import styles from './AgentKnowledgeBasesTab.module.css'

/** Lets an agent be given zero or more of the organization's knowledge bases -- see AgentKnowledgeBaseController. */
export function AgentKnowledgeBasesTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const {
    data: allKnowledgeBases,
    isLoading: areAllLoading,
    error: allError,
    reload: reloadAll,
  } = useAsync(() => knowledgeApi.listKnowledgeBases(organizationId), [organizationId])

  const {
    data: attachedKnowledgeBases,
    isLoading: areAttachedLoading,
    error: attachedError,
    reload: reloadAttached,
  } = useAsync(() => knowledgeApi.listAgentKnowledgeBases(organizationId, agentId), [organizationId, agentId])

  const [selectedIds, setSelectedIds] = useState<string[] | null>(null)
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  useEffect(() => {
    if (attachedKnowledgeBases) {
      setSelectedIds(attachedKnowledgeBases.map((kb) => kb.id))
    }
  }, [attachedKnowledgeBases])

  function toggle(knowledgeBaseId: string) {
    setSaveSuccess(false)
    setSelectedIds((current) => {
      const ids = current ?? []
      return ids.includes(knowledgeBaseId) ? ids.filter((id) => id !== knowledgeBaseId) : [...ids, knowledgeBaseId]
    })
  }

  async function handleSave() {
    if (!selectedIds) {
      return
    }
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await knowledgeApi.updateAgentKnowledgeBases(organizationId, agentId, { knowledgeBaseIds: selectedIds })
      setSaveSuccess(true)
      await reloadAttached()
    } catch (error) {
      setSaveError(toFriendlyError(error).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <Card title="Knowledge Bases" actions={<Button isLoading={isSaving} onClick={handleSave}>Save selection</Button>}>
      <p className={styles.hint}>
        When this agent answers a chat message, it will automatically search the selected knowledge bases for
        relevant content and use it to ground its response. Attaching at least one knowledge base also lets the
        agent explicitly search it again mid-conversation when it decides that would help answer a question.
      </p>

      {saveError && <p className={styles.error}>{saveError}</p>}
      {saveSuccess && <p className={styles.success}>Knowledge base selection saved.</p>}

      <AsyncBoundary
        data={allKnowledgeBases}
        isLoading={areAllLoading || areAttachedLoading}
        error={allError ?? attachedError}
        onRetry={() => {
          reloadAll()
          reloadAttached()
        }}
        loadingLabel="Loading knowledge bases..."
      >
        {(knowledgeBases) =>
          knowledgeBases.length === 0 ? (
            <EmptyState
              title="No knowledge bases in this organization yet"
              description="Create a knowledge base and upload documents to it first."
              action={
                <Link to={`/organizations/${organizationId}/knowledge-bases`}>
                  <Button variant="secondary">Go to Knowledge Bases</Button>
                </Link>
              }
            />
          ) : (
            <ul className={styles.list}>
              {knowledgeBases.map((kb) => (
                <li key={kb.id} className={styles.item}>
                  <label className={styles.label}>
                    <input
                      type="checkbox"
                      checked={selectedIds?.includes(kb.id) ?? false}
                      onChange={() => toggle(kb.id)}
                    />
                    <span className={styles.name}>{kb.name}</span>
                  </label>
                  {kb.description && <p className={styles.description}>{kb.description}</p>}
                </li>
              ))}
            </ul>
          )
        }
      </AsyncBoundary>
    </Card>
  )
}
