import { Navigate } from 'react-router-dom'
import { useOrganizations } from '../context/OrganizationsContext'
import { Spinner } from '../components/ui/Spinner'

/** Lands an authenticated user on their first organization's overview, or the organization list if they don't have one yet. */
export function RootRedirect() {
  const { organizations, isLoading } = useOrganizations()

  if (isLoading) {
    return <Spinner label="Loading your workspace..." />
  }

  if (organizations.length === 0) {
    return <Navigate to="/organizations" replace />
  }

  return <Navigate to={`/organizations/${organizations[0].id}`} replace />
}
