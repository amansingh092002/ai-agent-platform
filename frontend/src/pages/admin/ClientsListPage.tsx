import { useMemo, useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { adminApi } from '../../api/admin'
import { PageHeader } from '../../components/ui/PageHeader'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Table, type TableColumn } from '../../components/ui/Table'
import { SearchInput } from '../../components/ui/SearchInput'
import { StatCard } from '../../components/ui/StatCard'
import { Modal } from '../../components/ui/Modal'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { useToast } from '../../components/ui/Toast'
import { toFriendlyError } from '../../utils/errors'
import type { ClientInvitationStatus, ClientSummaryResponse } from '../../types/admin'
import styles from './AdminClients.module.css'

const INVITATION_TONE: Record<ClientInvitationStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'info'> = {
  NONE: 'neutral',
  PENDING: 'info',
  ACCEPTED: 'success',
  EXPIRED: 'warning',
  CANCELED: 'danger',
}

const INVITATION_LABEL: Record<ClientInvitationStatus, string> = {
  NONE: 'No invitation',
  PENDING: 'Invited',
  ACCEPTED: 'Active',
  EXPIRED: 'Invitation expired',
  CANCELED: 'Invitation canceled',
}

const COLUMNS: TableColumn<ClientSummaryResponse>[] = [
  { key: 'business', header: 'Business', render: (client) => client.businessName },
  { key: 'email', header: 'Client email', render: (client) => client.invitationEmail ?? '—' },
  {
    key: 'status',
    header: 'Status',
    render: (client) => (
      <Badge tone={INVITATION_TONE[client.invitationStatus]}>{INVITATION_LABEL[client.invitationStatus]}</Badge>
    ),
  },
  { key: 'plan', header: 'Plan', render: (client) => client.plan },
  { key: 'agents', header: 'AI Employees', align: 'right', render: (client) => client.agentCount },
]

export function ClientsListPage() {
  const { data: clients, isLoading, error, reload } = useAsync(() => adminApi.listClients(), [])
  const [isCreateOpen, setIsCreateOpen] = useState(false)
  const [query, setQuery] = useState('')
  const navigate = useNavigate()
  const { showToast } = useToast()

  const filtered = useMemo(() => {
    const normalized = query.trim().toLowerCase()
    if (!normalized || !clients) {
      return clients ?? []
    }
    return clients.filter(
      (client) =>
        client.businessName.toLowerCase().includes(normalized) ||
        (client.invitationEmail ?? '').toLowerCase().includes(normalized),
    )
  }, [clients, query])

  const activeCount = clients?.filter((c) => c.invitationStatus === 'ACCEPTED').length ?? 0
  const pendingCount = clients?.filter((c) => c.invitationStatus === 'PENDING').length ?? 0

  return (
    <div>
      <PageHeader
        title="Clients"
        description="Businesses onboarded onto the platform. Each gets its own organization and a client user of their own."
        actions={<Button onClick={() => setIsCreateOpen(true)}>Add client</Button>}
      />

      {clients && clients.length > 0 && (
        <div className={styles.statGrid}>
          <StatCard label="Total clients" value={clients.length} />
          <StatCard label="Active" value={activeCount} sublabel="Invitation accepted" />
          <StatCard label="Pending invitations" value={pendingCount} sublabel={pendingCount > 0 ? 'Awaiting activation' : 'All caught up'} />
        </div>
      )}

      <Card
        actions={
          clients && clients.length > 0 ? (
            <SearchInput
              placeholder="Search by business or email"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              onClear={() => setQuery('')}
              aria-label="Search clients"
            />
          ) : undefined
        }
      >
        <AsyncBoundary data={clients} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading clients...">
          {() => (
            <Table
              columns={COLUMNS}
              rows={filtered}
              rowKey={(client) => client.organizationId}
              onRowClick={(client) => navigate(`/admin/clients/${client.organizationId}`)}
              emptyTitle={query ? 'No clients match your search' : 'No clients yet'}
              emptyDescription={
                query ? 'Try a different business name or email.' : 'Add your first client to send them an invitation and stand up their organization.'
              }
              emptyAction={!query ? <Button onClick={() => setIsCreateOpen(true)}>Add client</Button> : undefined}
            />
          )}
        </AsyncBoundary>
      </Card>

      {isCreateOpen && (
        <AddClientModal
          onClose={() => setIsCreateOpen(false)}
          onCreated={(organizationId, businessName) => {
            setIsCreateOpen(false)
            reload()
            showToast(`${businessName} added — invitation sent.`)
            navigate(`/admin/clients/${organizationId}`)
          }}
        />
      )}
    </div>
  )
}

function AddClientModal({
  onClose,
  onCreated,
}: {
  onClose: () => void
  onCreated: (organizationId: string, businessName: string) => void
}) {
  const [businessName, setBusinessName] = useState('')
  const [email, setEmail] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)

    const trimmedName = businessName.trim()
    const trimmedEmail = email.trim()
    if (!trimmedName) {
      setSubmitError('Enter the business name.')
      return
    }
    if (!trimmedEmail) {
      setSubmitError('Enter the client’s email address.')
      return
    }

    setIsSubmitting(true)
    try {
      const client = await adminApi.createClient({ businessName: trimmedName, email: trimmedEmail })
      onCreated(client.organizationId, client.businessName)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Modal title="Add client" onClose={onClose}>
      <form onSubmit={handleSubmit} className={styles.form}>
        {submitError && <p className={styles.error}>{submitError}</p>}

        <FormField label="Business name" htmlFor="businessName" required>
          <Input
            id="businessName"
            autoFocus
            maxLength={150}
            value={businessName}
            onChange={(e) => setBusinessName(e.target.value)}
          />
        </FormField>

        <FormField
          label="Client email"
          htmlFor="clientEmail"
          required
          hint="They'll receive an invitation to set their own password and activate their account. You will never see or set this password."
        >
          <Input
            id="clientEmail"
            type="email"
            placeholder="owner@business.com"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </FormField>

        <div className={styles.formActions}>
          <Button type="button" variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" isLoading={isSubmitting}>
            Add client
          </Button>
        </div>
      </form>
    </Modal>
  )
}
