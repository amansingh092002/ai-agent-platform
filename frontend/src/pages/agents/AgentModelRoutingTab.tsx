import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { modelRoutingApi } from '../../api/modelRouting'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { FormField } from '../../components/ui/FormField'
import { Select } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import type { ModelRoutingConfigResponse, ModelRoutingMode, ModelTier } from '../../types/modelRouting'
import styles from '../organizations/SettingsTabs.module.css'

const TIERS: { value: ModelTier; label: string }[] = [
  { value: 'FAST', label: 'Fast (lowest cost, quickest replies)' },
  { value: 'BALANCED', label: 'Balanced' },
  { value: 'PREMIUM', label: 'Premium (highest quality, highest cost)' },
]

/**
 * Fixed mode (the default) keeps this agent on exactly the model configured in the
 * Configuration tab -- zero behavior change. Automatic mode lets the platform pick a model per
 * turn based on request complexity, tools offered, and the organization's plan, always within
 * the optional preferred/maximum tier bounds set here. Never exposes the router's internal
 * scoring -- just the two knobs a customer can actually act on.
 */
export function AgentModelRoutingTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { data: config, isLoading, error, reload } = useAsync(
    () => modelRoutingApi.getConfig(organizationId, agentId),
    [organizationId, agentId],
  )

  return (
    <Card title="Model routing" actions={<span className={styles.hint}>Optimize cost and latency automatically</span>}>
      <AsyncBoundary data={config} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading model routing...">
        {(currentConfig) => (
          <AgentModelRoutingForm organizationId={organizationId} agentId={agentId} config={currentConfig} onSaved={reload} />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function AgentModelRoutingForm({
  organizationId,
  agentId,
  config,
  onSaved,
}: {
  organizationId: string
  agentId: string
  config: ModelRoutingConfigResponse
  onSaved: () => void
}) {
  const [mode, setMode] = useState<ModelRoutingMode>(config.modelRoutingMode)
  const [preferredTier, setPreferredTier] = useState<ModelTier | ''>(config.preferredModelTier ?? '')
  const [maxTier, setMaxTier] = useState<ModelTier | ''>(config.maxModelTier ?? '')
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  useEffect(() => {
    setMode(config.modelRoutingMode)
    setPreferredTier(config.preferredModelTier ?? '')
    setMaxTier(config.maxModelTier ?? '')
  }, [config])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await modelRoutingApi.updateConfig(organizationId, agentId, {
        modelRoutingMode: mode,
        preferredModelTier: mode === 'AUTO' && preferredTier !== '' ? preferredTier : null,
        maxModelTier: mode === 'AUTO' && maxTier !== '' ? maxTier : null,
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
      {saveSuccess && <p className={styles.success}>Model routing saved.</p>}

      <FormField label="Mode" htmlFor="modelRoutingMode" hint="Fixed always uses the model set in Configuration. Automatic picks a model per request.">
        <Select id="modelRoutingMode" value={mode} onChange={(e) => setMode(e.target.value as ModelRoutingMode)}>
          <option value="FIXED">Fixed</option>
          <option value="AUTO">Automatic</option>
        </Select>
      </FormField>

      {mode === 'AUTO' && (
        <>
          <FormField
            label="Preferred tier"
            htmlFor="preferredModelTier"
            hint="A floor -- the router never picks below this, even for a simple request."
          >
            <Select id="preferredModelTier" value={preferredTier} onChange={(e) => setPreferredTier(e.target.value as ModelTier | '')}>
              <option value="">No preference (let the router decide)</option>
              {TIERS.map((tier) => (
                <option key={tier.value} value={tier.value}>
                  {tier.label}
                </option>
              ))}
            </Select>
          </FormField>
          <FormField
            label="Maximum tier"
            htmlFor="maxModelTier"
            hint="A ceiling -- the router never exceeds this, even for a complex request. Your plan may lower this further."
          >
            <Select id="maxModelTier" value={maxTier} onChange={(e) => setMaxTier(e.target.value as ModelTier | '')}>
              <option value="">No limit (subject to your plan)</option>
              {TIERS.map((tier) => (
                <option key={tier.value} value={tier.value}>
                  {tier.label}
                </option>
              ))}
            </Select>
          </FormField>
        </>
      )}

      <div className={styles.formActions}>
        <Button type="submit" isLoading={isSaving}>
          Save model routing
        </Button>
      </div>
    </form>
  )
}
