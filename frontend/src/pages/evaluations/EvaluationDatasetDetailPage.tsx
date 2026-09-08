import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { evaluationsApi } from '../../api/evaluations'
import { journeysApi } from '../../api/journeys'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { formatDateTime } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import type { EvaluationCaseType, EvaluationResultResponse, EvaluationRunResponse } from '../../types/evaluation'
import type { ConversationChannel, JourneyTriggerType } from '../../types/journey'
import styles from './EvaluationDatasetDetailPage.module.css'

const TRIGGER_TYPES: JourneyTriggerType[] = [
  'LEAD_CREATED',
  'LEAD_QUALIFIED',
  'APPOINTMENT_BOOKED',
  'APPOINTMENT_COMPLETED',
  'CONVERSATION_STARTED',
  'OUTCOME_EVENT',
]
const CHANNELS: ConversationChannel[] = ['WHATSAPP', 'INSTAGRAM', 'VOICE']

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
  const [caseType, setCaseType] = useState<EvaluationCaseType>('CHAT')
  const [input, setInput] = useState('')
  const [expectedTool, setExpectedTool] = useState('')
  const [forbidTool, setForbidTool] = useState('')
  const [expectedAnswerHints, setExpectedAnswerHints] = useState('')
  const [requireApproval, setRequireApproval] = useState(false)
  // Journey-case-only fields.
  const [journeyId, setJourneyId] = useState('')
  const [triggerType, setTriggerType] = useState<JourneyTriggerType>('LEAD_CREATED')
  const [expectedJourneyStarted, setExpectedJourneyStarted] = useState<'' | 'true' | 'false'>('')
  const [expectedSelectedChannel, setExpectedSelectedChannel] = useState('')
  const [expectedConditionResult, setExpectedConditionResult] = useState<'' | 'true' | 'false'>('')
  const [expectedJourneyOutcome, setExpectedJourneyOutcome] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [isSaving, setIsSaving] = useState(false)
  const [isRunning, setIsRunning] = useState(false)
  const [runError, setRunError] = useState<string | null>(null)
  const [selectedRun, setSelectedRun] = useState<EvaluationRunResponse | null>(null)

  const { data: dataset } = useAsync(() => evaluationsApi.getDataset(organizationId!, datasetId!), [organizationId, datasetId])
  const { data: journeys } = useAsync(() => journeysApi.list(organizationId!), [organizationId])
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

  function resetCaseForm() {
    setInput('')
    setExpectedTool('')
    setForbidTool('')
    setExpectedAnswerHints('')
    setRequireApproval(false)
    setJourneyId('')
    setTriggerType('LEAD_CREATED')
    setExpectedJourneyStarted('')
    setExpectedSelectedChannel('')
    setExpectedConditionResult('')
    setExpectedJourneyOutcome('')
  }

  async function handleAddCase() {
    setFormError(null)
    if (!input.trim()) {
      setFormError('Enter a short label describing this case.')
      return
    }
    if (caseType === 'JOURNEY' && !journeyId) {
      setFormError('Select which journey this case triggers.')
      return
    }
    setIsSaving(true)
    try {
      await evaluationsApi.addCase(organizationId!, datasetId!, {
        input,
        expectedTool: caseType === 'CHAT' ? expectedTool || undefined : undefined,
        forbidTool: caseType === 'CHAT' ? forbidTool || undefined : undefined,
        expectedAnswerHints: caseType === 'CHAT' ? expectedAnswerHints || undefined : undefined,
        requireApproval,
        caseType,
        journeyId: caseType === 'JOURNEY' ? journeyId : undefined,
        triggerType: caseType === 'JOURNEY' ? triggerType : undefined,
        expectedJourneyStarted: expectedJourneyStarted === '' ? undefined : expectedJourneyStarted === 'true',
        expectedSelectedChannel: expectedSelectedChannel || undefined,
        expectedConditionResult: expectedConditionResult === '' ? undefined : expectedConditionResult === 'true',
        expectedJourneyOutcome: expectedJourneyOutcome || undefined,
      })
      setShowCaseForm(false)
      resetCaseForm()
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
            <fieldset style={{ border: 'none', padding: 0, margin: '0 0 12px 0' }}>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', marginRight: '16px' }}>
                <input type="radio" name="case-type" checked={caseType === 'CHAT'} onChange={() => setCaseType('CHAT')} />
                Chat
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                <input type="radio" name="case-type" checked={caseType === 'JOURNEY'} onChange={() => setCaseType('JOURNEY')} />
                Journey
              </label>
            </fieldset>
            <div className={styles.formGrid}>
              <label className={styles.fullWidth}>
                {caseType === 'CHAT' ? 'Input message' : 'Case label'}
                <Textarea
                  value={input}
                  onChange={(e) => setInput(e.target.value)}
                  rows={2}
                  placeholder={caseType === 'CHAT' ? undefined : 'e.g. "New lead starts the WhatsApp follow-up journey"'}
                />
              </label>

              {caseType === 'CHAT' ? (
                <>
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
                </>
              ) : (
                <>
                  <label>
                    Journey
                    <Select value={journeyId} onChange={(e) => setJourneyId(e.target.value)}>
                      <option value="">Select a journey</option>
                      {journeys?.map((j) => (
                        <option key={j.id} value={j.id}>
                          {j.name}
                        </option>
                      ))}
                    </Select>
                  </label>
                  <label>
                    Trigger
                    <Select value={triggerType} onChange={(e) => setTriggerType(e.target.value as JourneyTriggerType)}>
                      {TRIGGER_TYPES.map((t) => (
                        <option key={t} value={t}>
                          {t.replaceAll('_', ' ')}
                        </option>
                      ))}
                    </Select>
                  </label>
                  <label>
                    Journey should start
                    <Select value={expectedJourneyStarted} onChange={(e) => setExpectedJourneyStarted(e.target.value as '' | 'true' | 'false')}>
                      <option value="">No assertion</option>
                      <option value="true">Yes</option>
                      <option value="false">No</option>
                    </Select>
                  </label>
                  <label>
                    Expected selected channel
                    <Select value={expectedSelectedChannel} onChange={(e) => setExpectedSelectedChannel(e.target.value)}>
                      <option value="">No assertion</option>
                      {CHANNELS.map((c) => (
                        <option key={c} value={c}>
                          {c}
                        </option>
                      ))}
                    </Select>
                  </label>
                  <label>
                    Expected condition result
                    <Select value={expectedConditionResult} onChange={(e) => setExpectedConditionResult(e.target.value as '' | 'true' | 'false')}>
                      <option value="">No assertion</option>
                      <option value="true">True branch</option>
                      <option value="false">False branch</option>
                    </Select>
                  </label>
                  <label>
                    Expected journey outcome
                    <Input value={expectedJourneyOutcome} onChange={(e) => setExpectedJourneyOutcome(e.target.value)} placeholder="JOURNEY_COMPLETED" />
                  </label>
                </>
              )}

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
                      <th>Type</th>
                      <th>Input</th>
                      <th>Expected tool / channel</th>
                      <th>Forbidden tool</th>
                      <th>Approval required</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((c) => (
                      <tr key={c.id}>
                        <td>
                          <Badge tone={c.caseType === 'JOURNEY' ? 'info' : 'neutral'}>{c.caseType}</Badge>
                        </td>
                        <td className={styles.inputCell}>{c.input}</td>
                        <td>{c.caseType === 'JOURNEY' ? (c.expectedSelectedChannel ?? '-') : (c.expectedTool ?? '-')}</td>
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
              <EmptyState title="No runs yet" description='Click "Run evaluation" to execute every enabled case.' />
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
                      <div style={{ display: 'flex', gap: '8px', alignItems: 'center' }}>
                        {result.traceId && <Link to={`/organizations/${organizationId}/traces/${result.traceId}`}>View trace</Link>}
                        {result.journeyExecutionId && (
                          <Link to={`/organizations/${organizationId}/journeys/executions/${result.journeyExecutionId}`}>View journey</Link>
                        )}
                        <Button
                          variant="ghost"
                          onClick={async () => {
                            const replayed = await evaluationsApi.replay(organizationId!, activeRun.id, result.id)
                            const newRuns = await evaluationsApi.listRuns(organizationId!, datasetId!)
                            const newRun = newRuns.find((r) => r.id === replayed.runId) ?? null
                            setSelectedRun(newRun)
                            await reloadRuns()
                          }}
                        >
                          Replay
                        </Button>
                      </div>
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
