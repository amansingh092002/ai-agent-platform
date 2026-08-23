import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useAuth } from '../../context/AuthContext'
import { useOrganizations } from '../../context/OrganizationsContext'
import { ChevronDownIcon, LogoutIcon, MenuIcon } from '../ui/icons'
import styles from './Topbar.module.css'

export function Topbar({ onOpenMobileNav }: { onOpenMobileNav: () => void }) {
  const { user, logout } = useAuth()
  const { organizations } = useOrganizations()
  const { organizationId } = useParams<{ organizationId: string }>()
  const navigate = useNavigate()
  const [isSwitcherOpen, setIsSwitcherOpen] = useState(false)

  const currentOrganization = organizations.find((org) => org.id === organizationId)

  function handleSwitch(id: string) {
    setIsSwitcherOpen(false)
    navigate(`/organizations/${id}`)
  }

  async function handleLogout() {
    await logout()
    navigate('/login', { replace: true })
  }

  return (
    <header className={styles.topbar}>
      <button className={styles.menuButton} onClick={onOpenMobileNav} aria-label="Open navigation">
        <MenuIcon />
      </button>

      <div className={styles.switcherWrapper}>
        <button className={styles.switcherButton} onClick={() => setIsSwitcherOpen((open) => !open)}>
          <span className={styles.orgName}>{currentOrganization?.name ?? 'Select organization'}</span>
          <ChevronDownIcon width={16} height={16} />
        </button>
        {isSwitcherOpen && (
          <>
            <div className={styles.switcherBackdrop} onClick={() => setIsSwitcherOpen(false)} />
            <div className={styles.switcherMenu}>
              {organizations.map((org) => (
                <button key={org.id} className={styles.switcherItem} onClick={() => handleSwitch(org.id)}>
                  {org.name}
                </button>
              ))}
              <button
                className={styles.switcherItem}
                data-variant="link"
                onClick={() => {
                  setIsSwitcherOpen(false)
                  navigate('/organizations')
                }}
              >
                Manage organizations
              </button>
            </div>
          </>
        )}
      </div>

      <div className={styles.spacer} />

      <div className={styles.userArea}>
        <span className={styles.userLabel} title={user?.label}>
          {user?.label}
        </span>
        <button className={styles.logoutButton} onClick={handleLogout} aria-label="Log out">
          <LogoutIcon width={18} height={18} />
        </button>
      </div>
    </header>
  )
}
