import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { tracesApi } from '../../api/traces'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { formatDateTime } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import type { AgentTraceStepResponse } from '../../types/trace'
import styles from './TraceDetailPage.module.css'

const STEP_LABEL: Record<string, string> = {
  REQUEST: 'Request',
  MEMORY_RETRIEVAL: 'Memory retrieval',
  RAG_RETRIEVAL: 'Knowledge retrieval',
  LLM_CALL: 'LLM call',
  TOOL_CALL: 'Tool call',
  APPROVAL: 'Human approval',
  FINAL_RESPONSE: 'Final response',
  ERROR: 'Error',
}

/** One trace's full execution timeline -- see AgentTraceStep's Javadoc. Ordered by sequenceNumber, exactly as the backend persisted it; this page never re-sorts or infers structure the backend didn't already produce. */
export function TraceDetailPage() {
  const { organizationId } = useCurrentOrganization()
  const { traceId } = useParams<{ traceId: string }>()
  const navigate = useNavigate()
  const [replayError, setReplayError] = useState<string | null>(null)
  const [isReplaying, setIsReplaying] = useState(false)

  const { data: trace, isLoading, error, reload } = useAsync(
    () => tracesApi.get(organizationId!, traceId!),
    [organizationId, traceId],
  )

  async function handleReplay() {
    setReplayError(null)
    setIsReplaying(true)
    try {
      const result = await tracesApi.replay(organizationId!, traceId!)
      navigate(`/organizations/${organizationId}/traces/${result.newTraceId}`)
    } catch (err) {
      setReplayError(toFriendlyError(err).message)
    } finally {
      setIsReplaying(false)
    }
  }

  return (
    <div>
      <PageHeader
        title="Trace"
        description="Full step-by-step execution timeline."
        actions={
          <Button variant="secondary" isLoading={isReplaying} onClick={handleReplay}>
            Replay (dry run)
          </Button>
        }
      />
      {replayError && <p className={styles.error}>{replayError}</p>}

      <AsyncBoundary data={trace} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading trace...">
        {(detail) => (
          <>
            <Card className={styles.summaryCard}>
              <div className={styles.summaryGrid}>
                <div>
                  <span className={styles.summaryLabel}>Status</span>
                  <Badge>{detail.status.replace('_', ' ')}</Badge>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Channel</span>
                  <span>{detail.channel}</span>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Type</span>
                  <span>{detail.executionType}</span>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Started</span>
                  <span>{formatDateTime(detail.startedAt)}</span>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Duration</span>
                  <span>{detail.durationMs !== null ? `${detail.durationMs}ms` : '-'}</span>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Tokens (in / out)</span>
                  <span>
                    {detail.totalInputTokens ?? '-'} / {detail.totalOutputTokens ?? '-'}
                  </span>
                </div>
                <div>
                  <span className={styles.summaryLabel}>Estimated cost</span>
                  <span>{detail.estimatedCostUsd ? `$${detail.estimatedCostUsd}` : 'unknown'}</span>
                </div>
                {detail.conversationId && (
                  <div>
                    <span className={styles.summaryLabel}>Conversation</span>
                    <Link to={`/organizations/${organizationId}/conversations/${detail.conversationId}`}>View</Link>
                  </div>
                )}
              </div>
              {detail.errorMessageSafe && <p className={styles.error}>{detail.errorMessageSafe}</p>}
            </Card>

            <Card>
              <ol className={styles.timeline}>
                {detail.steps.map((step) => (
                  <TimelineStep key={step.id} step={step} />
                ))}
              </ol>
            </Card>
          </>
        )}
      </AsyncBoundary>
    </div>
  )
}

function TimelineStep({ step }: { step: AgentTraceStepResponse }) {
  return (
    <li className={styles.step} data-success={step.success}>
      <div className={styles.stepHeader}>
        <span className={styles.stepType}>{STEP_LABEL[step.stepType] ?? step.stepType}</span>
        {step.name && <span className={styles.stepName}>{step.name}</span>}
        {!step.success && <Badge tone="danger">Failed</Badge>}
        {step.durationMs !== null && <span className={styles.stepDuration}>{step.durationMs}ms</span>}
      </div>
      {(step.provider || step.model) && (
        <div className={styles.stepMeta}>
          {step.provider} {step.model} {step.modelTier && `· ${step.modelTier} tier`}
          {step.inputTokens !== null && ` · ${step.inputTokens} in / ${step.outputTokens} out tokens`}
        </div>
      )}
      {step.routeReason && <div className={styles.stepMeta}>Routing: {step.routeReason}</div>}
      {step.inputSummary && <p className={styles.stepText}>In: {step.inputSummary}</p>}
      {step.outputSummary && <p className={styles.stepText}>Out: {step.outputSummary}</p>}
      {step.errorMessage && <p className={styles.stepError}>{step.errorMessage}</p>}
    </li>
  )
}
