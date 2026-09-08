import { Navigate, Outlet, useParams } from 'react-router-dom'
import { useUiMode } from '../context/UiModeContext'

/**
 * Blocks a route whenever the CURRENT UI mode is Client -- distinct from {@link
 * RequirePermission}, which blocks based on a missing permission. Traces and Evaluations are
 * technical/engineering surfaces that every system role (including VIEWER) technically holds
 * TRACE_VIEW/EVALUATION_VIEW for, so a permission check alone would not hide them from Client
 * mode. This is still purely a frontend navigation convenience, never a security boundary: a
 * direct API call to the underlying endpoints succeeds exactly as it always has, gated only by
 * the real TRACE_VIEW/EVALUATION_VIEW permission the backend already checks -- this guard only
 * decides whether the ADMIN UI PAGE renders for the CURRENT MODE, not who may read the data.
 * While the mode is still loading, renders nothing rather than either state to avoid a flash.
 */
export function RequireAdminMode() {
  const { organizationId } = useParams<{ organizationId: string }>()
  const { mode, isLoading } = useUiMode()

  if (isLoading) {
    return null
  }

  if (mode !== 'admin') {
    return <Navigate to={`/organizations/${organizationId}`} replace />
  }

  return <Outlet />
}
