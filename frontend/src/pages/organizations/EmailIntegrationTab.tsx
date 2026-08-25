import { useAsync } from '../../hooks/useAsync'
import { emailApi } from '../../api/email'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import type { EmailConfigResponse } from '../../types/email'
import styles from './SettingsTabs.module.css'

/**
 * Read-only, matching {@code EmailConfigController}'s deliberate lack of a write endpoint: SMTP
 * is server-wide and environment-configured (see the backend README's Email section), not a
 * per-organization connection like Calendar/CRM, so there is nothing here to "Connect" or
 * "Disconnect" -- only a status to show.
 */
export function EmailIntegrationTab({ organizationId }: { organizationId: string }) {
  const { data: config, isLoading, error, reload } = useAsync(() => emailApi.getStatus(organizationId), [organizationId])

  return (
    <Card title="Email (SMTP)">
      <AsyncBoundary data={config} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading email configuration...">
        {(currentConfig) => <EmailIntegrationContent config={currentConfig} />}
      </AsyncBoundary>
    </Card>
  )
}

function EmailIntegrationContent({ config }: { config: EmailConfigResponse }) {
  return (
    <div className={styles.stack}>
      <div className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Status</span>
        <Badge tone={config.configured ? 'success' : 'neutral'}>{config.configured ? 'Configured' : 'Not configured'}</Badge>
      </div>
      <p className={styles.hint}>
        {config.configured
          ? 'The send_email tool can send email on behalf of your agents, subject to each agent’s own approval policy.'
          : 'No SMTP server is configured for this deployment yet. Set SMTP_HOST, SMTP_USERNAME, SMTP_PASSWORD, and SMTP_FROM_ADDRESS in the server environment to enable the send_email tool.'}
      </p>
    </div>
  )
}
