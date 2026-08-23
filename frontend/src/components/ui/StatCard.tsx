import type { ReactNode } from 'react'
import styles from './StatCard.module.css'

interface StatCardProps {
  label: string
  value: ReactNode
  sublabel?: ReactNode
  progressPercent?: number
}

export function StatCard({ label, value, sublabel, progressPercent }: StatCardProps) {
  return (
    <div className={styles.card}>
      <p className={styles.label}>{label}</p>
      <p className={styles.value}>{value}</p>
      {sublabel && <p className={styles.sublabel}>{sublabel}</p>}
      {progressPercent !== undefined && (
        <div className={styles.progressTrack}>
          <div
            className={styles.progressFill}
            data-tone={progressPercent >= 90 ? 'danger' : progressPercent >= 70 ? 'warning' : 'primary'}
            style={{ width: `${Math.max(0, Math.min(100, progressPercent))}%` }}
          />
        </div>
      )}
    </div>
  )
}
