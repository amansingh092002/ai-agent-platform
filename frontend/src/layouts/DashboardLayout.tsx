import { useState } from 'react'
import { Outlet } from 'react-router-dom'
import { Sidebar } from '../components/layout/Sidebar'
import { Topbar } from '../components/layout/Topbar'
import styles from './DashboardLayout.module.css'

export function DashboardLayout() {
  const [isMobileNavOpen, setIsMobileNavOpen] = useState(false)

  return (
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
  )
}
