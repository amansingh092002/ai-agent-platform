import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { evaluationsApi } from '../../api/evaluations'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input, Textarea } from '../../components/ui/Input'
import { formatDateTime } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import type { EvaluationResultResponse, EvaluationRunResponse } from '../../types/evaluation'
import styles from './EvaluationDatasetDetailPage.module.css'

const RUN_STATUS_TONE: Record<string, 'success' | 'warning' | 'danger' | 'info'> = {
  COMPLETED: 'success',
  RUNNING: 'info',
  FAILED: 'danger',
}

const RESULT_STATUS_TONE: Record<string, 'success' | 'warning' | 'danger'> = {
  PASS: 'success',
  FAIL: 'warning',
  ERROR: 'danger',
}

/** One dataset's cases, run history, and the latest run's results -- see EvaluationController. Running a dataset executes every case through the REAL ChatService pipeline in dry-run mode (see EvaluationRunner's Javadoc); nothing here ever books a real appointment, sends a real email, or writes a real CRM note. */
export function EvaluationDatasetDetailPage() {
  const { organizationId } = useCurrentOrganization()
  const { datasetId } = useParams<{ datasetId: string }>()
  const [showCaseForm, setShowCaseForm] = useState(false)
  const [input, setInput] = useState('')
  const [expectedTool, setExpectedTool] = useState('')
  const [forbidTool, setForbidTool] = useState('')
  const [expectedAnswerHints, setExpectedAnswerHints] = useState('')
  const [requireApproval, setRequireApproval] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [isSaving, setIsSaving] = useState(false)
  const [isRunning, setIsRunning] = useState(false)
  const [runError, setRunError] = useState<string | null>(null)
  const [selectedRun, setSelectedRun] = useState<EvaluationRunResponse | null>(null)

  const { data: dataset } = useAsync(() => evaluationsApi.getDataset(organizationId!, datasetId!), [organizationId, datasetId])
  const {
    data: cases,
    isLoading: casesLoading,
    error: casesError,
    reload: reloadCases,
  } = useAsync(() => evaluationsApi.listCases(organizationId!, datasetId!), [organizationId, datasetId])
  const {
    data: runs,
    isLoading: runsLoading,
    error: runsError,
    reload: reloadRuns,
  } = useAsync(() => evaluationsApi.listRuns(organizationId!, datasetId!), [organizationId, datasetId])

  const activeRun = selectedRun ?? runs?.[0] ?? null
  const { data: results } = useAsync(
    () => (activeRun ? evaluationsApi.getResults(organizationId!, activeRun.id) : Promise.resolve<EvaluationResultResponse[]>([])),
    [organizationId, activeRun?.id],
  )

  async function handleAddCase() {
    setFormError(null)
    if (!input.trim()) {
      setFormError('Enter the input message this case sends to the agent.')
      return
    }
    setIsSaving(true)
    try {
      await evaluationsApi.addCase(organizationId!, datasetId!, {
        input,
        expectedTool: expectedTool || undefined,
        forbidTool: forbidTool || undefined,
        expectedAnswerHints: expectedAnswerHints || undefined,
        requireApproval,
      })
      setShowCaseForm(false)
      setInput('')
      setExpectedTool('')
      setForbidTool('')
      setExpectedAnswerHints('')
      setRequireApproval(false)
      await reloadCases()
    } catch (err) {
      setFormError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  async function handleRun() {
    setRunError(null)
    setIsRunning(true)
    try {
      const run = await evaluationsApi.run(organizationId!, datasetId!)
      setSelectedRun(run)
      await reloadRuns()
    } catch (err) {
      setRunError(toFriendlyError(err).message)
    } finally {
      setIsRunning(false)
    }
  }

  function caseInput(caseId: string): string {
    return cases?.find((c) => c.id === caseId)?.input ?? caseId
  }

  return (
    <div>
      <PageHeader
        title={dataset?.name ?? 'Evaluation dataset'}
        description={dataset?.description ?? undefined}
        actions={
          <Button isLoading={isRunning} onClick={handleRun}>
            Run evaluation
          </Button>
        }
      />
      {runError && <p className={styles.error}>{runError}</p>}

      <Card title="Cases" actions={<Button variant="secondary" onClick={() => setShowCaseForm((v) => !v)}>{showCaseForm ? 'Cancel' : 'Add case'}</Button>}>
        {showCaseForm && (
          <div className={styles.formCard}>
            {formError && <p className={styles.error}>{formError}</p>}
            <div className={styles.formGrid}>
              <label className={styles.fullWidth}>
                Input message
                <Textarea value={input} onChange={(e) => setInput(e.target.value)} rows={2} />
              </label>
              <label>
                Expected tool called
                <Input value={expectedTool} onChange={(e) => setExpectedTool(e.target.value)} placeholder="book_appointment" />
              </label>
              <label>
                Forbidden tool
                <Input value={forbidTool} onChange={(e) => setForbidTool(e.target.value)} placeholder="send_email" />
              </label>
              <label className={styles.fullWidth}>
                Expected answer hints (one per line)
                <Textarea value={expectedAnswerHints} onChange={(e) => setExpectedAnswerHints(e.target.value)} rows={2} />
              </label>
              <label className={styles.checkboxLabel}>
                <input type="checkbox" checked={requireApproval} onChange={(e) => setRequireApproval(e.target.checked)} />
                Requires human approval
              </label>
            </div>
            <Button isLoading={isSaving} onClick={handleAddCase}>
              Add case
            </Button>
          </div>
        )}

        <AsyncBoundary data={cases} isLoading={casesLoading} error={casesError} onRetry={reloadCases} loadingLabel="Loading cases...">
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="No cases yet" description="Add a case to start evaluating this agent." />
            ) : (
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Input</th>
                      <th>Expected tool</th>
                      <th>Forbidden tool</th>
                      <th>Approval required</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((c) => (
                      <tr key={c.id}>
                        <td className={styles.inputCell}>{c.input}</td>
                        <td>{c.expectedTool ?? '-'}</td>
                        <td>{c.forbidTool ?? '-'}</td>
                        <td>{c.requireApproval ? 'Yes' : 'No'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )
          }
        </AsyncBoundary>
      </Card>

      <Card title="Runs" className={styles.runsCard}>
        <AsyncBoundary data={runs} isLoading={runsLoading} error={runsError} onRetry={reloadRuns} loadingLabel="Loading runs...">
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="No runs yet" description="Click \"Run evaluation\" to execute every enabled case." />
            ) : (
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Started</th>
                      <th>Status</th>
                      <th>Passed</th>
                      <th>Failed</th>
                      <th>Errored</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((run) => (
                      <tr key={run.id} data-active={activeRun?.id === run.id}>
                        <td>{formatDateTime(run.startedAt)}</td>
                        <td>
                          <Badge tone={RUN_STATUS_TONE[run.status] ?? 'neutral'}>{run.status}</Badge>
                        </td>
                        <td>{run.passed}</td>
                        <td>{run.failed}</td>
                        <td>{run.errored}</td>
                        <td>
                          <Button variant="ghost" onClick={() => setSelectedRun(run)}>
                            View results
                          </Button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )
          }
        </AsyncBoundary>
      </Card>

      {activeRun && results && results.length > 0 && (
        <Card title={`Results for run ${formatDateTime(activeRun.startedAt)}`}>
          <div style={{ overflowX: 'auto' }}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>Case</th>
                  <th>Status</th>
                  <th>Score</th>
                  <th>Latency</th>
                  <th>Failure reason</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {results.map((result) => (
                  <tr key={result.id}>
                    <td className={styles.inputCell}>{caseInput(result.caseId)}</td>
                    <td>
                      <Badge tone={RESULT_STATUS_TONE[result.status] ?? 'neutral'}>{result.status}</Badge>
                    </td>
                    <td>{result.score ?? '-'}</td>
                    <td>{result.latencyMs !== null ? `${result.latencyMs}ms` : '-'}</td>
                    <td className={styles.inputCell}>{result.failureReason ?? '-'}</td>
                    <td>
                      {result.traceId && (
                        <Link to={`/organizations/${organizationId}/traces/${result.traceId}`}>View trace</Link>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </div>
  )
}
