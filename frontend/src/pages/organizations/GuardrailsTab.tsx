import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { guardrailsApi } from '../../api/guardrails'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { FormField } from '../../components/ui/FormField'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { Switch } from '../../components/ui/Switch'
import { toFriendlyError } from '../../utils/errors'
import type { OrganizationGuardrailPolicyResponse, PiiAction, PromptInjectionAction } from '../../types/guardrail'
import styles from './SettingsTabs.module.css'

const PII_ACTIONS: { value: PiiAction; label: string }[] = [
  { value: 'ALLOW', label: 'Allow through unchanged' },
  { value: 'REDACT', label: 'Redact automatically (recommended)' },
  { value: 'BLOCK_AND_RESPOND', label: 'Block and respond safely instead' },
  { value: 'ESCALATE', label: 'Hand off to a human' },
]

const INJECTION_ACTIONS: { value: PromptInjectionAction; label: string }[] = [
  { value: 'ALLOW', label: 'Allow, just flag it for review' },
  { value: 'ESCALATE', label: 'Hand off to a human' },
  { value: 'BLOCK_AND_RESPOND', label: 'Block and respond safely instead' },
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
 * Organization-wide guardrail configuration (see GuardrailController/GuardrailEngine). Uses
 * plain language for every control -- see the phase's own "instead of DENY_TOOL_EXECUTION show
 * 'Do not allow this action'" requirement -- and never exposes internal reason codes. The backend
 * remains authoritative: every save here is re-validated by GuardrailEngine on the next real
 * request, this form is not itself the enforcement point.
 */
export function GuardrailsTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: policy, isLoading, error, reload } = useAsync(() => guardrailsApi.getOrganizationPolicy(organizationId), [organizationId])

  return (
    <Card
      title="Guardrails"
      actions={<span className={styles.hint}>Platform default</span>}
    >
      <p className={styles.hint} style={{ marginBottom: 'var(--space-4)' }}>
        Controls what every agent in this organization can say, do, and access. An agent's own settings can add
        extra restrictions on top of these, but can never loosen them.
      </p>
      <AsyncBoundary data={policy} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading guardrails...">
        {(currentPolicy) => (
          <GuardrailsForm organizationId={organizationId} policy={currentPolicy} canManage={canManage} onSaved={reload} />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function GuardrailsForm({
  organizationId,
  policy,
  canManage,
  onSaved,
}: {
  organizationId: string
  policy: OrganizationGuardrailPolicyResponse
  canManage: boolean
  onSaved: () => void
}) {
  const [blockedTopics, setBlockedTopics] = useState(toLines(policy.blockedTopics))
  const [escalationTopics, setEscalationTopics] = useState(toLines(policy.escalationTopics))
  const [promptInjectionAction, setPromptInjectionAction] = useState<PromptInjectionAction>(policy.promptInjectionAction ?? 'ALLOW')
  const [piiAction, setPiiAction] = useState<PiiAction>(policy.piiAction ?? 'REDACT')
  const [forbiddenOutputPhrases, setForbiddenOutputPhrases] = useState(toLines(policy.forbiddenOutputPhrases))
  const [requiredDisclaimer, setRequiredDisclaimer] = useState(policy.requiredDisclaimer ?? '')
  const [maxResponseLength, setMaxResponseLength] = useState(policy.maxResponseLength?.toString() ?? '')
  const [requireApprovalForAllTools, setRequireApprovalForAllTools] = useState(policy.requireApprovalForAllTools ?? false)
  const [transferToHumanEnabled, setTransferToHumanEnabled] = useState(policy.transferToHumanEnabled ?? true)
  const [maxEmailRecipients, setMaxEmailRecipients] = useState(policy.maxEmailRecipients?.toString() ?? '1')
  const [blockedEmailDomains, setBlockedEmailDomains] = useState(toLines(policy.blockedEmailDomains))
  const [businessHoursEnabled, setBusinessHoursEnabled] = useState(policy.businessHoursEnabled ?? false)
  const [businessHoursStart, setBusinessHoursStart] = useState(policy.businessHoursStart ?? '09:00')
  const [businessHoursEnd, setBusinessHoursEnd] = useState(policy.businessHoursEnd ?? '18:00')
  const [businessHoursTimezone, setBusinessHoursTimezone] = useState(policy.businessHoursTimezone ?? 'UTC')
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  useEffect(() => {
    setBlockedTopics(toLines(policy.blockedTopics))
    setEscalationTopics(toLines(policy.escalationTopics))
    setPromptInjectionAction(policy.promptInjectionAction ?? 'ALLOW')
    setPiiAction(policy.piiAction ?? 'REDACT')
    setForbiddenOutputPhrases(toLines(policy.forbiddenOutputPhrases))
    setRequiredDisclaimer(policy.requiredDisclaimer ?? '')
    setMaxResponseLength(policy.maxResponseLength?.toString() ?? '')
    setRequireApprovalForAllTools(policy.requireApprovalForAllTools ?? false)
    setTransferToHumanEnabled(policy.transferToHumanEnabled ?? true)
    setMaxEmailRecipients(policy.maxEmailRecipients?.toString() ?? '1')
    setBlockedEmailDomains(toLines(policy.blockedEmailDomains))
    setBusinessHoursEnabled(policy.businessHoursEnabled ?? false)
    setBusinessHoursStart(policy.businessHoursStart ?? '09:00')
    setBusinessHoursEnd(policy.businessHoursEnd ?? '18:00')
    setBusinessHoursTimezone(policy.businessHoursTimezone ?? 'UTC')
  }, [policy])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await guardrailsApi.updateOrganizationPolicy(organizationId, {
        blockedTopics: fromLines(blockedTopics),
        escalationTopics: fromLines(escalationTopics),
        piiAction,
        forbiddenOutputPhrases: fromLines(forbiddenOutputPhrases),
        requiredDisclaimer: requiredDisclaimer || null,
        maxResponseLength: maxResponseLength === '' ? null : Number(maxResponseLength),
        maxEmailRecipients: maxEmailRecipients === '' ? null : Number(maxEmailRecipients),
        blockedEmailDomains: fromLines(blockedEmailDomains),
        transferToHumanEnabled,
        businessHoursEnabled,
        businessHoursStart,
        businessHoursEnd,
        businessHoursTimezone,
        requireApprovalForAllTools,
        promptInjectionAction,
      })
      setSaveSuccess(true)
      onSaved()
    } catch (err) {
      setSaveError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  if (!canManage) {
    return <p className={styles.hint}>Only owners and admins can manage guardrail settings.</p>
  }

  return (
    <form onSubmit={handleSubmit} className={styles.form}>
      {saveError && <p className={styles.error}>{saveError}</p>}
      {saveSuccess && <p className={styles.success}>Guardrails saved.</p>}

      <h3>Safety</h3>
      <FormField label="Topics to refuse" htmlFor="blockedTopics" hint="One per line. A message mentioning any of these gets a safe, generic decline -- the AI is never asked about it.">
        <Textarea id="blockedTopics" rows={3} value={blockedTopics} onChange={(e) => setBlockedTopics(e.target.value)} />
      </FormField>
      <FormField label="Topics to hand off to a human" htmlFor="escalationTopics" hint="One per line. Takes priority over refused topics -- e.g. medical emergencies, safety concerns.">
        <Textarea id="escalationTopics" rows={3} value={escalationTopics} onChange={(e) => setEscalationTopics(e.target.value)} />
      </FormField>
      <FormField label="If a message tries to override the AI's instructions" htmlFor="promptInjectionAction">
        <Select id="promptInjectionAction" value={promptInjectionAction} onChange={(e) => setPromptInjectionAction(e.target.value as PromptInjectionAction)}>
          {INJECTION_ACTIONS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
      </FormField>

      <h3>Privacy</h3>
      <FormField label="When a response contains personal information" htmlFor="piiAction" hint="Applies to emails, phone numbers, card numbers, and similar patterns in the AI's own replies.">
        <Select id="piiAction" value={piiAction} onChange={(e) => setPiiAction(e.target.value as PiiAction)}>
          {PII_ACTIONS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
      </FormField>
      <FormField label="Claims the AI must never make" htmlFor="forbiddenOutputPhrases" hint="One per line, e.g. 'guaranteed returns'. A response containing one is replaced with a safe answer.">
        <Textarea id="forbiddenOutputPhrases" rows={3} value={forbiddenOutputPhrases} onChange={(e) => setForbiddenOutputPhrases(e.target.value)} />
      </FormField>
      <FormField label="Disclaimer to add to every response" htmlFor="requiredDisclaimer" hint="Optional. Appended automatically if not already present.">
        <Input id="requiredDisclaimer" value={requiredDisclaimer} onChange={(e) => setRequiredDisclaimer(e.target.value)} />
      </FormField>
      <FormField label="Maximum response length (characters)" htmlFor="maxResponseLength">
        <Input id="maxResponseLength" type="number" min={100} value={maxResponseLength} onChange={(e) => setMaxResponseLength(e.target.value)} />
      </FormField>

      <h3>Actions</h3>
      <Switch
        id="requireApprovalForAllTools"
        checked={requireApprovalForAllTools}
        onChange={(e) => setRequireApprovalForAllTools(e.target.checked)}
        label="Require human approval before ANY tool runs, regardless of its own setting"
      />
      <Switch
        id="transferToHumanEnabled"
        checked={transferToHumanEnabled}
        onChange={(e) => setTransferToHumanEnabled(e.target.checked)}
        label="Allow the AI to hand off to a human"
      />

      <h3>Communication</h3>
      <FormField label="Maximum email recipients" htmlFor="maxEmailRecipients">
        <Input id="maxEmailRecipients" type="number" min={1} value={maxEmailRecipients} onChange={(e) => setMaxEmailRecipients(e.target.value)} />
      </FormField>
      <FormField label="Blocked email domains" htmlFor="blockedEmailDomains" hint="One per line, e.g. a competitor's domain.">
        <Textarea id="blockedEmailDomains" rows={2} value={blockedEmailDomains} onChange={(e) => setBlockedEmailDomains(e.target.value)} />
      </FormField>

      <h3>Business hours</h3>
      <Switch
        id="businessHoursEnabled"
        checked={businessHoursEnabled}
        onChange={(e) => setBusinessHoursEnabled(e.target.checked)}
        label="Restrict appointment booking and human hand-off to business hours"
      />
      {businessHoursEnabled && (
        <>
          <FormField label="Start time" htmlFor="businessHoursStart">
            <Input id="businessHoursStart" type="time" value={businessHoursStart} onChange={(e) => setBusinessHoursStart(e.target.value)} />
          </FormField>
          <FormField label="End time" htmlFor="businessHoursEnd">
            <Input id="businessHoursEnd" type="time" value={businessHoursEnd} onChange={(e) => setBusinessHoursEnd(e.target.value)} />
          </FormField>
          <FormField label="Timezone" htmlFor="businessHoursTimezone" hint="An IANA timezone, e.g. Asia/Kolkata or America/New_York.">
            <Input id="businessHoursTimezone" value={businessHoursTimezone} onChange={(e) => setBusinessHoursTimezone(e.target.value)} />
          </FormField>
        </>
      )}

      <div className={styles.formActions}>
        <Button type="submit" isLoading={isSaving}>
          Save guardrails
        </Button>
      </div>
    </form>
  )
}
