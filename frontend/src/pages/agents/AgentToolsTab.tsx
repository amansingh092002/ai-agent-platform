import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { toolsApi } from '../../api/tools'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { Modal } from '../../components/ui/Modal'
import { FormField } from '../../components/ui/FormField'
import { toFriendlyError } from '../../utils/errors'
import type { AvailableToolResponse, ToolExecutionPolicy, ToolRiskLevel } from '../../types/tool'
import styles from './AgentToolsTab.module.css'

const RISK_TONE: Record<ToolRiskLevel, 'info' | 'success' | 'warning'> = {
  READ_ONLY: 'info',
  LOW_RISK: 'success',
  HIGH_RISK: 'warning',
}

const POLICY_LABEL: Record<ToolExecutionPolicy, string> = {
  AUTO_EXECUTE: 'Auto-execute',
  REQUIRE_APPROVAL: 'Require approval',
  DENY: 'Deny',
}

const WORKING_DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']

interface AvailabilityConfig {
  timezone: string
  businessStartHour: number
  businessEndHour: number
  slotDurationMinutes: number
  workingDays: string[]
}

const DEFAULT_AVAILABILITY_CONFIG: AvailabilityConfig = {
  timezone: 'UTC',
  businessStartHour: 9,
  businessEndHour: 17,
  slotDurationMinutes: 30,
  workingDays: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY'],
}

/** Lets an agent explicitly enable/disable/configure platform tools -- see AgentToolController. Every tool starts disabled; the model only ever receives tools enabled here. */
export function AgentToolsTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const {
    data: tools,
    isLoading,
    error,
    reload,
  } = useAsync(() => toolsApi.listAvailable(organizationId, agentId), [organizationId, agentId])

  const [pendingToolName, setPendingToolName] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [configuringTool, setConfiguringTool] = useState<AvailableToolResponse | null>(null)

  async function handleToggle(tool: AvailableToolResponse) {
    setActionError(null)
    setPendingToolName(tool.toolName)
    try {
      await toolsApi.patch(organizationId, agentId, tool.toolName, { enabled: !tool.enabled })
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setPendingToolName(null)
    }
  }

  async function handlePolicyChange(tool: AvailableToolResponse, policy: ToolExecutionPolicy) {
    setActionError(null)
    setPendingToolName(tool.toolName)
    try {
      await toolsApi.patch(organizationId, agentId, tool.toolName, { policy })
      await reload()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setPendingToolName(null)
    }
  }

  return (
    <Card title={isClient ? 'Actions' : 'Tools'}>
      <p className={styles.hint}>
        {isClient
          ? 'Actions your AI Employee can take. An action must be turned on to be used.'
          : "Only tools enabled here are ever offered to this agent's model. A tool must be explicitly enabled to be used -- no agent automatically receives every available tool."}
      </p>
      {actionError && <p className={styles.error}>{actionError}</p>}

      <AsyncBoundary data={tools} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading tools...">
        {(availableTools) => (
          <ul className={styles.list}>
            {availableTools.map((tool) => (
              <li key={tool.toolName} className={styles.item}>
                <div className={styles.itemMain}>
                  <div className={styles.itemHeader}>
                    <span className={styles.name}>{tool.displayName}</span>
                    <Badge tone="neutral">{tool.category}</Badge>
                    <Badge tone={RISK_TONE[tool.riskLevel]}>{tool.riskLevel.replace('_', ' ')}</Badge>
                    <Badge tone={tool.enabled ? 'success' : 'neutral'}>{tool.enabled ? 'ON' : 'OFF'}</Badge>
                  </div>
                  <p className={styles.description}>{tool.description}</p>
                </div>
                <div className={styles.itemActions}>
                  <label className={styles.policyLabel}>
                    Policy
                    <select
                      aria-label={`${tool.displayName} policy`}
                      value={tool.effectivePolicy}
                      disabled={pendingToolName === tool.toolName}
                      onChange={(e) => handlePolicyChange(tool, e.target.value as ToolExecutionPolicy)}
                    >
                      {(Object.keys(POLICY_LABEL) as ToolExecutionPolicy[]).map((policy) => (
                        <option key={policy} value={policy}>
                          {POLICY_LABEL[policy]}
                        </option>
                      ))}
                    </select>
                  </label>
                  {tool.requiresConfiguration && (!isClient || tool.toolName === 'check_availability') && (
                    <Button variant="secondary" onClick={() => setConfiguringTool(tool)}>
                      Configure
                    </Button>
                  )}
                  <Button
                    variant={tool.enabled ? 'danger' : 'primary'}
                    isLoading={pendingToolName === tool.toolName}
                    onClick={() => handleToggle(tool)}
                  >
                    {tool.enabled ? 'Disable' : 'Enable'}
                  </Button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </AsyncBoundary>

      {configuringTool && (
        <ToolConfigurationModal
          organizationId={organizationId}
          agentId={agentId}
          tool={configuringTool}
          onClose={() => setConfiguringTool(null)}
          onSaved={() => {
            setConfiguringTool(null)
            reload()
          }}
        />
      )}
    </Card>
  )
}

function parseAvailabilityConfig(configurationJson: string | null): AvailabilityConfig {
  if (!configurationJson) {
    return DEFAULT_AVAILABILITY_CONFIG
  }
  try {
    const parsed = JSON.parse(configurationJson)
    return {
      timezone: typeof parsed.timezone === 'string' ? parsed.timezone : DEFAULT_AVAILABILITY_CONFIG.timezone,
      businessStartHour: typeof parsed.businessStartHour === 'number' ? parsed.businessStartHour : DEFAULT_AVAILABILITY_CONFIG.businessStartHour,
      businessEndHour: typeof parsed.businessEndHour === 'number' ? parsed.businessEndHour : DEFAULT_AVAILABILITY_CONFIG.businessEndHour,
      slotDurationMinutes:
        typeof parsed.slotDurationMinutes === 'number' ? parsed.slotDurationMinutes : DEFAULT_AVAILABILITY_CONFIG.slotDurationMinutes,
      workingDays: Array.isArray(parsed.workingDays) ? parsed.workingDays : DEFAULT_AVAILABILITY_CONFIG.workingDays,
    }
  } catch {
    return DEFAULT_AVAILABILITY_CONFIG
  }
}

/** Only `check_availability` has a known, purpose-built configuration form; any future configurable tool falls back to a raw JSON field until it gets one of its own -- keeps this simple rather than building a generic JSON-schema form renderer. */
function ToolConfigurationModal({
  organizationId,
  agentId,
  tool,
  onClose,
  onSaved,
}: {
  organizationId: string
  agentId: string
  tool: AvailableToolResponse
  onClose: () => void
  onSaved: () => void
}) {
  const isAvailabilityTool = tool.toolName === 'check_availability'
  const [availabilityConfig, setAvailabilityConfig] = useState<AvailabilityConfig>(() => parseAvailabilityConfig(tool.configurationJson))
  const [rawJson, setRawJson] = useState(tool.configurationJson ?? '{}')
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)

  function toggleWorkingDay(day: string) {
    setAvailabilityConfig((current) => ({
      ...current,
      workingDays: current.workingDays.includes(day) ? current.workingDays.filter((d) => d !== day) : [...current.workingDays, day],
    }))
  }

  async function handleSave() {
    setSaveError(null)
    setIsSaving(true)
    try {
      const configurationJson = isAvailabilityTool ? JSON.stringify(availabilityConfig) : rawJson
      await toolsApi.patch(organizationId, agentId, tool.toolName, { configurationJson })
      onSaved()
    } catch (err) {
      setSaveError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <Modal title={`Configure ${tool.displayName}`} onClose={onClose}>
      {saveError && <p className={styles.error}>{saveError}</p>}

      {isAvailabilityTool ? (
        <div>
          <div className={styles.formGrid}>
            <FormField label="Timezone" htmlFor="tz">
              <input
                id="tz"
                type="text"
                value={availabilityConfig.timezone}
                onChange={(e) => setAvailabilityConfig((c) => ({ ...c, timezone: e.target.value }))}
              />
            </FormField>
            <FormField label="Slot duration (minutes)" htmlFor="duration">
              <input
                id="duration"
                type="number"
                min={5}
                max={480}
                value={availabilityConfig.slotDurationMinutes}
                onChange={(e) => setAvailabilityConfig((c) => ({ ...c, slotDurationMinutes: Number(e.target.value) }))}
              />
            </FormField>
            <FormField label="Business start hour" htmlFor="start">
              <input
                id="start"
                type="number"
                min={0}
                max={23}
                value={availabilityConfig.businessStartHour}
                onChange={(e) => setAvailabilityConfig((c) => ({ ...c, businessStartHour: Number(e.target.value) }))}
              />
            </FormField>
            <FormField label="Business end hour" htmlFor="end">
              <input
                id="end"
                type="number"
                min={1}
                max={24}
                value={availabilityConfig.businessEndHour}
                onChange={(e) => setAvailabilityConfig((c) => ({ ...c, businessEndHour: Number(e.target.value) }))}
              />
            </FormField>
          </div>
          <FormField label="Working days" htmlFor="workingDays">
            <div id="workingDays" className={styles.checkboxRow}>
              {WORKING_DAYS.map((day) => (
                <label key={day} className={styles.checkboxLabel}>
                  <input
                    type="checkbox"
                    checked={availabilityConfig.workingDays.includes(day)}
                    onChange={() => toggleWorkingDay(day)}
                  />
                  {day.slice(0, 3)}
                </label>
              ))}
            </div>
          </FormField>
        </div>
      ) : (
        <FormField label="Configuration (JSON)" htmlFor="rawJson" hint="Advanced: raw configuration JSON for this tool.">
          <textarea id="rawJson" rows={6} value={rawJson} onChange={(e) => setRawJson(e.target.value)} />
        </FormField>
      )}

      <div className={styles.modalActions}>
        <Button variant="secondary" onClick={onClose} disabled={isSaving}>
          Cancel
        </Button>
        <Button onClick={handleSave} isLoading={isSaving}>
          Save configuration
        </Button>
      </div>
    </Modal>
  )
}
