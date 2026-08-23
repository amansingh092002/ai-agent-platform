import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { quotaApi } from '../../api/quota'
import { dashboardApi } from '../../api/dashboard'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { ProgressBar } from '../../components/ui/ProgressBar'
import { toFriendlyError } from '../../utils/errors'
import { formatNumber, formatPercent } from '../../utils/formatters'
import styles from './SettingsTabs.module.css'

export function QuotaSettingsTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: quota, isLoading, error, reload } = useAsync(() => quotaApi.get(organizationId), [organizationId])
  const { data: overview } = useAsync(() => dashboardApi.overview(organizationId), [organizationId])

  return (
    <Card title="Usage quota">
      <AsyncBoundary data={quota} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading quota...">
        {(currentQuota) => (
          <QuotaContent
            organizationId={organizationId}
            quota={currentQuota}
            canManage={canManage}
            currentMonthRequestUsage={overview?.currentMonthRequestUsage}
            currentMonthTokenUsage={overview?.currentMonthTokenUsage}
            onSaved={reload}
          />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function QuotaContent({
  organizationId,
  quota,
  canManage,
  currentMonthRequestUsage,
  currentMonthTokenUsage,
  onSaved,
}: {
  organizationId: string
  quota: import('../../types/quota').QuotaResponse
  canManage: boolean
  currentMonthRequestUsage?: number
  currentMonthTokenUsage?: number
  onSaved: () => void
}) {
  const [enabled, setEnabled] = useState(quota.enabled)
  const [monthlyTokenLimit, setMonthlyTokenLimit] = useState(quota.monthlyTokenLimit?.toString() ?? '')
  const [monthlyRequestLimit, setMonthlyRequestLimit] = useState(quota.monthlyRequestLimit?.toString() ?? '')
  const [dailyRequestLimit, setDailyRequestLimit] = useState(quota.dailyRequestLimit?.toString() ?? '')
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState(false)

  useEffect(() => {
    setEnabled(quota.enabled)
    setMonthlyTokenLimit(quota.monthlyTokenLimit?.toString() ?? '')
    setMonthlyRequestLimit(quota.monthlyRequestLimit?.toString() ?? '')
    setDailyRequestLimit(quota.dailyRequestLimit?.toString() ?? '')
  }, [quota])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaveError(null)
    setSaveSuccess(false)
    setIsSaving(true)
    try {
      await quotaApi.update(organizationId, {
        enabled,
        monthlyTokenLimit: Number(monthlyTokenLimit),
        monthlyRequestLimit: Number(monthlyRequestLimit),
        dailyRequestLimit: dailyRequestLimit === '' ? null : Number(dailyRequestLimit),
      })
      setSaveSuccess(true)
      onSaved()
    } catch (error) {
      setSaveError(toFriendlyError(error).message)
    } finally {
      setIsSaving(false)
    }
  }

  const requestPercent =
    quota.configured && quota.monthlyRequestLimit != null && currentMonthRequestUsage !== undefined
      ? formatPercent(currentMonthRequestUsage, quota.monthlyRequestLimit)
      : undefined
  const tokenPercent =
    quota.configured && quota.monthlyTokenLimit != null && currentMonthTokenUsage !== undefined
      ? formatPercent(currentMonthTokenUsage, quota.monthlyTokenLimit)
      : undefined

  return (
    <div className={styles.stack}>
      {quota.configured ? (
        <div>
          <div className={styles.quotaGrid}>
            <div className={styles.quotaStat}>
              <p className={styles.quotaStatLabel}>Status</p>
              <p className={styles.quotaStatValue}>
                <Badge tone={quota.enabled ? 'success' : 'neutral'}>{quota.enabled ? 'Enabled' : 'Disabled'}</Badge>
              </p>
            </div>
            <div className={styles.quotaStat}>
              <p className={styles.quotaStatLabel}>Monthly requests</p>
              <p className={styles.quotaStatValue}>
                {currentMonthRequestUsage !== undefined ? formatNumber(currentMonthRequestUsage) : '--'} /{' '}
                {formatNumber(quota.monthlyRequestLimit ?? 0)}
              </p>
              {requestPercent !== undefined && <ProgressBar percent={requestPercent} />}
            </div>
            <div className={styles.quotaStat}>
              <p className={styles.quotaStatLabel}>Monthly tokens</p>
              <p className={styles.quotaStatValue}>
                {currentMonthTokenUsage !== undefined ? formatNumber(currentMonthTokenUsage) : '--'} /{' '}
                {formatNumber(quota.monthlyTokenLimit ?? 0)}
              </p>
              {tokenPercent !== undefined && <ProgressBar percent={tokenPercent} />}
            </div>
            <div className={styles.quotaStat}>
              <p className={styles.quotaStatLabel}>Daily request limit</p>
              <p className={styles.quotaStatValue}>
                {quota.dailyRequestLimit != null ? formatNumber(quota.dailyRequestLimit) : 'Not set'}
              </p>
            </div>
          </div>
        </div>
      ) : (
        <p className={styles.hint} style={{ marginBottom: 'var(--space-4)' }}>
          No quota configured yet -- this organization's LLM requests are currently rejected until a quota is set.
        </p>
      )}

      {canManage ? (
        <form onSubmit={handleSubmit} className={styles.form}>
          {saveError && <p className={styles.error}>{saveError}</p>}
          {saveSuccess && <p className={styles.success}>Quota saved.</p>}

          <label className={styles.checkboxRow}>
            <input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />
            Enabled
          </label>

          <FormField label="Monthly token limit" htmlFor="monthlyTokenLimit">
            <Input
              id="monthlyTokenLimit"
              type="number"
              min={0}
              required
              value={monthlyTokenLimit}
              onChange={(e) => setMonthlyTokenLimit(e.target.value)}
            />
          </FormField>

          <FormField label="Monthly request limit" htmlFor="monthlyRequestLimit">
            <Input
              id="monthlyRequestLimit"
              type="number"
              min={0}
              required
              value={monthlyRequestLimit}
              onChange={(e) => setMonthlyRequestLimit(e.target.value)}
            />
          </FormField>

          <FormField label="Daily request limit" htmlFor="dailyRequestLimit" hint="Optional -- leave blank for no daily cap.">
            <Input
              id="dailyRequestLimit"
              type="number"
              min={0}
              value={dailyRequestLimit}
              onChange={(e) => setDailyRequestLimit(e.target.value)}
            />
          </FormField>

          <div className={styles.formActions}>
            <Button type="submit" isLoading={isSaving}>
              {quota.configured ? 'Save quota' : 'Set up quota'}
            </Button>
          </div>
        </form>
      ) : (
        <p className={styles.hint}>Only owners and admins can modify quota configuration.</p>
      )}
    </div>
  )
}
