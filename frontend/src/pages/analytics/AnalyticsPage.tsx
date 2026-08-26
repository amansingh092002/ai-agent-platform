import { useMemo, useState, type FormEvent } from 'react'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { analyticsApi } from '../../api/analytics'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { FormField } from '../../components/ui/FormField'
import { Select, Input } from '../../components/ui/Input'
import { StatCard } from '../../components/ui/StatCard'
import { formatCurrency, formatNumber, formatRate } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import type { OutcomeValueConfigResponse } from '../../types/analytics'
import usageStyles from '../UsagePage.module.css'
import statGridStyles from '../DashboardOverviewPage.module.css'
import styles from './AnalyticsPage.module.css'

const RANGE_PRESETS = [
  { key: 'today', label: 'Today', days: 1 },
  { key: '7d', label: '7 days', days: 7 },
  { key: '30d', label: '30 days', days: 30 },
] as const

function presetRange(days: number) {
  const to = new Date()
  const from = new Date(to.getTime() - days * 24 * 60 * 60 * 1000)
  return { from: from.toISOString(), to: to.toISOString() }
}

/**
 * "How much business value did my AI agent create?" -- connects the existing conversations/
 * leads/appointments/calls/cost data this platform already tracks into one industry-neutral
 * outcome view. Aggregates only; every rate/cost shows "--" (never a fabricated 0 or divide-by-
 * zero) when its underlying data is unavailable -- see the backend's own identical rule.
 */
export function AnalyticsPage() {
  const { organizationId } = useCurrentOrganization()
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])

  const [agentId, setAgentId] = useState('')
  const [channel, setChannel] = useState('')
  const [rangePreset, setRangePreset] = useState<string>('30d')
  const [customFrom, setCustomFrom] = useState('')
  const [customTo, setCustomTo] = useState('')

  const range = useMemo(() => {
    if (rangePreset === 'custom') {
      return {
        from: customFrom ? new Date(customFrom).toISOString() : undefined,
        to: customTo ? new Date(customTo).toISOString() : undefined,
      }
    }
    const preset = RANGE_PRESETS.find((p) => p.key === rangePreset)
    return preset ? presetRange(preset.days) : {}
  }, [rangePreset, customFrom, customTo])

  const filters = { agentId: agentId || undefined, channel: channel || undefined, from: range.from, to: range.to }

  const { data: summary, isLoading, error, reload } = useAsync(
    () => analyticsApi.getSummary(organizationId!, filters),
    [organizationId, agentId, channel, range.from, range.to],
  )
  const { data: funnel } = useAsync(() => analyticsApi.getFunnel(organizationId!, filters), [organizationId, agentId, channel, range.from, range.to])
  const { data: channels } = useAsync(
    () => analyticsApi.getChannels(organizationId!, { agentId: agentId || undefined, from: range.from, to: range.to }),
    [organizationId, agentId, range.from, range.to],
  )
  const { data: agentBreakdown } = useAsync(
    () => analyticsApi.getAgents(organizationId!, { channel: channel || undefined, from: range.from, to: range.to }),
    [organizationId, channel, range.from, range.to],
  )
  const { data: valueConfig, reload: reloadValueConfig } = useAsync(
    () => analyticsApi.getValueConfig(organizationId!),
    [organizationId],
  )

  return (
    <div>
      <PageHeader title="Outcome Analytics" description="How much business value did my AI agent create?" />

      <Card className={usageStyles.filters}>
        <div className={usageStyles.filterRow}>
          <div className={styles.rangeButtons}>
            {RANGE_PRESETS.map((preset) => (
              <Button
                key={preset.key}
                type="button"
                variant={rangePreset === preset.key ? 'primary' : 'secondary'}
                onClick={() => setRangePreset(preset.key)}
              >
                {preset.label}
              </Button>
            ))}
            <Button type="button" variant={rangePreset === 'custom' ? 'primary' : 'secondary'} onClick={() => setRangePreset('custom')}>
              Custom
            </Button>
          </div>
          {rangePreset === 'custom' && (
            <>
              <Input type="date" value={customFrom} onChange={(e) => setCustomFrom(e.target.value)} aria-label="From date" />
              <Input type="date" value={customTo} onChange={(e) => setCustomTo(e.target.value)} aria-label="To date" />
            </>
          )}
          <Select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
            <option value="">All agents</option>
            {agents?.map((agent) => (
              <option key={agent.id} value={agent.id}>
                {agent.name}
              </option>
            ))}
          </Select>
          <Select value={channel} onChange={(e) => setChannel(e.target.value)}>
            <option value="">All channels</option>
            <option value="WEB">Website</option>
            <option value="WHATSAPP">WhatsApp</option>
            <option value="VOICE">Voice</option>
          </Select>
        </div>
      </Card>

      <AsyncBoundary data={summary} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading outcome analytics...">
        {(currentSummary) => (
          <div className={usageStyles.stack}>
            <div className={statGridStyles.statGrid}>
              <StatCard label="Conversations" value={formatNumber(currentSummary.totalConversations)} />
              <StatCard label="Qualified Leads" value={formatNumber(currentSummary.qualifiedLeads)} sublabel={`${formatNumber(currentSummary.leadsCreated)} leads created`} />
              <StatCard label="Appointments Booked" value={formatNumber(currentSummary.appointmentsBooked)} sublabel={`${formatNumber(currentSummary.appointmentsCompleted)} completed`} />
              <StatCard label="Human Handoffs" value={formatNumber(currentSummary.humanHandoffs)} />
              <StatCard label="AI-handled" value={currentSummary.aiHandledPercentage === null ? '--' : `${Math.round(currentSummary.aiHandledPercentage)}%`} />
              <StatCard label="Lead conversion rate" value={formatRate(currentSummary.leadConversionRate)} />
              <StatCard label="Appointment conversion rate" value={formatRate(currentSummary.appointmentConversionRate)} />
              <StatCard
                label="Avg. response latency"
                value={currentSummary.averageResponseLatencyMs === null ? '--' : `${Math.round(currentSummary.averageResponseLatencyMs)}ms`}
              />
            </div>

            <Card title="AI Cost">
              <div className={statGridStyles.statGrid}>
                <StatCard label="AI Cost" value={formatCurrency(currentSummary.aiCostUsd)} sublabel={currentSummary.costEstimated ? undefined : 'Not yet available'} />
                <StatCard label="Cost / Qualified Lead" value={formatCurrency(currentSummary.costPerQualifiedLead)} />
                <StatCard label="Cost / Appointment" value={formatCurrency(currentSummary.costPerAppointment)} />
                <StatCard
                  label="Estimated Business Value"
                  value={formatCurrency(currentSummary.estimatedBusinessValue, currentSummary.currency)}
                  sublabel={currentSummary.estimatedBusinessValueLabel ?? 'Configure below to enable'}
                />
              </div>
            </Card>

            <Card title="Funnel">
              <div className={styles.funnel}>
                <FunnelStep label="Conversations" value={funnel?.conversations ?? currentSummary.totalConversations} />
                <div className={styles.funnelArrow}>↓</div>
                <FunnelStep label="Leads" value={funnel?.leadsCreated ?? currentSummary.leadsCreated} />
                <div className={styles.funnelArrow}>↓</div>
                <FunnelStep label="Qualified" value={funnel?.qualifiedLeads ?? currentSummary.qualifiedLeads} />
                <div className={styles.funnelArrow}>↓</div>
                <FunnelStep label="Appointments" value={funnel?.appointmentsBooked ?? currentSummary.appointmentsBooked} />
                <div className={styles.funnelArrow}>↓</div>
                <FunnelStep label="Completed" value={funnel?.appointmentsCompleted ?? currentSummary.appointmentsCompleted} />
              </div>
            </Card>

            <div className={usageStyles.breakdownGrid}>
              <Card title="Channel Performance">
                {!channels || channels.length === 0 ? (
                  <p className={usageStyles.emptyText}>No channel activity in this range.</p>
                ) : (
                  <table className={usageStyles.breakdownTable}>
                    <thead>
                      <tr>
                        <th>Channel</th>
                        <th>Conversations</th>
                        <th>Leads</th>
                        <th>Qualified</th>
                        <th>Appointments</th>
                        <th>Handoffs</th>
                      </tr>
                    </thead>
                    <tbody>
                      {channels.map((row) => (
                        <tr key={row.channel}>
                          <td>{row.channel}</td>
                          <td>{formatNumber(row.conversations)}</td>
                          <td>{formatNumber(row.leadsCreated)}</td>
                          <td>{formatNumber(row.qualifiedLeads)}</td>
                          <td>{formatNumber(row.appointmentsBooked)}</td>
                          <td>{formatNumber(row.humanHandoffs)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </Card>

              <Card title="Agent Performance">
                {!agentBreakdown || agentBreakdown.length === 0 ? (
                  <p className={usageStyles.emptyText}>No agent activity in this range.</p>
                ) : (
                  <table className={usageStyles.breakdownTable}>
                    <thead>
                      <tr>
                        <th>Agent ID</th>
                        <th>Conversations</th>
                        <th>Qualified</th>
                        <th>Appointments</th>
                        <th>AI-handled</th>
                        <th>Cost</th>
                      </tr>
                    </thead>
                    <tbody>
                      {agentBreakdown.map((row) => (
                        <tr key={row.agentId}>
                          <td className={usageStyles.idCell}>{row.agentId}</td>
                          <td>{formatNumber(row.conversations)}</td>
                          <td>{formatNumber(row.qualifiedLeads)}</td>
                          <td>{formatNumber(row.appointmentsBooked)}</td>
                          <td>{row.aiHandledPercentage === null ? '--' : `${Math.round(row.aiHandledPercentage)}%`}</td>
                          <td>{formatCurrency(row.aiCostUsd)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </Card>
            </div>

            {valueConfig && (
              <ValueConfigCard organizationId={organizationId!} config={valueConfig} onSaved={reloadValueConfig} />
            )}
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}

function FunnelStep({ label, value }: { label: string; value: number }) {
  return (
    <div className={styles.funnelStep}>
      <span className={styles.funnelLabel}>{label}</span>
      <span className={styles.funnelValue}>{formatNumber(value)}</span>
    </div>
  )
}

function ValueConfigCard({
  organizationId,
  config,
  onSaved,
}: {
  organizationId: string
  config: OutcomeValueConfigResponse
  onSaved: () => void
}) {
  const [currency, setCurrency] = useState(config.currency)
  const [perLead, setPerLead] = useState(config.estimatedValuePerLead ?? '')
  const [perAppointment, setPerAppointment] = useState(config.estimatedValuePerAppointment ?? '')
  const [perConversion, setPerConversion] = useState(config.estimatedValuePerConversion ?? '')
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await analyticsApi.updateValueConfig(organizationId, {
        currency,
        estimatedValuePerLead: perLead === '' ? null : Number(perLead),
        estimatedValuePerAppointment: perAppointment === '' ? null : Number(perAppointment),
        estimatedValuePerConversion: perConversion === '' ? null : Number(perConversion),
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
    <Card title="Business value (optional)" actions={<span className={styles.valueLabel}>Estimated value influenced -- never actual revenue</span>}>
      <form onSubmit={handleSubmit}>
        {saveError && <p style={{ color: 'var(--color-danger)' }}>{saveError}</p>}
        {saveSuccess && <p style={{ color: 'var(--color-success)' }}>Saved.</p>}
        <div className={styles.formRow}>
          <FormField label="Currency" htmlFor="valueCurrency">
            <Input id="valueCurrency" value={currency} onChange={(e) => setCurrency(e.target.value.toUpperCase())} maxLength={10} />
          </FormField>
          <FormField label="Estimated value per lead" htmlFor="valuePerLead" hint="Leave blank to exclude from the estimate.">
            <Input id="valuePerLead" type="number" min={0} step="0.01" value={perLead} onChange={(e) => setPerLead(e.target.value)} />
          </FormField>
          <FormField label="Estimated value per appointment" htmlFor="valuePerAppointment" hint="Leave blank to exclude.">
            <Input id="valuePerAppointment" type="number" min={0} step="0.01" value={perAppointment} onChange={(e) => setPerAppointment(e.target.value)} />
          </FormField>
          <FormField label="Estimated value per conversion" htmlFor="valuePerConversion" hint="Applied to completed appointments.">
            <Input id="valuePerConversion" type="number" min={0} step="0.01" value={perConversion} onChange={(e) => setPerConversion(e.target.value)} />
          </FormField>
          <Button type="submit" isLoading={isSaving}>
            Save
          </Button>
        </div>
      </form>
    </Card>
  )
}
