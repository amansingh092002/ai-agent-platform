import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { organizationsApi } from '../api/organizations'
import { toFriendlyError, type FriendlyError } from '../utils/errors'
import { useAuth } from './AuthContext'

export type UiMode = 'client' | 'admin'

interface UiModeContextValue {
  roleName: string | null
  permissions: Set<string>
  hasPermission: (code: string) => boolean
  /** True only for a platform ADMIN (see AuthContext's platformRole) -- never derived from an
   * organization permission. Kept alongside `mode` for callers that need the raw boolean rather
   * than the string. */
  canAccessAdmin: boolean
  mode: UiMode
  isLoading: boolean
  error: FriendlyError | null
}

const UiModeContext = createContext<UiModeContextValue | undefined>(undefined)

/**
 * Resolves the current user's Admin/Client UI mode and their organization-scoped
 * role/permissions for ONE organization (Phase R1.1).
 *
 * <p>`mode` comes SOLELY from the platform-level `platformRole` ({@link useAuth}) -- ADMIN or
 * CLIENT, fixed for the user everywhere in the product, never per-organization and never a user
 * choice. This deliberately replaces Phase R1's `ORGANIZATION_MANAGE`-based derivation: a CLIENT
 * who is the OWNER of their own organization (the common case) still gets Client UI, always --
 * organization role/permissions no longer have any bearing on which UI mode renders. There is no
 * mode switcher anywhere in the product now (see the phase's own "remove the client mode
 * switcher" requirement) -- an ADMIN opening a client organization keeps Admin UI throughout
 * (see `AdminClientDetailPage`'s "Open Client"), and a CLIENT never sees Admin UI at all.
 *
 * <p>`roleName`/`permissions`/`hasPermission` remain genuinely organization-scoped (from {@link
 * organizationsApi.getMyMembership}, the exact set `OrganizationMembershipService.requirePermission`
 * checks server-side) -- still needed for business-level authorization decisions within an
 * organization (e.g. whether to show a "Manage" control), a completely separate concern from
 * which UI mode is active. This context (and everything it exposes) is a navigation/presentation
 * convenience only: every page and API call remains independently enforced by its own backend
 * permission/platformRole check regardless of what this returns.
 */
export function UiModeProvider({ organizationId, children }: { organizationId: string; children: ReactNode }) {
  const { platformRole, isPlatformRoleLoading } = useAuth()
  const [roleName, setRoleName] = useState<string | null>(null)
  const [permissions, setPermissions] = useState<Set<string>>(new Set())
  const [isMembershipLoading, setIsMembershipLoading] = useState(true)
  const [error, setError] = useState<FriendlyError | null>(null)

  useEffect(() => {
    let cancelled = false
    setIsMembershipLoading(true)
    setError(null)
    organizationsApi
      .getMyMembership(organizationId)
      .then((response) => {
        if (cancelled) return
        setRoleName(response.roleName)
        setPermissions(new Set(response.permissions))
      })
      .catch((err) => {
        if (!cancelled) setError(toFriendlyError(err))
      })
      .finally(() => {
        if (!cancelled) setIsMembershipLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [organizationId])

  const hasPermission = useCallback((code: string) => permissions.has(code), [permissions])
  const canAccessAdmin = platformRole === 'ADMIN'

  const value = useMemo<UiModeContextValue>(
    () => ({
      roleName,
      permissions,
      hasPermission,
      canAccessAdmin,
      mode: canAccessAdmin ? 'admin' : 'client',
      isLoading: isMembershipLoading || isPlatformRoleLoading,
      error,
    }),
    [roleName, permissions, hasPermission, canAccessAdmin, isMembershipLoading, isPlatformRoleLoading, error],
  )

  return <UiModeContext.Provider value={value}>{children}</UiModeContext.Provider>
}

// See AuthContext.tsx's identical, intentional provider+hook export pattern.
// eslint-disable-next-line react-refresh/only-export-components
export function useUiMode(): UiModeContextValue {
  const context = useContext(UiModeContext)
  if (!context) {
    throw new Error('useUiMode must be used within a UiModeProvider')
  }
  return context
}
