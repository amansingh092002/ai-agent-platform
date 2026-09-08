import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import type { OrganizationResponse } from '../../types/organization'
import { organizationsApi } from '../../api/organizations'
import { useOrganizations } from '../../context/OrganizationsContext'
import { Card } from '../../components/ui/Card'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { toFriendlyError } from '../../utils/errors'
import styles from './SettingsTabs.module.css'

export function GeneralSettingsTab({ organization, canManage }: { organization: OrganizationResponse; canManage: boolean }) {
  const { refresh } = useOrganizations()
  const navigate = useNavigate()
  const [name, setName] = useState(organization.name)
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)
  const [isArchiveConfirmOpen, setIsArchiveConfirmOpen] = useState(false)
  const [archiveError, setArchiveError] = useState<string | null>(null)

  async function handleSave(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await organizationsApi.update(organization.id, { name })
      await refresh()
      setSaveSuccess(true)
    } catch (error) {
      setSaveError(toFriendlyError(error).message)
    } finally {
      setIsSaving(false)
    }
  }

  async function handleArchive() {
    setArchiveError(null)
    try {
      await organizationsApi.archive(organization.id)
      await refresh()
      navigate('/organizations')
    } catch (error) {
      setArchiveError(toFriendlyError(error).message)
    } finally {
      setIsArchiveConfirmOpen(false)
    }
  }

  return (
    <div className={styles.stack}>
      <Card title="Organization details">
        <form onSubmit={handleSave} className={styles.form}>
          {saveError && <p className={styles.error}>{saveError}</p>}
          {saveSuccess && <p className={styles.success}>Saved.</p>}

          <FormField label="Name" htmlFor="orgName">
            <Input
              id="orgName"
              required
              maxLength={150}
              disabled={!canManage}
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </FormField>

          <div className={styles.readonlyRow}>
            <span className={styles.readonlyLabel}>Slug</span>
            <code>{organization.slug}</code>
          </div>
          <div className={styles.readonlyRow}>
            <span className={styles.readonlyLabel}>Status</span>
            <Badge>{organization.status}</Badge>
          </div>

          {canManage && (
            <div className={styles.formActions}>
              <Button type="submit" isLoading={isSaving}>
                Save changes
              </Button>
            </div>
          )}
          {!canManage && <p className={styles.hint}>Only owners and admins can edit organization details.</p>}
        </form>
      </Card>

      {canManage && organization.status === 'ACTIVE' && (
        <Card title="Danger zone">
          {archiveError && <p className={styles.error}>{archiveError}</p>}
          <p className={styles.dangerText}>
            Archiving this organization disables further changes to it. This action is not reversible from the dashboard.
          </p>
          <Button variant="danger" onClick={() => setIsArchiveConfirmOpen(true)}>
            Archive organization
          </Button>
        </Card>
      )}

      {isArchiveConfirmOpen && (
        <ConfirmDialog
          title="Archive organization"
          description={`Archive "${organization.name}"? This cannot be undone from here.`}
          confirmLabel="Archive organization"
          tone="danger"
          onConfirm={handleArchive}
          onCancel={() => setIsArchiveConfirmOpen(false)}
        />
      )}
    </div>
  )
}
