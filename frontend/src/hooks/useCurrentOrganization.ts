import { useParams } from 'react-router-dom'
import { useOrganizations } from '../context/OrganizationsContext'

/**
 * Resolves the organization for the current route's `:organizationId` param. Returns
 * `organization: undefined` both while the org list is still loading AND when the id doesn't
 * match anything the user belongs to -- callers (see OrganizationScopedLayout) treat both the
 * same way (loading state, then a "not found" state), since the frontend has no way to tell
 * "doesn't exist" apart from "you're not a member" and must not try to guess. The backend's own
 * 404-on-every-org-scoped-call remains the actual security boundary regardless of what this
 * returns.
 */
export function useCurrentOrganization() {
  const { organizationId } = useParams<{ organizationId: string }>()
  const { organizations, isLoading } = useOrganizations()
  const organization = organizations.find((org) => org.id === organizationId)
  return { organizationId, organization, isLoading }
}
