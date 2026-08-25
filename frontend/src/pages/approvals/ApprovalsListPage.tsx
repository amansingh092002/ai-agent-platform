import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { approvalsApi } from '../../api/approvals'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Select } from '../../components/ui/Input'
import { formatDateTime } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import type { ApprovalStatus, ApprovalSummaryResponse } from '../../types/approval'
import styles from './ApprovalsListPage.module.css'

const RISK_TONE: Record<string, 'info' | 'success' | 'warning'> = {
  READ_ONLY: 'info',
  LOW_RISK: 'success',
  HIGH_RISK: 'warning',
}

const STATUS_OPTIONS: { value: ApprovalStatus | ''; label: string }[] = [
  { value: 'PENDING', label: 'Pending' },
  { value: '', label: 'All' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'EXECUTED', label: 'Executed' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'EXPIRED', label: 'Expired' },
  { value: 'FAILED', label: 'Failed' },
]

/** Human-in-the-Loop approvals dashboard -- see ApprovalController. Every action goes through the backend's own authorization/revalidation; this page only ever reflects what the API actually did. */
export function ApprovalsListPage() {
  const { organizationId } = useCurrentOrganization()
  const [status, setStatus] = useState<ApprovalStatus | ''>('PENDING')
  const [actionError, setActionError] = useState<string | null>(null)
  const [infoMessage, setInfoMessage] = useState<string | null>(null)
  const [pendingId, setPendingId] = useState<string | null>(null)
  const [rejectingId, setRejectingId] = useState<string | null>(null)
  const [rejectReason, setRejectReason] = useState('')

  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const { data: approvals, isLoading, error, reload } = useAsync(
    () => approvalsApi.list(organizationId!, status || undefined),
    [organizationId, status],
  )

  function agentName(agentId: string): string {
    return agents?.find((agent) => agent.id === agentId)?.name ?? agentId
  }

  async function handleApprove(approval: ApprovalSummaryResponse) {
    setActionError(null)
    setInfoMessage(null)
    setPendingId(approval.id)
    try {
      const result = await approvalsApi.approve(organizationId!, approval.id)
      setInfoMessage(describeOutcome(result.state, result.safeMessage, result.message?.content))
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setPendingId(null)
    }
  }

  async function handleReject(approval: ApprovalSummaryResponse) {
    setActionError(null)
    setInfoMessage(null)
    setPendingId(approval.id)
    try {
      const result = await approvalsApi.reject(organizationId!, approval.id, { reason: rejectReason || undefined })
      setInfoMessage(describeOutcome(result.state, result.safeMessage, result.message?.content))
      setRejectingId(null)
      setRejectReason('')
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setPendingId(null)
    }
  }

  return (
    <div>
      <PageHeader title="Approvals" description="Tool calls your agents paused for human review before executing." />

      <Card className={styles.filters}>
        <div className={styles.filterRow}>
          <Select value={status} onChange={(e) => setStatus(e.target.value as ApprovalStatus | '')} aria-label="Filter by status">
            {STATUS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </Select>
        </div>
      </Card>

      {actionError && <p className={styles.error}>{actionError}</p>}
      {infoMessage && <p>{infoMessage}</p>}

      <AsyncBoundary data={approvals} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading approvals...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No approvals" description="Nothing is waiting for review right now." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Tool</th>
                      <th>Agent</th>
                      <th>Conversation</th>
                      <th>Requested</th>
                      <th>Risk</th>
                      <th>Summary</th>
                      <th>Status</th>
                      <th>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((approval) => (
                      <tr key={approval.id}>
                        <td>{approval.toolName.replaceAll('_', ' ')}</td>
                        <td>{agentName(approval.agentId)}</td>
                        <td>
                          <Link to={`/organizations/${organizationId}/conversations/${approval.conversationId}`}>View</Link>
                        </td>
                        <td>{formatDateTime(approval.requestedAt)}</td>
                        <td>
                          <Badge tone={RISK_TONE[approval.riskLevel] ?? 'neutral'}>{approval.riskLevel.replace('_', ' ')}</Badge>
                        </td>
                        <td className={styles.summary}>{approval.argumentsSummary}</td>
                        <td>
                          <Badge>{approval.status}</Badge>
                        </td>
                        <td>
                          {approval.status === 'PENDING' && (
                            <div className={styles.actions}>
                              <Button isLoading={pendingId === approval.id} onClick={() => handleApprove(approval)}>
                                Approve
                              </Button>
                              {rejectingId === approval.id ? (
                                <>
                                  <input
                                    aria-label="Rejection reason"
                                    placeholder="Reason (optional)"
                                    value={rejectReason}
                                    onChange={(e) => setRejectReason(e.target.value)}
                                  />
                                  <Button
                                    variant="danger"
                                    isLoading={pendingId === approval.id}
                                    onClick={() => handleReject(approval)}
                                  >
                                    Confirm reject
                                  </Button>
                                  <Button variant="secondary" onClick={() => setRejectingId(null)}>
                                    Cancel
                                  </Button>
                                </>
                              ) : (
                                <Button variant="danger" onClick={() => setRejectingId(approval.id)}>
                                  Reject
                                </Button>
                              )}
                            </div>
                          )}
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

function describeOutcome(state: string, safeMessage: string | null, messageContent: string | undefined): string {
  if (state === 'COMPLETED' && messageContent) {
    return `Done. The agent replied: "${messageContent}"`
  }
  if (state === 'APPROVAL_REQUIRED') {
    return safeMessage ?? 'Another action now needs review.'
  }
  return safeMessage ?? 'That could not be completed.'
}
