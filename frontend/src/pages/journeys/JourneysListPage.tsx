import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { journeysApi } from '../../api/journeys'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { Switch } from '../../components/ui/Switch'
import { JourneyIcon } from '../../components/ui/icons'
import type { JourneyResponse } from '../../types/journey'
import styles from './Journeys.module.css'

/** Section 43's Journey list -- each card communicates Trigger -> Steps -> Outcome status at a
 * glance. No visual workflow canvas (out of scope), but no longer a plain data-record table either. */
export function JourneysListPage() {
  const { organizationId } = useCurrentOrganization()
  const { data: journeys, isLoading, error, reload } = useAsync(() => journeysApi.list(organizationId!), [organizationId])

  async function toggleEnabled(journeyId: string, enabled: boolean) {
    await journeysApi.setEnabled(organizationId!, journeyId, enabled)
    await reload()
  }

  return (
    <div>
      <PageHeader
        title="Customer Journeys"
        description="Automated, cross-channel follow-up -- WhatsApp, Instagram, and Voice, only when your plan, connection, and the customer's consent all allow it."
        actions={
          <>
            <Link to={`/organizations/${organizationId}/journeys/executions`} className={styles.secondaryLink}>
              View executions
            </Link>
            <Link to={`/organizations/${organizationId}/journeys/new`}>
              <Button>New journey</Button>
            </Link>
          </>
        }
      />

      <AsyncBoundary data={journeys} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading journeys...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState
              icon={<JourneyIcon width={22} height={22} />}
              title="No journeys yet"
              description="Create one to automatically follow up with new leads across channels."
              action={
                <Link to={`/organizations/${organizationId}/journeys/new`}>
                  <Button>New journey</Button>
                </Link>
              }
            />
          ) : (
            <div className={styles.journeyGrid}>
              {items.map((journey) => (
                <JourneyCard
                  key={journey.id}
                  journey={journey}
                  organizationId={organizationId!}
                  onToggle={(enabled) => toggleEnabled(journey.id, enabled)}
                />
              ))}
            </div>
          )
        }
      </AsyncBoundary>
    </div>
  )
}

function JourneyCard({
  journey,
  organizationId,
  onToggle,
}: {
  journey: JourneyResponse
  organizationId: string
  onToggle: (enabled: boolean) => void
}) {
  return (
    <div className={styles.journeyCard} data-enabled={journey.enabled}>
      <div className={styles.journeyCardTop}>
        <Link to={`/organizations/${organizationId}/journeys/${journey.id}`} className={styles.journeyName}>
          {journey.name}
        </Link>
        <Switch
          id={`journey-enabled-${journey.id}`}
          checked={journey.enabled}
          onChange={(e) => onToggle(e.target.checked)}
          label={<span className={styles.journeySwitchLabel}>{journey.enabled ? 'Enabled' : 'Disabled'}</span>}
        />
      </div>

      <div className={styles.journeyFlow}>
        <span className={styles.journeyFlowStep} data-kind="trigger">
          {journey.triggerType.replaceAll('_', ' ')}
        </span>
        <span className={styles.journeyFlowArrow} aria-hidden="true">
          →
        </span>
        <span className={styles.journeyFlowStep} data-kind="steps">
          {journey.steps.length} {journey.steps.length === 1 ? 'step' : 'steps'}
        </span>
        <span className={styles.journeyFlowArrow} aria-hidden="true">
          →
        </span>
        <span className={styles.journeyFlowStep} data-kind="outcome">
          Outcome tracked
        </span>
      </div>
    </div>
  )
}
