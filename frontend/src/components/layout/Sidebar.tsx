import { type ComponentType, type SVGProps } from 'react'
import { NavLink, useParams } from 'react-router-dom'
import { useOrganizations } from '../../context/OrganizationsContext'
import { useUiMode } from '../../context/UiModeContext'
import { useAuth } from '../../context/AuthContext'
import { useAsync } from '../../hooks/useAsync'
import { billingApi } from '../../api/billing'
import {
  AgentIcon,
  AnalyticsIcon,
  ApprovalIcon,
  ConversationIcon,
  CustomerIcon,
  EvaluationIcon,
  JourneyIcon,
  KnowledgeBaseIcon,
  OrganizationIcon,
  OverviewIcon,
  PhoneIcon,
  SettingsIcon,
  TraceIcon,
  UsageIcon,
} from '../ui/icons'
import styles from './Sidebar.module.css'

interface SidebarProps {
  isOpen: boolean
  onNavigate: () => void
}

interface NavLinkDef {
  to: string
  label: string
  icon: ComponentType<SVGProps<SVGSVGElement>>
  end?: boolean
  /** Set when this capability isn't included in the org's plan -- renders as an inert row with a
   * "Not included in your plan" badge instead of a clickable link, rather than disappearing
   * outright (a business owner should be able to see what upgrading would unlock). */
  disabledReason?: string
}

interface NavSection {
  label?: string
  links: NavLinkDef[]
}

/**
 * Full, unchanged surface -- same routes, labels, and icons the pre-R1 sidebar always showed.
 * Grouped into sections purely for scannability; every route already existed before Phase R1.
 */
function buildAdminSections(orgId: string): NavSection[] {
  return [
    { links: [{ to: `/organizations/${orgId}`, label: 'Overview', icon: OverviewIcon, end: true }] },
    {
      label: 'Build',
      links: [
        { to: `/organizations/${orgId}/agents`, label: 'Agents', icon: AgentIcon },
        { to: `/organizations/${orgId}/knowledge-bases`, label: 'Knowledge Bases', icon: KnowledgeBaseIcon },
        { to: `/organizations/${orgId}/journeys`, label: 'Journeys', icon: JourneyIcon },
      ],
    },
    {
      label: 'Operate',
      links: [
        { to: `/organizations/${orgId}/conversations`, label: 'Conversations', icon: ConversationIcon },
        { to: `/organizations/${orgId}/calls`, label: 'Calls', icon: PhoneIcon },
        { to: `/organizations/${orgId}/approvals`, label: 'Approvals', icon: ApprovalIcon },
        { to: `/organizations/${orgId}/customers`, label: 'Customers', icon: CustomerIcon },
      ],
    },
    {
      label: 'Engineering',
      links: [
        { to: `/organizations/${orgId}/traces`, label: 'Traces', icon: TraceIcon },
        { to: `/organizations/${orgId}/evaluations`, label: 'Evaluations', icon: EvaluationIcon },
      ],
    },
    {
      label: 'Business',
      links: [
        { to: `/organizations/${orgId}/analytics`, label: 'Analytics', icon: AnalyticsIcon },
        { to: `/organizations/${orgId}/usage`, label: 'Usage', icon: UsageIcon },
        { to: `/organizations/${orgId}/settings`, label: 'Settings', icon: SettingsIcon },
      ],
    },
  ]
}

/**
 * Simplified, business-outcome-focused surface (Phase R1). Every link points at an EXISTING page
 * -- only the label changes ("Agents" -> "AI Employees", "Knowledge Bases" -> "Business
 * Knowledge", etc.), never the route or the underlying API. Deliberately omits Evaluations and
 * raw Usage: engineering/billing-ops surfaces a business owner running day-to-day operations
 * doesn't need a nav shortcut to (still reachable by direct URL for anyone with the underlying
 * view permission -- this is nav simplification, not a security boundary). Traces and Evaluations
 * are additionally blocked outright in client mode by {@code RequireAdminMode} (see AppRoutes),
 * since every role -- including VIEWER -- technically holds their view permission.
 */
function buildClientSections(orgId: string, voiceEnabled: boolean): NavSection[] {
  return [
    { links: [{ to: `/organizations/${orgId}`, label: 'Overview', icon: OverviewIcon, end: true }] },
    {
      label: 'Work',
      links: [
        { to: `/organizations/${orgId}/agents`, label: 'AI Employees', icon: AgentIcon },
        { to: `/organizations/${orgId}/knowledge-bases`, label: 'Business Knowledge', icon: KnowledgeBaseIcon },
        { to: `/organizations/${orgId}/customers`, label: 'Customers', icon: CustomerIcon },
        { to: `/organizations/${orgId}/conversations`, label: 'Conversations', icon: ConversationIcon },
        {
          to: `/organizations/${orgId}/calls`,
          label: 'Calls',
          icon: PhoneIcon,
          disabledReason: voiceEnabled ? undefined : 'Not included in your plan',
        },
        { to: `/organizations/${orgId}/approvals`, label: 'Pending Actions', icon: ApprovalIcon },
      ],
    },
    {
      label: 'Automations',
      links: [{ to: `/organizations/${orgId}/journeys`, label: 'Follow-ups & Automations', icon: JourneyIcon }],
    },
    {
      label: 'Results',
      links: [
        { to: `/organizations/${orgId}/analytics`, label: 'Results', icon: AnalyticsIcon },
        { to: `/organizations/${orgId}/traces`, label: 'Activity', icon: TraceIcon },
      ],
    },
    {
      label: 'Account',
      links: [{ to: `/organizations/${orgId}/settings`, label: 'Settings', icon: SettingsIcon }],
    },
  ]
}

function OrgScopedNav({ activeOrgId, onNavigate }: { activeOrgId: string; onNavigate: () => void }) {
  const { mode, isLoading } = useUiMode()
  // Plan capabilities are read by any active member already (BillingService#getBilling requires
  // only active membership) -- reused here rather than a new endpoint, purely to decide whether
  // Calls shows as a normal link or a "Not included in your plan" row in Client mode.
  const { data: billing } = useAsync(() => billingApi.getBilling(activeOrgId), [activeOrgId])
  // While the caller's own permission set is still loading, show the full (admin) surface rather
  // than nothing -- avoids a nav flash/empty-state on every page load for the common case
  // (most active sessions belong to an admin-eligible user); it settles to the correct mode a
  // moment later once resolved.
  const effectiveMode = isLoading ? 'admin' : mode
  const sections =
    effectiveMode === 'admin'
      ? buildAdminSections(activeOrgId)
      : buildClientSections(activeOrgId, billing?.voiceEnabled ?? true)

  return (
    <>
      {sections.map((section, index) => (
        <div key={section.label ?? `section-${index}`} className={styles.navSection}>
          {section.label && <div className={styles.navSectionLabel}>{section.label}</div>}
          {section.links.map((link) =>
            link.disabledReason ? (
              <div key={link.to} className={styles.navItemDisabled} title={link.disabledReason}>
                <link.icon className={styles.navIcon} />
                {link.label}
                <span className={styles.navItemBadge}>{link.disabledReason}</span>
              </div>
            ) : (
              <NavLink
                key={link.to}
                to={link.to}
                end={link.end}
                onClick={onNavigate}
                className={({ isActive }) => [styles.navItem, isActive ? styles.navItemActive : ''].join(' ')}
              >
                <link.icon className={styles.navIcon} />
                {link.label}
              </NavLink>
            ),
          )}
        </div>
      ))}
    </>
  )
}

export function Sidebar({ isOpen, onNavigate }: SidebarProps) {
  const { organizationId: routeOrgId } = useParams<{ organizationId: string }>()
  const { organizations } = useOrganizations()
  const { platformRole, user } = useAuth()
  const activeOrgId = routeOrgId ?? organizations[0]?.id
  const initial = (user?.label ?? '?').trim().charAt(0).toUpperCase()

  return (
    <aside className={styles.sidebar} data-open={isOpen}>
      <div className={styles.brand}>
        <span className={styles.brandMark}>AI</span>
        <span className={styles.brandName}>Agent Platform</span>
      </div>

      <nav className={styles.nav}>
        <div className={styles.navSection}>
          {platformRole === 'ADMIN' && <div className={styles.navSectionLabel}>Platform</div>}
          {platformRole === 'ADMIN' && (
            <NavLink
              to="/admin/clients"
              onClick={onNavigate}
              className={({ isActive }) => [styles.navItem, isActive ? styles.navItemActive : ''].join(' ')}
            >
              <OrganizationIcon className={styles.navIcon} />
              Clients
            </NavLink>
          )}
          <NavLink
            to="/organizations"
            onClick={onNavigate}
            className={({ isActive }) => [styles.navItem, isActive && !activeOrgId ? styles.navItemActive : ''].join(' ')}
          >
            <OrganizationIcon className={styles.navIcon} />
            Organizations
          </NavLink>
        </div>

        {activeOrgId && <OrgScopedNav activeOrgId={activeOrgId} onNavigate={onNavigate} />}
      </nav>

      <div className={styles.userFooter}>
        <span className={styles.userAvatar} aria-hidden="true">
          {initial}
        </span>
        <div className={styles.userFooterBody}>
          <span className={styles.userFooterLabel}>{user?.label ?? 'Account'}</span>
          <span className={styles.userFooterRole}>{platformRole === 'ADMIN' ? 'Platform admin' : 'Workspace member'}</span>
        </div>
      </div>
    </aside>
  )
}
