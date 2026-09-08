import { useNavigate, useParams } from 'react-router-dom'
import { useAuth } from '../../context/AuthContext'
import { useOrganizations } from '../../context/OrganizationsContext'
import { ChevronDownIcon, LogoutIcon, MenuIcon } from '../ui/icons'
import { IconButton } from '../ui/IconButton'
import { Menu, type MenuItemDef } from '../ui/Menu'
import styles from './Topbar.module.css'

export function Topbar({ onOpenMobileNav }: { onOpenMobileNav: () => void }) {
  const { user, logout } = useAuth()
  const { organizations } = useOrganizations()
  const { organizationId } = useParams<{ organizationId: string }>()
  const navigate = useNavigate()

  const currentOrganization = organizations.find((org) => org.id === organizationId)

  async function handleLogout() {
    await logout()
    navigate('/login', { replace: true })
  }

  const switcherItems: MenuItemDef[] = [
    ...organizations.map((org) => ({ key: org.id, label: org.name, onSelect: () => navigate(`/organizations/${org.id}`) })),
    { key: 'manage', label: 'Manage organizations', onSelect: () => navigate('/organizations') },
  ]

  const initial = (user?.label ?? '?').trim().charAt(0).toUpperCase()

  return (
    <header className={styles.topbar}>
      <IconButton className={styles.menuButton} onClick={onOpenMobileNav} aria-label="Open navigation">
        <MenuIcon width={20} height={20} />
      </IconButton>

      <Menu
        align="start"
        trigger={
          <button type="button" className={styles.switcherButton}>
            <span className={styles.orgName}>{currentOrganization?.name ?? 'Select organization'}</span>
            <ChevronDownIcon width={16} height={16} />
          </button>
        }
        items={switcherItems}
      />

      <div className={styles.spacer} />

      <div className={styles.userArea}>
        <span className={styles.avatar} aria-hidden="true">
          {initial}
        </span>
        <span className={styles.userLabel} title={user?.label}>
          {user?.label}
        </span>
        <IconButton className={styles.logoutButton} onClick={handleLogout} aria-label="Log out">
          <LogoutIcon width={18} height={18} />
        </IconButton>
      </div>
    </header>
  )
}
