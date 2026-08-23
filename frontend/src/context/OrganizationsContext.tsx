import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { organizationsApi } from '../api/organizations'
import type { OrganizationResponse } from '../types/organization'
import { useAuth } from './AuthContext'
import { toFriendlyError, type FriendlyError } from '../utils/errors'

interface OrganizationsContextValue {
  organizations: OrganizationResponse[]
  isLoading: boolean
  error: FriendlyError | null
  refresh: () => Promise<void>
}

const OrganizationsContext = createContext<OrganizationsContextValue | undefined>(undefined)

/**
 * Holds the list of organizations the current user belongs to -- fetched once per session and
 * re-fetched on demand (e.g. after creating a new organization). "Current organization" is
 * deliberately NOT tracked here: it is derived from the `:organizationId` route param by {@link
 * ../hooks/useCurrentOrganization}, so the URL stays the single source of truth instead of a
 * second piece of state that could drift out of sync with it.
 */
export function OrganizationsProvider({ children }: { children: ReactNode }) {
  const { isAuthenticated } = useAuth()
  const [organizations, setOrganizations] = useState<OrganizationResponse[]>([])
  const [isLoading, setIsLoading] = useState(false)
  const [error, setError] = useState<FriendlyError | null>(null)

  const refresh = useCallback(async () => {
    setIsLoading(true)
    setError(null)
    try {
      const data = await organizationsApi.listMine()
      setOrganizations(data)
    } catch (err) {
      setError(toFriendlyError(err))
    } finally {
      setIsLoading(false)
    }
  }, [])

  useEffect(() => {
    if (isAuthenticated) {
      void refresh()
    } else {
      setOrganizations([])
    }
  }, [isAuthenticated, refresh])

  const value = useMemo<OrganizationsContextValue>(
    () => ({ organizations, isLoading, error, refresh }),
    [organizations, isLoading, error, refresh],
  )

  return <OrganizationsContext.Provider value={value}>{children}</OrganizationsContext.Provider>
}

// See AuthContext.tsx's identical, intentional provider+hook export pattern.
// eslint-disable-next-line react-refresh/only-export-components
export function useOrganizations(): OrganizationsContextValue {
  const context = useContext(OrganizationsContext)
  if (!context) {
    throw new Error('useOrganizations must be used within an OrganizationsProvider')
  }
  return context
}
