import type { ReactNode } from 'react'
import type { FriendlyError } from '../../utils/errors'
import { Spinner } from './Spinner'
import { EmptyState } from './EmptyState'
import { Button } from './Button'

interface AsyncBoundaryProps<T> {
  isLoading: boolean
  error: FriendlyError | null
  data: T | null
  onRetry?: () => void
  loadingLabel?: string
  children: (data: T) => ReactNode
}

/** The standard loading/error/data switch every API-driven page uses -- keeps those three states consistent everywhere instead of re-implemented per page. */
export function AsyncBoundary<T>({ isLoading, error, data, onRetry, loadingLabel, children }: AsyncBoundaryProps<T>) {
  if (isLoading) {
    return <Spinner label={loadingLabel ?? 'Loading...'} />
  }

  if (error) {
    return (
      <EmptyState
        tone="error"
        title="Something went wrong"
        description={error.message}
        action={
          onRetry && (
            <Button variant="secondary" onClick={onRetry}>
              Try again
            </Button>
          )
        }
      />
    )
  }

  if (data === null) {
    return null
  }

  return <>{children(data)}</>
}
