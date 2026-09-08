import { Navigate, Outlet, useParams } from 'react-router-dom'
import { useUiMode } from '../context/UiModeContext'

/**
 * Frontend-only convenience redirect for a route that needs a specific permission (e.g. creating
 * or editing something *_MANAGE-gated) -- never the actual security boundary. The backend
 * independently re-checks every read/write regardless of what this allows through; this only
 * spares an unauthorized user from navigating into a page whose actions would fail, consistent
 * with "hidden nav/routes are not treated as security" (Phase R1). Renders nothing while the
 * caller's own permission set is still loading, rather than either the page or a redirect, to
 * avoid a flash of content the user may not be allowed to see.
 */
export function RequirePermission({ permission }: { permission: string }) {
  const { organizationId } = useParams<{ organizationId: string }>()
  const { hasPermission, isLoading } = useUiMode()

  if (isLoading) {
    return null
  }

  if (!hasPermission(permission)) {
    return <Navigate to={`/organizations/${organizationId}`} replace />
  }

  return <Outlet />
}
