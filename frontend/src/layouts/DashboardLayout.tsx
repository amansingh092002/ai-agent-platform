import { useState, type ReactNode } from 'react'
import { Outlet, useParams } from 'react-router-dom'
import { Sidebar } from '../components/layout/Sidebar'
import { Topbar } from '../components/layout/Topbar'
import { UiModeProvider } from '../context/UiModeContext'
import { useOrganizations } from '../context/OrganizationsContext'
import styles from './DashboardLayout.module.css'

/**
 * Mirrors Sidebar's own "which organization's nav am I showing" fallback exactly (route param,
 * else the user's first organization) so the mode this provider resolves always matches the
 * organization Sidebar is actually rendering links for -- including on the org-less
 * `/organizations` list route, where Sidebar still shows the first organization's nav as a
 * shortcut. Mounted here, above Outlet AND Sidebar (siblings under DashboardLayout), rather than
 * deeper inside OrganizationGate, specifically so Sidebar can also read the current UI mode.
 */
function OrgScopedProviders({ organizationId, children }: { organizationId: string | undefined; children: ReactNode }) {
  if (!organizationId) {
    return <>{children}</>
  }
  return <UiModeProvider organizationId={organizationId}>{children}</UiModeProvider>
}

export function DashboardLayout() {
  const [isMobileNavOpen, setIsMobileNavOpen] = useState(false)
  const { organizationId: routeOrgId } = useParams<{ organizationId: string }>()
  const { organizations } = useOrganizations()
  const activeOrgId = routeOrgId ?? organizations[0]?.id

  return (
    <OrgScopedProviders organizationId={activeOrgId}>
      <div className={styles.shell}>
        <Sidebar isOpen={isMobileNavOpen} onNavigate={() => setIsMobileNavOpen(false)} />
        {isMobileNavOpen && <div className={styles.mobileBackdrop} onClick={() => setIsMobileNavOpen(false)} />}
        <div className={styles.main}>
          <Topbar onOpenMobileNav={() => setIsMobileNavOpen(true)} />
          <div className={styles.content}>
            <Outlet />
          </div>
        </div>
      </div>
    </OrgScopedProviders>
  )
}
