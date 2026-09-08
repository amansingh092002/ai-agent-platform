import { useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { journeysApi } from '../../api/journeys'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { formatDate } from '../../utils/formatters'
import styles from './Journeys.module.css'

const REASON_LABEL: Record<string, string> = {
  SOURCE_ELIGIBLE: 'Available',
  NOT_SUBSCRIBED: "Not included in this organization's plan",
  NOT_CONNECTED: 'Channel is not connected',
  NOT_REACHABLE: 'Customer has no reachable identity on this channel',
  OPTED_OUT: 'Customer opted out of this channel',
  OUTSIDE_BUSINESS_HOURS: 'Outside configured business hours',
  RATE_LIMITED: 'Hourly outbound action limit reached',
  ERROR: 'Could not be evaluated',
}

/** Section 46: customer, stage, next action, selected channel, and WHY -- read directly from JourneyActionAttempt rows, never fabricated. */
export function JourneyExecutionDetailPage() {
  const { organizationId } = useCurrentOrganization()
  const { executionId } = useParams<{ executionId: string }>()
  const { mode } = useUiMode()
  const isClient = mode === 'client'

  const { data: execution, isLoading, error, reload } = useAsync(
    () => journeysApi.getExecution(organizationId!, executionId!),
    [organizationId, executionId],
  )
  const { data: attempts } = useAsync(() => journeysApi.listActionAttempts(organizationId!, executionId!), [organizationId, executionId])
  const { data: conditionEvaluations } = useAsync(
    () => journeysApi.listConditionEvaluations(organizationId!, executionId!),
    [organizationId, executionId],
  )

  async function handleCancel() {
    await journeysApi.cancelExecution(organizationId!, executionId!)
    await reload()
  }

  return (
    <div>
      <PageHeader title="Journey Execution" description="Full detail of one customer's run through a journey, including why each channel was (or wasn't) used." />

      <AsyncBoundary data={execution} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading execution...">
        {(exec) => (
          <>
            <Card title="Overview" className={styles.formCard}>
              <div className={styles.stack}>
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Status</span>
                  <Badge tone={exec.status === 'COMPLETED' ? 'success' : exec.status === 'FAILED' ? 'danger' : 'neutral'}>{exec.status}</Badge>
                </div>
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Stage</span>
                  <span>{exec.stage.replaceAll('_', ' ')}</span>
                </div>
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Source channel</span>
                  <span>{exec.sourceChannel}</span>
                </div>
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Primary channel</span>
                  <span>{exec.primaryChannel}</span>
                </div>
                {!isClient && (
                  <div className={styles.readonlyRow}>
                    <span className={styles.readonlyLabel}>Next run</span>
                    <span>{exec.nextRunAt ? formatDate(exec.nextRunAt) : '--'}</span>
                  </div>
                )}
                <div className={styles.readonlyRow}>
                  <span className={styles.readonlyLabel}>Started</span>
                  <span>{formatDate(exec.startedAt)}</span>
                </div>
                {!isClient && (
                  <div className={styles.readonlyRow}>
                    <span className={styles.readonlyLabel}>Expires</span>
                    <span>{formatDate(exec.expiresAt)}</span>
                  </div>
                )}
                {exec.endedReason && (
                  <div className={styles.readonlyRow}>
                    <span className={styles.readonlyLabel}>Ended reason</span>
                    <span>{exec.endedReason.replaceAll('_', ' ')}</span>
                  </div>
                )}
              </div>
              {exec.status === 'PENDING' && (
                <div style={{ marginTop: 'var(--space-3)' }}>
                  <Button variant="danger" onClick={handleCancel}>
                    Cancel execution
                  </Button>
                </div>
              )}
            </Card>

            <Card title={isClient ? 'Recent activity' : 'Channel selection history'}>
              {!attempts || attempts.length === 0 ? (
                <p>No outbound action has been attempted yet.</p>
              ) : (
                <div style={{ overflowX: 'auto' }}>
                  <table className={styles.table}>
                    <thead>
                      <tr>
                        {isClient ? (
                          <>
                            <th>Channel</th>
                            <th>Outcome</th>
                            <th>When</th>
                          </>
                        ) : (
                          <>
                            <th>Requested</th>
                            <th>Selected</th>
                            <th>Decision</th>
                            <th>Why</th>
                            <th>Fallback tried</th>
                            <th>Outcome</th>
                            <th>Smart selection reasoning</th>
                            <th>When</th>
                          </>
                        )}
                      </tr>
                    </thead>
                    <tbody>
                      {attempts.map((attempt) => (
                        <tr key={attempt.id}>
                          {isClient ? (
                            <>
                              <td>{attempt.selectedChannel ?? attempt.requestedChannel}</td>
                              <td>
                                <Badge tone={attempt.outcome === 'SUCCESS' ? 'success' : attempt.outcome === 'FAILED' ? 'danger' : 'neutral'}>
                                  {attempt.outcome}
                                </Badge>
                              </td>
                              <td>{formatDate(attempt.createdAt)}</td>
                            </>
                          ) : (
                            <>
                              <td>{attempt.requestedChannel}</td>
                              <td>{attempt.selectedChannel ?? '--'}</td>
                              <td>{attempt.decision}</td>
                              <td>{REASON_LABEL[attempt.reasonCode ?? ''] ?? attempt.reasonCode ?? '--'}</td>
                              <td>{attempt.fallbackAttempted ? 'Yes' : 'No'}</td>
                              <td>
                                <Badge tone={attempt.outcome === 'SUCCESS' ? 'success' : attempt.outcome === 'FAILED' ? 'danger' : 'neutral'}>
                                  {attempt.outcome}
                                </Badge>
                              </td>
                              <td>{attempt.selectionReason ?? '--'}</td>
                              <td>{formatDate(attempt.createdAt)}</td>
                            </>
                          )}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>

            {!isClient && (
              <Card title="Condition evaluations">
                {!conditionEvaluations || conditionEvaluations.length === 0 ? (
                  <p>No CONDITION step has been evaluated yet.</p>
                ) : (
                  <div style={{ overflowX: 'auto' }}>
                    <table className={styles.table}>
                      <thead>
                        <tr>
                          <th>Field</th>
                          <th>Operator</th>
                          <th>Value</th>
                          <th>Result</th>
                          <th>When</th>
                        </tr>
                      </thead>
                      <tbody>
                        {conditionEvaluations.map((evaluation) => (
                          <tr key={evaluation.id}>
                            <td>{evaluation.conditionField.replaceAll('_', ' ')}</td>
                            <td>{evaluation.conditionOperator.replaceAll('_', ' ')}</td>
                            <td>{evaluation.conditionValue ?? '--'}</td>
                            <td>
                              <Badge tone={evaluation.result ? 'success' : 'neutral'}>{evaluation.result ? 'True' : 'False'}</Badge>
                            </td>
                            <td>{formatDate(evaluation.createdAt)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </Card>
            )}
          </>
        )}
      </AsyncBoundary>
    </div>
  )
}
