import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { guardrailsApi } from '../../api/guardrails'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { FormField } from '../../components/ui/FormField'
import { Select, Textarea, Input } from '../../components/ui/Input'
import { Switch } from '../../components/ui/Switch'
import { toFriendlyError } from '../../utils/errors'
import type { AgentGuardrailPolicyResponse, PiiAction } from '../../types/guardrail'
import styles from '../organizations/SettingsTabs.module.css'

const PII_ACTIONS: { value: PiiAction; label: string }[] = [
  { value: 'ALLOW', label: 'Allow through unchanged' },
  { value: 'REDACT', label: 'Redact automatically (recommended)' },
  { value: 'BLOCK_AND_RESPOND', label: 'Block and respond safely instead' },
  { value: 'ESCALATE', label: 'Hand off to a human' },
]

function toLines(values: string[]): string {
  return values.join('\n')
}

function fromLines(text: string): string[] {
  return text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line.length > 0)
}

/**
 * Per-agent guardrail OVERRIDES on top of the organization's own settings (see the Organization
 * Settings "Guardrails" tab) -- a deliberately trimmed set of controls (see
 * AgentGuardrailPolicy's Javadoc): topics, personal-information handling, response length, and
 * whether every tool call needs approval / a human hand-off is available, all specific to THIS
 * agent. Leaving a field blank means "use the organization's setting" -- it never loosens it.
 */
export function AgentGuardrailsTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { data: policy, isLoading, error, reload } = useAsync(() => guardrailsApi.getAgentPolicy(organizationId, agentId), [organizationId, agentId])

  return (
    <Card title="Guardrails" actions={<span className={styles.hint}>Overrides the organization default</span>}>
      <AsyncBoundary data={policy} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading guardrails...">
        {(currentPolicy) => (
          <AgentGuardrailsForm organizationId={organizationId} agentId={agentId} policy={currentPolicy} onSaved={reload} />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function AgentGuardrailsForm({
  organizationId,
  agentId,
  policy,
  onSaved,
}: {
  organizationId: string
  agentId: string
  policy: AgentGuardrailPolicyResponse
  onSaved: () => void
}) {
  const [blockedTopics, setBlockedTopics] = useState(toLines(policy.blockedTopics))
  const [escalationTopics, setEscalationTopics] = useState(toLines(policy.escalationTopics))
  const [piiAction, setPiiAction] = useState<PiiAction | ''>(policy.piiAction ?? '')
  const [maxResponseLength, setMaxResponseLength] = useState(policy.maxResponseLength?.toString() ?? '')
  const [requireApprovalForAllTools, setRequireApprovalForAllTools] = useState(policy.requireApprovalForAllTools ?? false)
  const [transferToHumanEnabled, setTransferToHumanEnabled] = useState(policy.transferToHumanEnabled ?? true)
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  useEffect(() => {
    setBlockedTopics(toLines(policy.blockedTopics))
    setEscalationTopics(toLines(policy.escalationTopics))
    setPiiAction(policy.piiAction ?? '')
    setMaxResponseLength(policy.maxResponseLength?.toString() ?? '')
    setRequireApprovalForAllTools(policy.requireApprovalForAllTools ?? false)
    setTransferToHumanEnabled(policy.transferToHumanEnabled ?? true)
  }, [policy])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await guardrailsApi.updateAgentPolicy(organizationId, agentId, {
        blockedTopics: fromLines(blockedTopics),
        escalationTopics: fromLines(escalationTopics),
        piiAction: piiAction === '' ? null : piiAction,
        maxResponseLength: maxResponseLength === '' ? null : Number(maxResponseLength),
        requireApprovalForAllTools,
        transferToHumanEnabled,
      })
      setSaveSuccess(true)
      onSaved()
    } catch (err) {
      setSaveError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <form onSubmit={handleSubmit} className={styles.form}>
      {saveError && <p className={styles.error}>{saveError}</p>}
      {saveSuccess && <p className={styles.success}>Guardrails saved.</p>}

      <FormField label="Additional topics to refuse" htmlFor="agentBlockedTopics" hint="One per line, on top of the organization's own list.">
        <Textarea id="agentBlockedTopics" rows={3} value={blockedTopics} onChange={(e) => setBlockedTopics(e.target.value)} />
      </FormField>
      <FormField label="Additional topics to hand off to a human" htmlFor="agentEscalationTopics" hint="One per line, on top of the organization's own list.">
        <Textarea id="agentEscalationTopics" rows={3} value={escalationTopics} onChange={(e) => setEscalationTopics(e.target.value)} />
      </FormField>
      <FormField label="When a response contains personal information" htmlFor="agentPiiAction" hint="Leave blank to use the organization's setting.">
        <Select id="agentPiiAction" value={piiAction} onChange={(e) => setPiiAction(e.target.value as PiiAction | '')}>
          <option value="">Use organization setting</option>
          {PII_ACTIONS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
      </FormField>
      <FormField label="Maximum response length (characters)" htmlFor="agentMaxResponseLength" hint="Leave blank to use the organization's setting.">
        <Input id="agentMaxResponseLength" type="number" min={100} value={maxResponseLength} onChange={(e) => setMaxResponseLength(e.target.value)} />
      </FormField>
      <Switch
        id="agentRequireApprovalForAllTools"
        checked={requireApprovalForAllTools}
        onChange={(e) => setRequireApprovalForAllTools(e.target.checked)}
        label="Require human approval before ANY tool runs for this agent"
      />
      <Switch
        id="agentTransferToHumanEnabled"
        checked={transferToHumanEnabled}
        onChange={(e) => setTransferToHumanEnabled(e.target.checked)}
        label="Allow this agent to hand off to a human"
      />

      <div className={styles.formActions}>
        <Button type="submit" isLoading={isSaving}>
          Save guardrails
        </Button>
      </div>
    </form>
  )
}
