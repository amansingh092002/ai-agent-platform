import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { customersApi } from '../../api/customers'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Badge } from '../../components/ui/Badge'
import { StatusIndicator } from '../../components/ui/StatusIndicator'
import { Breadcrumb } from '../../components/ui/Breadcrumb'
import { ConversationIcon, CustomerIcon, JourneyIcon, CalendarIcon } from '../../components/ui/icons'
import { formatDate } from '../../utils/formatters'
import type { CustomerActivityType } from '../../types/customer'
import styles from './CustomerProfilePage.module.css'

const TIMELINE_PAGE_SIZE = 20

const ACTIVITY_ICON: Record<CustomerActivityType, typeof ConversationIcon> = {
  CONVERSATION: ConversationIcon,
  LEAD: CustomerIcon,
  APPOINTMENT: CalendarIcon,
  JOURNEY_EXECUTION: JourneyIcon,
}

const ACTIVITY_LABEL: Record<CustomerActivityType, string> = {
  CONVERSATION: 'Conversation',
  LEAD: 'Lead',
  APPOINTMENT: 'Appointment',
  JOURNEY_EXECUTION: 'Journey',
}

/** Section 47: Lead, Channels, Journey, Outcomes, unified Timeline -- aggregated, never a raw conversation dump. */
export function CustomerProfilePage() {
  const { organizationId } = useCurrentOrganization()
  const { customerId } = useParams<{ customerId: string }>()
  const { data: profile, isLoading, error, reload } = useAsync(
    () => customersApi.getProfile(organizationId!, customerId!),
    [organizationId, customerId],
  )
  const [timelinePage, setTimelinePage] = useState(0)
  const { data: timeline } = useAsync(
    () => customersApi.getTimeline(organizationId!, customerId!, timelinePage, TIMELINE_PAGE_SIZE),
    [organizationId, customerId, timelinePage],
  )

  return (
    <div>
      <div className={styles.breadcrumbRow}>
        <Breadcrumb items={[{ label: 'Customers', to: `/organizations/${organizationId}/customers` }, { label: profile?.displayName ?? 'Customer' }]} />
      </div>
      <PageHeader title="Customer 360" description="Everything this platform safely knows about one customer, aggregated from existing records." />

      <AsyncBoundary data={profile} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading customer...">
        {(customer) => {
          const initial = (customer.displayName ?? 'C').trim().charAt(0).toUpperCase()
          const primaryLead = customer.leads[0]

          return (
            <div className={styles.stack}>
              <section className={styles.hero}>
                <span className={styles.avatar} aria-hidden="true">
                  {initial}
                </span>
                <div className={styles.heroBody}>
                  <h2 className={styles.heroName}>{customer.displayName ?? 'Customer'}</h2>
                  <p className={styles.heroMeta}>Customer since {formatDate(customer.createdAt)}</p>
                </div>
                {primaryLead && (
                  <div className={styles.heroBadge}>
                    <Badge>{primaryLead.status}</Badge>
                  </div>
                )}
              </section>

              <div className={styles.layout}>
                <Card title="Activity timeline" className={styles.timelineCard}>
                  {!timeline || timeline.entries.length === 0 ? (
                    <p className={styles.emptyLine}>No activity recorded yet.</p>
                  ) : (
                    <>
                      <ol className={styles.timeline}>
                        {timeline.entries.map((entry) => {
                          const Icon = ACTIVITY_ICON[entry.type] ?? ConversationIcon
                          return (
                            <li key={`${entry.type}-${entry.id}`} className={styles.timelineItem}>
                              <span className={styles.timelineIcon} data-type={entry.type} aria-hidden="true">
                                <Icon width={15} height={15} />
                              </span>
                              <div className={styles.timelineContent}>
                                <p className={styles.timelineSummary}>{entry.summary}</p>
                                <p className={styles.timelineMeta}>
                                  <span className={styles.timelineType}>{ACTIVITY_LABEL[entry.type] ?? entry.type}</span>
                                  <span aria-hidden="true"> &middot; </span>
                                  {formatDate(entry.occurredAt)}
                                </p>
                              </div>
                            </li>
                          )
                        })}
                      </ol>
                      <div className={styles.pagination}>
                        <Button variant="ghost" onClick={() => setTimelinePage((p) => Math.max(0, p - 1))} disabled={timelinePage === 0}>
                          Previous
                        </Button>
                        <span className={styles.pageStatus}>
                          Page {timeline.page + 1} of {Math.max(1, Math.ceil(timeline.totalElements / timeline.size))}
                        </span>
                        <Button variant="ghost" onClick={() => setTimelinePage((p) => p + 1)} disabled={!timeline.hasMore}>
                          Next
                        </Button>
                      </div>
                    </>
                  )}
                </Card>

                <div className={styles.sidebar}>
                  <Card title="Channels">
                    {customer.channels.length === 0 ? (
                      <p className={styles.emptyLine}>No channel identities recorded yet.</p>
                    ) : (
                      <div className={styles.sideList}>
                        {customer.channels.map((channel) => (
                          <div key={channel.channel} className={styles.sideRow}>
                            <span>{channel.channel}</span>
                            {channel.optedOut ? (
                              <StatusIndicator tone="danger">Opted out</StatusIndicator>
                            ) : channel.reachable ? (
                              <StatusIndicator tone="success">Reachable{channel.verified ? ' (verified)' : ''}</StatusIndicator>
                            ) : (
                              <StatusIndicator tone="neutral">Not reachable</StatusIndicator>
                            )}
                          </div>
                        ))}
                      </div>
                    )}
                  </Card>

                  <Card title="Leads">
                    {customer.leads.length === 0 ? (
                      <p className={styles.emptyLine}>No leads captured yet.</p>
                    ) : (
                      <div className={styles.sideList}>
                        {customer.leads.map((lead) => (
                          <div key={lead.id} className={styles.sideRow}>
                            <span>{lead.name}</span>
                            <Badge>{lead.status}</Badge>
                          </div>
                        ))}
                      </div>
                    )}
                  </Card>

                  <Card title="Journeys">
                    {customer.journeyExecutions.length === 0 ? (
                      <p className={styles.emptyLine}>Not currently in any journey.</p>
                    ) : (
                      <div className={styles.sideList}>
                        {customer.journeyExecutions.map((execution) => (
                          <Link
                            key={execution.id}
                            to={`/organizations/${organizationId}/journeys/executions/${execution.id}`}
                            className={styles.sideRowLink}
                          >
                            <span>
                              {execution.stage.replaceAll('_', ' ')} via {execution.primaryChannel}
                            </span>
                            <Badge>{execution.status}</Badge>
                          </Link>
                        ))}
                      </div>
                    )}
                  </Card>
                </div>
              </div>
            </div>
          )
        }}
      </AsyncBoundary>
    </div>
  )
}
