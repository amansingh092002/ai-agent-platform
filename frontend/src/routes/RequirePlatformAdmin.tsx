import { Navigate, Outlet } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'

/**
 * Protects the `/admin/clients*` route tree from anyone whose platformRole isn't ADMIN (Phase
 * R1.1). Purely a frontend navigation convenience, same as {@link RequireAdminMode} -- the real
 * security boundary is server-side: every `/api/admin/clients/**` call independently re-checks
 * `platformRole == ADMIN` in `ClientOnboardingService` regardless of whether this guard ever ran.
 * While platformRole is still loading, renders nothing rather than either state, to avoid a
 * flash of the Clients dashboard for a CLIENT (or vice versa).
 */
export function RequirePlatformAdmin() {
  const { platformRole, isPlatformRoleLoading } = useAuth()

  if (isPlatformRoleLoading || platformRole === null) {
    return null
  }

  if (platformRole !== 'ADMIN') {
    return <Navigate to="/" replace />
  }

  return <Outlet />
}
