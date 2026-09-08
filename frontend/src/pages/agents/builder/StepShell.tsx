import type { ReactNode } from 'react'
import { Card } from '../../../components/ui/Card'
import { Button } from '../../../components/ui/Button'
import { Alert } from '../../../components/ui/Alert'
import styles from './StepShell.module.css'

interface StepShellProps {
  title: string
  description?: string
  children: ReactNode
  error?: string | null
  onBack?: () => void
  onNext?: () => void
  nextLabel?: string
  isNextLoading?: boolean
  nextDisabled?: boolean
  /** Extra actions rendered before the Back/Next pair (e.g. Step1's "Start from scratch"). */
  extraActions?: ReactNode
}

/** The consistent Card + title + description + Back/Next footer every builder step uses. */
export function StepShell({
  title,
  description,
  children,
  error,
  onBack,
  onNext,
  nextLabel = 'Continue',
  isNextLoading = false,
  nextDisabled = false,
  extraActions,
}: StepShellProps) {
  return (
    <Card>
      <div className={styles.stack}>
        <div>
          <h2 className={styles.title}>{title}</h2>
          {description && <p className={styles.description}>{description}</p>}
        </div>

        {error && <Alert tone="danger">{error}</Alert>}

        {children}

        <div className={styles.actions}>
          <div className={styles.actionsLeft}>
            {onBack && (
              <Button type="button" variant="secondary" onClick={onBack}>
                Back
              </Button>
            )}
          </div>
          <div className={styles.actionsRight}>
            {extraActions}
            {onNext && (
              <Button type="button" onClick={onNext} isLoading={isNextLoading} disabled={nextDisabled}>
                {nextLabel}
              </Button>
            )}
          </div>
        </div>
      </div>
    </Card>
  )
}
