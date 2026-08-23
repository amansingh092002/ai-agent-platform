import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { useOrganizations } from '../../context/OrganizationsContext'
import { organizationsApi } from '../../api/organizations'
import { PageHeader } from '../../components/ui/PageHeader'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { EmptyState } from '../../components/ui/EmptyState'
import { Spinner } from '../../components/ui/Spinner'
import { Modal } from '../../components/ui/Modal'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import { formatDate } from '../../utils/formatters'
import styles from './OrganizationsListPage.module.css'

export function OrganizationsListPage() {
  const { organizations, isLoading, error, refresh } = useOrganizations()
  const [isCreateOpen, setIsCreateOpen] = useState(false)
  const navigate = useNavigate()

  return (
    <div>
      <PageHeader
        title="Organizations"
        description="Every workspace you belong to."
        actions={<Button onClick={() => setIsCreateOpen(true)}>New organization</Button>}
      />

      {isLoading && <Spinner label="Loading organizations..." />}

      {!isLoading && error && (
        <EmptyState tone="error" title="Couldn't load organizations" description={error.message} action={<Button variant="secondary" onClick={refresh}>Try again</Button>} />
      )}

      {!isLoading && !error && organizations.length === 0 && (
        <EmptyState
          title="No organizations yet"
          description="Create your first organization to start building AI agents."
          action={<Button onClick={() => setIsCreateOpen(true)}>Create your first organization</Button>}
        />
      )}

      {!isLoading && !error && organizations.length > 0 && (
        <div className={styles.grid}>
          {organizations.map((org) => (
            <Card key={org.id} className={styles.orgCard}>
              <button className={styles.orgCardButton} onClick={() => navigate(`/organizations/${org.id}`)}>
                <div className={styles.orgCardHeader}>
                  <span className={styles.orgName}>{org.name}</span>
                  <Badge>{org.status}</Badge>
                </div>
                <p className={styles.orgSlug}>{org.slug}</p>
                <p className={styles.orgMeta}>Created {formatDate(org.createdAt)}</p>
              </button>
            </Card>
          ))}
        </div>
      )}

      {isCreateOpen && (
        <CreateOrganizationModal
          onClose={() => setIsCreateOpen(false)}
          onCreated={async (organizationId) => {
            setIsCreateOpen(false)
            await refresh()
            navigate(`/organizations/${organizationId}`)
          }}
        />
      )}
    </div>
  )
}

function CreateOrganizationModal({ onClose, onCreated }: { onClose: () => void; onCreated: (organizationId: string) => void }) {
  const [name, setName] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    setIsSubmitting(true)
    try {
      const organization = await organizationsApi.create({ name })
      onCreated(organization.id)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Modal title="New organization" onClose={onClose}>
      <form onSubmit={handleSubmit} className={styles.form}>
        {submitError && <p className={styles.formError}>{submitError}</p>}
        <FormField label="Organization name" htmlFor="orgName">
          <Input id="orgName" required maxLength={150} value={name} onChange={(e) => setName(e.target.value)} autoFocus />
        </FormField>
        <div className={styles.formActions}>
          <Button type="button" variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" isLoading={isSubmitting}>
            Create organization
          </Button>
        </div>
      </form>
    </Modal>
  )
}
