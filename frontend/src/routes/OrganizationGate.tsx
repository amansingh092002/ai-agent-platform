import { Outlet } from 'react-router-dom'
import { useCurrentOrganization } from '../hooks/useCurrentOrganization'
import { Spinner } from '../components/ui/Spinner'
import { EmptyState } from '../components/ui/EmptyState'

/**
 * Guards every `/organizations/:organizationId/*` route: shows a loading state while the
 * membership list is still being fetched, and a friendly "not found" state if the id isn't one
 * of the user's organizations -- a client-side UX nicety only. It changes nothing about
 * security: every API call this layout's children make is independently re-checked against
 * membership by the backend, which is what actually keeps one tenant's data from another's.
 */
export function OrganizationGate() {
  const { organization, isLoading } = useCurrentOrganization()

  if (isLoading) {
    return <Spinner label="Loading organization..." />
  }

  if (!organization) {
    return (
      <EmptyState
        title="Organization not found"
        description="This organization doesn't exist, or you're not a member of it."
      />
    )
  }

  return <Outlet />
}
