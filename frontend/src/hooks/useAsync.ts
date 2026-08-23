import { useCallback, useEffect, useRef, useState } from 'react'
import { toFriendlyError, type FriendlyError } from '../utils/errors'

interface AsyncState<T> {
  data: T | null
  isLoading: boolean
  error: FriendlyError | null
  reload: () => void
}

/**
 * The one data-fetching pattern every API-driven page uses, so loading/empty/error states stay
 * consistent app-wide instead of being hand-rolled per page. `deps` re-runs the fetch (e.g. when
 * a filter or the current organization changes); call `reload()` to re-run it in place (e.g.
 * after a mutation) without changing any dependency.
 */
export function useAsync<T>(fn: () => Promise<T>, deps: unknown[]): AsyncState<T> {
  const [data, setData] = useState<T | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [error, setError] = useState<FriendlyError | null>(null)
  const [reloadToken, setReloadToken] = useState(0)
  const fnRef = useRef(fn)
  fnRef.current = fn

  const reload = useCallback(() => setReloadToken((token) => token + 1), [])

  useEffect(() => {
    let cancelled = false
    setIsLoading(true)
    setError(null)
    fnRef
      .current()
      .then((result) => {
        if (!cancelled) {
          setData(result)
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(toFriendlyError(err))
        }
      })
      .finally(() => {
        if (!cancelled) {
          setIsLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, reloadToken])

  return { data, isLoading, error, reload }
}
