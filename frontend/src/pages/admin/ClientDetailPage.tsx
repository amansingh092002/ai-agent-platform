import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { adminApi } from '../../api/admin'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { StatusIndicator } from '../../components/ui/StatusIndicator'
import { Breadcrumb } from '../../components/ui/Breadcrumb'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { OrganizationIcon } from '../../components/ui/icons'
import { formatDate } from '../../utils/formatters'
import type { ClientInvitationStatus } from '../../types/admin'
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

export function ClientDetailPage() {
  const { organizationId = '' } = useParams<{ organizationId: string }>()
  const navigate = useNavigate()
  const { data: client, isLoading, error, reload } = useAsync(() => adminApi.getClientDetail(organizationId), [organizationId])

  return (
    <div>
      <div className={styles.breadcrumbRow}>
        <Breadcrumb items={[{ label: 'Clients', to: '/admin/clients' }, { label: client?.businessName ?? 'Client' }]} />
      </div>

      <AsyncBoundary data={client} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading client...">
        {(detail) => (
          <div className={styles.stack}>
            <section className={styles.hero}>
              <span className={styles.heroIcon} aria-hidden="true">
                <OrganizationIcon width={24} height={24} />
              </span>
              <div className={styles.heroBody}>
                <div className={styles.heroTitleRow}>
                  <h1 className={styles.heroName}>{detail.businessName}</h1>
                  <StatusIndicator tone={INVITATION_TONE[detail.invitationStatus]}>
                    {INVITATION_LABEL[detail.invitationStatus]}
                  </StatusIndicator>
                </div>
                <p className={styles.heroMeta}>{detail.invitationEmail ?? 'No client email on file'}</p>
              </div>
              <div className={styles.heroActions}>
                {/* Note: this opens the ADMIN's own session inside the client's organization --
                    never a credential switch/impersonation (see Phase R1.1's own "no
                    impersonation" requirement). It only works when the admin personally created
                    this client (see README's "Remaining limitations"). */}
                <Button onClick={() => navigate(`/organizations/${detail.organizationId}`)}>Open client</Button>
                <Button variant="secondary" onClick={() => navigate(`/organizations/${detail.organizationId}/agents`)}>
                  Configure AI
                </Button>
                <Button variant="secondary" onClick={() => navigate(`/organizations/${detail.organizationId}/settings`)}>
                  Manage billing
                </Button>
              </div>
            </section>

            <div className={styles.detailGrid}>
              <div className={styles.detailStat}>
                <div className={styles.detailStatLabel}>Plan</div>
                <div className={styles.detailStatValue}>{detail.plan}</div>
              </div>
              <div className={styles.detailStat}>
                <div className={styles.detailStatLabel}>AI Employees</div>
                <div className={styles.detailStatValue}>{detail.agentCount}</div>
              </div>
              <div className={styles.detailStat}>
                <div className={styles.detailStatLabel}>Invited</div>
                <div className={styles.detailStatValue}>{detail.invitedAt ? formatDate(detail.invitedAt) : '—'}</div>
              </div>
            </div>

            <Card title="Channels">
              <div className={styles.channelRow}>
                <span>WhatsApp</span>
                <StatusIndicator tone={detail.whatsappConnected ? 'success' : 'neutral'}>
                  {detail.whatsappConnected ? 'Connected' : 'Not connected'}
                </StatusIndicator>
              </div>
              <div className={styles.channelRow}>
                <span>Instagram</span>
                <StatusIndicator tone={detail.instagramConnected ? 'success' : 'neutral'}>
                  {detail.instagramConnected ? 'Connected' : 'Not connected'}
                </StatusIndicator>
              </div>
              <div className={styles.channelRow}>
                <span>Voice</span>
                <StatusIndicator tone={detail.voiceConnected ? 'success' : 'neutral'}>
                  {detail.voiceConnected ? 'Connected' : 'Not connected'}
                </StatusIndicator>
              </div>
            </Card>
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}
