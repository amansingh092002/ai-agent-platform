import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { billingApi } from '../../api/billing'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { BillingPlan, BillingResponse, BillingUsageResponse, PlanCatalogEntry, SubscriptionStatus } from '../../types/billing'
import settingsStyles from './SettingsTabs.module.css'
import styles from './BillingTab.module.css'

const STATUS_TONE: Record<SubscriptionStatus, 'neutral' | 'success' | 'warning' | 'danger'> = {
  NONE: 'neutral',
  TRIALING: 'success',
  ACTIVE: 'success',
  PAST_DUE: 'warning',
  CANCELED: 'neutral',
  INCOMPLETE: 'warning',
  UNPAID: 'danger',
}

const STATUS_LABEL: Record<SubscriptionStatus, string> = {
  NONE: 'No subscription',
  TRIALING: 'Trialing',
  ACTIVE: 'Active',
  PAST_DUE: 'Payment past due',
  CANCELED: 'Canceled',
  INCOMPLETE: 'Incomplete',
  UNPAID: 'Unpaid',
}

const PLAN_LABEL: Record<BillingPlan, string> = { FREE: 'Free', STARTER: 'Starter', PRO: 'Pro', BUSINESS: 'Business' }

function formatDate(value: string | null) {
  if (!value) return '—'
  return new Date(value).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' })
}

function formatNumber(value: number) {
  return new Intl.NumberFormat().format(value)
}

/** Every number and status shown here is rendered exactly as the backend returned it -- this component never computes an authoritative plan/usage/limit value itself (see BillingController's Javadoc). Upgrade/Manage Billing/Cancel all navigate the whole browser to a URL the backend returned from a real Stripe API call; nothing here talks to Stripe directly. */
export function BillingTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: billing, isLoading, error, reload } = useAsync(() => billingApi.getBilling(organizationId), [organizationId])
  const { data: usage, isLoading: usageLoading, error: usageError, reload: reloadUsage } = useAsync(
    () => billingApi.getUsage(organizationId),
    [organizationId],
  )
  const { data: plans, isLoading: plansLoading, error: plansError, reload: reloadPlans } = useAsync(
    () => billingApi.getPlanCatalog(organizationId),
    [organizationId],
  )
  const [searchParams, setSearchParams] = useSearchParams()
  const checkoutResult = searchParams.get('checkout')

  function dismissRedirectBanner() {
    const next = new URLSearchParams(searchParams)
    next.delete('checkout')
    setSearchParams(next, { replace: true })
  }

  function reloadAll() {
    reload()
    reloadUsage()
  }

  return (
    <Card title="Billing">
      {checkoutResult && (
        <div className={checkoutResult === 'success' ? settingsStyles.success : settingsStyles.error} style={{ marginBottom: 'var(--space-4)' }}>
          {checkoutResult === 'success' ? 'Checkout completed. Your plan will update once Stripe confirms the subscription.' : 'Checkout was canceled.'}
          <Button variant="ghost" onClick={dismissRedirectBanner} style={{ marginLeft: 'var(--space-3)' }}>
            Dismiss
          </Button>
        </div>
      )}
      <AsyncBoundary data={billing} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading billing...">
        {(currentBilling) => (
          <div className={settingsStyles.stack}>
            <CurrentPlanSection organizationId={organizationId} billing={currentBilling} canManage={canManage} onChanged={reloadAll} />
            <AsyncBoundary data={usage} isLoading={usageLoading} error={usageError} onRetry={reloadUsage} loadingLabel="Loading usage...">
              {(currentUsage) => <UsageSection usage={currentUsage} />}
            </AsyncBoundary>
            <AsyncBoundary data={plans} isLoading={plansLoading} error={plansError} onRetry={reloadPlans} loadingLabel="Loading plans...">
              {(catalog) => (
                <PlansSection
                  organizationId={organizationId}
                  catalog={catalog}
                  currentPlan={currentBilling.plan}
                  canManage={canManage}
                />
              )}
            </AsyncBoundary>
          </div>
        )}
      </AsyncBoundary>
    </Card>
  )
}

function CurrentPlanSection({
  organizationId,
  billing,
  canManage,
  onChanged,
}: {
  organizationId: string
  billing: BillingResponse
  canManage: boolean
  onChanged: () => void
}) {
  const [isWorking, setIsWorking] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  async function handleManageBilling() {
    setActionError(null)
    setIsWorking(true)
    try {
      const { portalUrl } = await billingApi.portal(organizationId)
      window.location.href = portalUrl
    } catch (err) {
      setActionError(toFriendlyError(err).message)
      setIsWorking(false)
    }
  }

  async function handleCancel() {
    setActionError(null)
    setIsWorking(true)
    try {
      await billingApi.cancel(organizationId)
      onChanged()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setIsWorking(false)
    }
  }

  const hasActiveSubscription = billing.subscriptionStatus === 'ACTIVE' || billing.subscriptionStatus === 'TRIALING' || billing.subscriptionStatus === 'PAST_DUE'

  return (
    <div className={settingsStyles.stack}>
      {actionError && <p className={settingsStyles.error}>{actionError}</p>}
      <div className={settingsStyles.readonlyRow}>
        <span className={settingsStyles.readonlyLabel}>Plan</span>
        <strong>{PLAN_LABEL[billing.plan]}</strong>
      </div>
      <div className={settingsStyles.readonlyRow}>
        <span className={settingsStyles.readonlyLabel}>Status</span>
        <Badge tone={STATUS_TONE[billing.subscriptionStatus]}>{STATUS_LABEL[billing.subscriptionStatus]}</Badge>
      </div>
      {billing.currentPeriodStart && billing.currentPeriodEnd && (
        <div className={settingsStyles.readonlyRow}>
          <span className={settingsStyles.readonlyLabel}>Period</span>
          <span>
            {formatDate(billing.currentPeriodStart)} – {formatDate(billing.currentPeriodEnd)}
          </span>
        </div>
      )}
      {billing.trialEnd && (
        <div className={settingsStyles.readonlyRow}>
          <span className={settingsStyles.readonlyLabel}>Trial ends</span>
          <span>{formatDate(billing.trialEnd)}</span>
        </div>
      )}
      {billing.cancelAtPeriodEnd && (
        <p className={settingsStyles.hint}>Your subscription will not renew -- access continues until the period above ends, then this organization moves to the Free plan.</p>
      )}

      {canManage && (
        <div className={settingsStyles.formActions}>
          {hasActiveSubscription && (
            <Button variant="secondary" onClick={handleManageBilling} isLoading={isWorking}>
              Manage Billing
            </Button>
          )}
          {hasActiveSubscription && !billing.cancelAtPeriodEnd && (
            <Button variant="danger" onClick={handleCancel} isLoading={isWorking} style={{ marginLeft: 'var(--space-3)' }}>
              Cancel at period end
            </Button>
          )}
        </div>
      )}
    </div>
  )
}

function UsageSection({ usage }: { usage: BillingUsageResponse }) {
  return (
    <div className={settingsStyles.stack}>
      <h3 className={settingsStyles.readonlyLabel} style={{ width: 'auto' }}>
        Usage since {formatDate(usage.periodStart)}
      </h3>
      <div className={styles.usageGrid}>
        <UsageCard label="AI requests" used={usage.usedRequests} limit={usage.includedRequestLimit} remaining={usage.remainingRequests} />
        <UsageCard label="Input tokens" used={usage.usedInputTokens} limit={usage.includedInputTokenLimit} remaining={usage.remainingInputTokens} />
        <UsageCard label="Output tokens" used={usage.usedOutputTokens} limit={usage.includedOutputTokenLimit} remaining={usage.remainingOutputTokens} />
      </div>
    </div>
  )
}

function UsageCard({ label, used, limit, remaining }: { label: string; used: number; limit: number; remaining: number }) {
  const percentUsed = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0
  return (
    <div className={styles.usageCard}>
      <div className={styles.usageCardLabel}>{label}</div>
      <div className={styles.usageCardValue}>{formatNumber(used)}</div>
      <div className={styles.usageCardSub}>
        of {formatNumber(limit)} included · {formatNumber(remaining)} remaining
      </div>
      <div className={styles.progressTrack}>
        <div className={styles.progressFill} style={{ width: `${percentUsed}%` }} />
      </div>
    </div>
  )
}

function PlansSection({
  organizationId,
  catalog,
  currentPlan,
  canManage,
}: {
  organizationId: string
  catalog: PlanCatalogEntry[]
  currentPlan: BillingPlan
  canManage: boolean
}) {
  const [upgradingPlan, setUpgradingPlan] = useState<BillingPlan | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  async function handleUpgrade(plan: BillingPlan) {
    setActionError(null)
    setUpgradingPlan(plan)
    try {
      const { checkoutUrl } = await billingApi.checkout(organizationId, { plan })
      window.location.href = checkoutUrl
    } catch (err) {
      setActionError(toFriendlyError(err).message)
      setUpgradingPlan(null)
    }
  }

  return (
    <div className={settingsStyles.stack}>
      <h3 className={settingsStyles.readonlyLabel} style={{ width: 'auto' }}>
        Plans
      </h3>
      {actionError && <p className={settingsStyles.error}>{actionError}</p>}
      <div className={styles.planGrid}>
        {catalog.map((entry) => (
          <div key={entry.plan} className={[styles.planCard, entry.plan === currentPlan ? styles.planCardCurrent : ''].join(' ')}>
            <div className={styles.planName}>{PLAN_LABEL[entry.plan]}</div>
            <ul className={styles.planLimits}>
              <li>{formatNumber(entry.monthlyRequestLimit)} AI requests / month</li>
              <li>{formatNumber(entry.monthlyInputTokenLimit + entry.monthlyOutputTokenLimit)} tokens / month</li>
              <li>Up to {entry.maxAgents} agent(s)</li>
              <li>Up to {entry.maxKnowledgeBases} knowledge base(s)</li>
              <li>Up to {entry.maxTeamMembers} team member(s)</li>
            </ul>
            <ul className={styles.planCapabilities}>
              <Capability label="Google Calendar" enabled={entry.calendarEnabled} />
              <Capability label="CRM (HubSpot)" enabled={entry.crmEnabled} />
              <Capability label="Email tool" enabled={entry.emailEnabled} />
              <Capability label="Memory" enabled={entry.memoryEnabled} />
              <Capability label="Embeddable widget" enabled={entry.widgetEnabled} />
            </ul>
            {canManage && entry.plan !== 'FREE' && (
              <Button
                variant={entry.plan === currentPlan ? 'secondary' : 'primary'}
                disabled={entry.plan === currentPlan}
                isLoading={upgradingPlan === entry.plan}
                onClick={() => handleUpgrade(entry.plan)}
              >
                {entry.plan === currentPlan ? 'Current plan' : 'Upgrade'}
              </Button>
            )}
          </div>
        ))}
      </div>
    </div>
  )
}

function Capability({ label, enabled }: { label: string; enabled: boolean }) {
  return <li className={enabled ? styles.capabilityEnabled : styles.capabilityDisabled}>{label}</li>
}
