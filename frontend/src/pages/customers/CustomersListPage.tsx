import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { customersApi } from '../../api/customers'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { CustomerIcon } from '../../components/ui/icons'
import { formatDate } from '../../utils/formatters'
import type { CustomerSummary } from '../../types/customer'
import styles from './CustomersListPage.module.css'

/** Section 47's Customer 360 list -- one card per aggregated customer identity, never a duplicate of Lead/Conversation data. */
export function CustomersListPage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const { data: customers, isLoading, error, reload } = useAsync(() => customersApi.list(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader title="Customers" description="A unified view of each customer, aggregated from their channels, leads, and journeys." />

      <AsyncBoundary data={customers} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading customers...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState
              icon={<CustomerIcon width={22} height={22} />}
              title="No customers yet"
              description="Customers appear here once a lead is captured on any connected channel."
            />
          ) : (
            <div className={styles.grid}>
              {items.map((customer) => (
                <CustomerCard
                  key={customer.id}
                  customer={customer}
                  onOpen={() => navigate(`/organizations/${organizationId}/customers/${customer.id}`)}
                />
              ))}
            </div>
          )
        }
      </AsyncBoundary>
    </div>
  )
}

function CustomerCard({ customer, onOpen }: { customer: CustomerSummary; onOpen: () => void }) {
  const name = customer.displayName ?? `Customer ${customer.id.slice(0, 8)}`
  const initial = name.trim().charAt(0).toUpperCase()

  return (
    <button type="button" className={styles.card} onClick={onOpen}>
      <span className={styles.avatar} aria-hidden="true">
        {initial}
      </span>
      <span className={styles.name}>{name}</span>
      <span className={styles.meta}>Customer since {formatDate(customer.createdAt)}</span>
    </button>
  )
}
