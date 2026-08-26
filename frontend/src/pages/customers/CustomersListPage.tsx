import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { customersApi } from '../../api/customers'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { formatDate } from '../../utils/formatters'
import styles from '../journeys/Journeys.module.css'

/** Section 47's Customer 360 list -- one row per aggregated customer identity, never a duplicate of Lead/Conversation data. */
export function CustomersListPage() {
  const { organizationId } = useCurrentOrganization()
  const { data: customers, isLoading, error, reload } = useAsync(() => customersApi.list(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader title="Customers" description="A unified view of each customer, aggregated from their channels, leads, and journeys." />

      <AsyncBoundary data={customers} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading customers...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No customers yet" description="Customers appear here once a lead is captured on any connected channel." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Customer</th>
                      <th>Created</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((customer) => (
                      <tr key={customer.id}>
                        <td>{customer.displayName ?? customer.id.slice(0, 8)}</td>
                        <td>{formatDate(customer.createdAt)}</td>
                        <td>
                          <Link to={`/organizations/${organizationId}/customers/${customer.id}`}>Open</Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
          )
        }
      </AsyncBoundary>
    </div>
  )
}
