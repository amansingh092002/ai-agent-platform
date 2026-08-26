import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { journeysApi } from '../../api/journeys'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import styles from './Journeys.module.css'

/** Section 43's Journey list -- name, trigger, status, steps at a glance. No visual workflow canvas, matching every other admin table page in this app. */
export function JourneysListPage() {
  const { organizationId } = useCurrentOrganization()
  const { data: journeys, isLoading, error, reload } = useAsync(() => journeysApi.list(organizationId!), [organizationId])

  async function toggleEnabled(journeyId: string, enabled: boolean) {
    await journeysApi.setEnabled(organizationId!, journeyId, enabled)
    await reload()
  }

  return (
    <div>
      <PageHeader
        title="Customer Journeys"
        description="Automated, cross-channel follow-up -- WhatsApp, Instagram, and Voice, only when your plan, connection, and the customer's consent all allow it."
        actions={
          <>
            <Link to={`/organizations/${organizationId}/journeys/executions`} className={styles.secondaryLink}>
              View executions
            </Link>
            <Link to={`/organizations/${organizationId}/journeys/new`}>
              <Button>New journey</Button>
            </Link>
          </>
        }
      />

      <AsyncBoundary data={journeys} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading journeys...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No journeys yet" description="Create one to automatically follow up with new leads across channels." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>Trigger</th>
                      <th>Steps</th>
                      <th>Status</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((journey) => (
                      <tr key={journey.id}>
                        <td>
                          <Link to={`/organizations/${organizationId}/journeys/${journey.id}`}>{journey.name}</Link>
                        </td>
                        <td>{journey.triggerType.replaceAll('_', ' ')}</td>
                        <td>{journey.steps.length}</td>
                        <td>
                          <Badge tone={journey.enabled ? 'success' : 'neutral'}>{journey.enabled ? 'Enabled' : 'Disabled'}</Badge>
                        </td>
                        <td>
                          <Button variant="secondary" onClick={() => toggleEnabled(journey.id, !journey.enabled)}>
                            {journey.enabled ? 'Disable' : 'Enable'}
                          </Button>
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
