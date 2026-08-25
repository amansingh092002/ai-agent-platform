import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { evaluationsApi } from '../../api/evaluations'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { formatDate } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import styles from './EvaluationDatasetsPage.module.css'

/** Evaluation Lab: datasets of deterministic test cases run against the REAL agent runtime in dry-run mode -- see EvaluationRunner's Javadoc. No premium visual redesign, matching every other admin table page in this app. */
export function EvaluationDatasetsPage() {
  const { organizationId } = useCurrentOrganization()
  const [showForm, setShowForm] = useState(false)
  const [agentId, setAgentId] = useState('')
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [isSaving, setIsSaving] = useState(false)

  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const { data: datasets, isLoading, error, reload } = useAsync(() => evaluationsApi.listDatasets(organizationId!), [organizationId])

  function agentName(id: string): string {
    return agents?.find((agent) => agent.id === id)?.name ?? id
  }

  async function handleCreate() {
    setFormError(null)
    if (!agentId || !name.trim()) {
      setFormError('Choose an agent and give the dataset a name.')
      return
    }
    setIsSaving(true)
    try {
      await evaluationsApi.createDataset(organizationId!, { agentId, name, description: description || undefined })
      setShowForm(false)
      setName('')
      setDescription('')
      await reload()
    } catch (err) {
      setFormError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <div>
      <PageHeader
        title="Evaluation Lab"
        description="Regression-test your agents with deterministic, real-runtime evaluation cases -- no real bookings, emails, or CRM writes."
        actions={<Button onClick={() => setShowForm((v) => !v)}>{showForm ? 'Cancel' : 'New dataset'}</Button>}
      />

      {showForm && (
        <Card title="New evaluation dataset" className={styles.formCard}>
          {formError && <p className={styles.error}>{formError}</p>}
          <div className={styles.formGrid}>
            <label>
              Agent
              <Select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
                <option value="">Select an agent</option>
                {agents?.map((agent) => (
                  <option key={agent.id} value={agent.id}>
                    {agent.name}
                  </option>
                ))}
              </Select>
            </label>
            <label>
              Name
              <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="Booking regression suite" />
            </label>
            <label className={styles.fullWidth}>
              Description
              <Textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={2} />
            </label>
          </div>
          <Button isLoading={isSaving} onClick={handleCreate}>
            Create dataset
          </Button>
        </Card>
      )}

      <AsyncBoundary data={datasets} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading datasets...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No evaluation datasets yet" description="Create one to start regression-testing an agent." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>Agent</th>
                      <th>Created</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((dataset) => (
                      <tr key={dataset.id}>
                        <td>{dataset.name}</td>
                        <td>{agentName(dataset.agentId)}</td>
                        <td>{formatDate(dataset.createdAt)}</td>
                        <td>
                          <Link to={`/organizations/${organizationId}/evaluations/${dataset.id}`}>Open</Link>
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
