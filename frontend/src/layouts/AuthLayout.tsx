import type { ReactNode } from 'react'
import { CheckCircleIcon } from '../components/ui/icons'
import styles from './AuthLayout.module.css'

const CAPABILITIES = [
  'Qualify leads and answer questions around the clock',
  'Book appointments straight onto your calendar',
  'Follow up on every conversation, automatically',
]

/**
 * The split-screen shell every auth page (Login/Register/Forgot/Reset/Accept invitation) renders
 * into -- redesigned as the product's premium "first impression" (Phase R2.5). The visual panel
 * is pure CSS (gradient + rings), never shown to a screen reader (aria-hidden) since it carries no
 * information the visible headline/list doesn't already state in text. Below ~900px it's hidden
 * entirely and the form panel takes the full viewport, exactly like the previous single-column
 * layout -- so nothing about the actual form's accessibility or behavior changes.
 */
export function AuthLayout({ title, subtitle, children }: { title: string; subtitle?: string; children: ReactNode }) {
  return (
    <div className={styles.page}>
      <div className={styles.visual} aria-hidden="true">
        <div className={styles.visualGlow} />
        <span className={styles.ring} data-ring="1" />
        <span className={styles.ring} data-ring="2" />
        <span className={styles.ring} data-ring="3" />
        <div className={styles.visualBrand}>
          <span className={styles.brandMark}>AI</span>
          <span className={styles.visualBrandName}>Agent Platform</span>
        </div>
        <div className={styles.visualContent}>
          <h2 className={styles.visualHeadline}>Your AI Workforce, always on.</h2>
          <ul className={styles.capabilityList}>
            {CAPABILITIES.map((capability) => (
              <li key={capability} className={styles.capabilityItem}>
                <CheckCircleIcon width={18} height={18} className={styles.capabilityIcon} />
                {capability}
              </li>
            ))}
          </ul>
        </div>
      </div>

      <div className={styles.formPanel}>
        <div className={styles.card}>
          <div className={styles.brand}>
            <span className={styles.brandMark}>AI</span>
            <span className={styles.brandName}>Agent Platform</span>
          </div>
          <h1 className={styles.title}>{title}</h1>
          {subtitle && <p className={styles.subtitle}>{subtitle}</p>}
          {children}
        </div>
      </div>
    </div>
  )
}
