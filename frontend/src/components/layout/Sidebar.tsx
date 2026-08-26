import { NavLink, useParams } from 'react-router-dom'
import { useOrganizations } from '../../context/OrganizationsContext'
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

export function Sidebar({ isOpen, onNavigate }: SidebarProps) {
  const { organizationId: routeOrgId } = useParams<{ organizationId: string }>()
  const { organizations } = useOrganizations()
  const activeOrgId = routeOrgId ?? organizations[0]?.id

  const orgScopedLinks = activeOrgId
    ? [
        { to: `/organizations/${activeOrgId}`, label: 'Overview', icon: OverviewIcon, end: true },
        { to: `/organizations/${activeOrgId}/agents`, label: 'Agents', icon: AgentIcon },
        { to: `/organizations/${activeOrgId}/knowledge-bases`, label: 'Knowledge Bases', icon: KnowledgeBaseIcon },
        { to: `/organizations/${activeOrgId}/conversations`, label: 'Conversations', icon: ConversationIcon },
        { to: `/organizations/${activeOrgId}/calls`, label: 'Calls', icon: PhoneIcon },
        { to: `/organizations/${activeOrgId}/customers`, label: 'Customers', icon: CustomerIcon },
        { to: `/organizations/${activeOrgId}/journeys`, label: 'Journeys', icon: JourneyIcon },
        { to: `/organizations/${activeOrgId}/approvals`, label: 'Approvals', icon: ApprovalIcon },
        { to: `/organizations/${activeOrgId}/analytics`, label: 'Analytics', icon: AnalyticsIcon },
        { to: `/organizations/${activeOrgId}/traces`, label: 'Traces', icon: TraceIcon },
        { to: `/organizations/${activeOrgId}/evaluations`, label: 'Evaluations', icon: EvaluationIcon },
        { to: `/organizations/${activeOrgId}/usage`, label: 'Usage', icon: UsageIcon },
        { to: `/organizations/${activeOrgId}/settings`, label: 'Settings', icon: SettingsIcon },
      ]
    : []

  return (
    <aside className={styles.sidebar} data-open={isOpen}>
      <div className={styles.brand}>
        <span className={styles.brandMark}>AI</span>
        <span className={styles.brandName}>Agent Platform</span>
      </div>

      <nav className={styles.nav}>
        <NavLink
          to="/organizations"
          onClick={onNavigate}
          className={({ isActive }) => [styles.navItem, isActive && !activeOrgId ? styles.navItemActive : ''].join(' ')}
        >
          <OrganizationIcon className={styles.navIcon} />
          Organizations
        </NavLink>

        {orgScopedLinks.map((link) => (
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
        ))}
      </nav>
    </aside>
  )
}
