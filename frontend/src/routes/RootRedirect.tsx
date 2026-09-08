import { Navigate } from 'react-router-dom'
import { useOrganizations } from '../context/OrganizationsContext'
import { useAuth } from '../context/AuthContext'
import { Spinner } from '../components/ui/Spinner'

/**
 * Phase R1.1 login routing: a platform ADMIN lands on the Clients dashboard (their primary
 * landing page, independent of any one organization); a CLIENT lands on their first
 * organization's overview, or the organization list if they don't have one yet -- unchanged from
 * before this phase. There is no "choose Client/Admin" prompt of any kind (see the phase's own
 * "do not show a mode choice to normal users" requirement) -- platformRole alone decides.
 */
export function RootRedirect() {
  const { platformRole, isPlatformRoleLoading } = useAuth()
  const { organizations, isLoading } = useOrganizations()

  if (isPlatformRoleLoading || isLoading) {
    return <Spinner label="Loading your workspace..." />
  }

  if (platformRole === 'ADMIN') {
    return <Navigate to="/admin/clients" replace />
  }

  if (organizations.length === 0) {
    return <Navigate to="/organizations" replace />
  }

  return <Navigate to={`/organizations/${organizations[0].id}`} replace />
}
