import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { leadIntakeApi } from '../../api/leadIntake'
import { agentsApi } from '../../api/agents'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { Select } from '../../components/ui/Input'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import styles from './SettingsTabs.module.css'

/**
 * Sections 18/19's generic external lead intake -- a bearer API key an external platform (a
 * webhook tool, a spreadsheet automation, ...) presents to POST /api/public/lead-intake. Shown
 * exactly once at creation/rotation time -- see LeadIntakeService's Javadoc for why it is never
 * retrievable again after this.
 */
export function LeadIntakeTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: status, isLoading, error, reload } = useAsync(() => leadIntakeApi.getStatus(organizationId), [organizationId])
  const { data: agents } = useAsync(() => agentsApi.list(organizationId, 'ACTIVE'), [organizationId])
  const [defaultAgentId, setDefaultAgentId] = useState('')
  const [newKey, setNewKey] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [isSaving, setIsSaving] = useState(false)

  async function handleEnable() {
    if (!defaultAgentId) {
      setActionError('Select a default agent first.')
      return
    }
    setActionError(null)
    setIsSaving(true)
    try {
      const { apiKey } = await leadIntakeApi.enable(organizationId, defaultAgentId)
      setNewKey(apiKey)
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  async function handleDisable() {
    setActionError(null)
    setNewKey(null)
    try {
      await leadIntakeApi.disable(organizationId)
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    }
  }

  return (
    <Card title="Generic Lead Intake">
      <AsyncBoundary data={status} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading lead intake settings...">
        {(current) => (
          <div className={styles.stack}>
            {actionError && <p className={styles.error}>{actionError}</p>}
            {newKey && (
              <div className={styles.success}>
                Your new API key (shown once, copy it now): <code>{newKey}</code>
                <Button variant="ghost" onClick={() => setNewKey(null)} style={{ marginLeft: 'var(--space-3)' }}>
                  Dismiss
                </Button>
              </div>
            )}

            <div className={styles.readonlyRow}>
              <span className={styles.readonlyLabel}>Status</span>
              <Badge tone={current.enabled ? 'success' : 'neutral'}>{current.enabled ? 'Enabled' : 'Not enabled'}</Badge>
            </div>

            {!canManage ? (
              <p className={styles.hint}>Only owners and admins can manage lead intake.</p>
            ) : (
              <>
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Default agent</span>
                  <Select value={defaultAgentId} onChange={(e) => setDefaultAgentId(e.target.value)}>
                    <option value="">Select an agent...</option>
                    {agents?.map((agent) => (
                      <option key={agent.id} value={agent.id}>
                        {agent.name}
                      </option>
                    ))}
                  </Select>
                </div>
                <div className={styles.formActions}>
                  <Button onClick={handleEnable} isLoading={isSaving}>
                    {current.enabled ? 'Rotate key' : 'Enable'}
                  </Button>
                  {current.enabled && (
                    <Button variant="danger" onClick={handleDisable}>
                      Disable
                    </Button>
                  )}
                </div>
                <p className={styles.hint}>
                  External platforms (Zapier, a spreadsheet automation, a custom webhook) can POST new leads to{' '}
                  <code>/api/public/lead-intake</code> with this key as a Bearer token. The key alone determines which organization
                  and agent a lead belongs to -- nothing in the request itself is ever trusted for that.
                </p>
              </>
            )}
          </div>
        )}
      </AsyncBoundary>
    </Card>
  )
}
