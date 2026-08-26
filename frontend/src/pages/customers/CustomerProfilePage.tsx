import { Link, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { customersApi } from '../../api/customers'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Badge } from '../../components/ui/Badge'
import { formatDate } from '../../utils/formatters'
import styles from '../journeys/Journeys.module.css'

/** Section 47: Lead, Channels, Journey, Outcomes -- aggregated, never a raw conversation dump. */
export function CustomerProfilePage() {
  const { organizationId } = useCurrentOrganization()
  const { customerId } = useParams<{ customerId: string }>()
  const { data: profile, isLoading, error, reload } = useAsync(
    () => customersApi.getProfile(organizationId!, customerId!),
    [organizationId, customerId],
  )

  return (
    <div>
      <PageHeader title="Customer 360" description="Everything this platform safely knows about one customer, aggregated from existing records." />

      <AsyncBoundary data={profile} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading customer...">
        {(customer) => (
          <>
            <Card title={customer.displayName ?? 'Customer'} className={styles.formCard}>
              <p className={styles.readonlyLabel}>Customer since {formatDate(customer.createdAt)}</p>
            </Card>

            <Card title="Channels" className={styles.formCard}>
              {customer.channels.length === 0 ? (
                <p>No channel identities recorded yet.</p>
              ) : (
                <div className={styles.stack}>
                  {customer.channels.map((channel) => (
                    <div key={channel.channel} className={styles.readonlyRow}>
                      <span className={styles.readonlyLabel}>{channel.channel}</span>
                      <span>
                        {channel.optedOut ? (
                          <Badge tone="danger">Opted out</Badge>
                        ) : channel.reachable ? (
                          <Badge tone="success">Reachable{channel.verified ? ' (verified)' : ''}</Badge>
                        ) : (
                          <Badge tone="neutral">Not reachable</Badge>
                        )}
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </Card>

            <Card title="Leads" className={styles.formCard}>
              {customer.leads.length === 0 ? (
                <p>No leads captured yet.</p>
              ) : (
                <div className={styles.stack}>
                  {customer.leads.map((lead) => (
                    <div key={lead.id} className={styles.readonlyRow}>
                      <span>{lead.name}</span>
                      <span>
                        <Badge>{lead.status}</Badge>
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </Card>

            <Card title="Journeys">
              {customer.journeyExecutions.length === 0 ? (
                <p>Not currently in any journey.</p>
              ) : (
                <div className={styles.stack}>
                  {customer.journeyExecutions.map((execution) => (
                    <div key={execution.id} className={styles.readonlyRow}>
                      <span>
                        {execution.stage.replaceAll('_', ' ')} via {execution.primaryChannel}
                      </span>
                      <span>
                        <Link to={`/organizations/${organizationId}/journeys/executions/${execution.id}`}>
                          <Badge>{execution.status}</Badge>
                        </Link>
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </Card>
          </>
        )}
      </AsyncBoundary>
    </div>
  )
}
