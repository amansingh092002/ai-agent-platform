import { describe, it, expect, vi, beforeEach } from 'vitest'
import { renderHook, render, screen, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { UiModeProvider, useUiMode } from './UiModeContext'
import { organizationsApi } from '../api/organizations'
import { useAuth } from './AuthContext'

vi.mock('../api/organizations', () => ({
  organizationsApi: {
    getMyMembership: vi.fn(),
  },
}))

vi.mock('./AuthContext', () => ({
  useAuth: vi.fn(),
}))

function mockAuth(platformRole: 'ADMIN' | 'CLIENT' | null, isPlatformRoleLoading = false) {
  vi.mocked(useAuth).mockReturnValue({
    isAuthenticated: true,
    user: null,
    platformRole,
    isPlatformRoleLoading,
    login: vi.fn(),
    register: vi.fn(),
    logout: vi.fn(),
  })
}

function wrapper(organizationId: string) {
  return function Wrapper({ children }: { children: ReactNode }) {
    return <UiModeProvider organizationId={organizationId}>{children}</UiModeProvider>
  }
}

function OrgSwitchProbe() {
  const { roleName, canAccessAdmin, isLoading } = useUiMode()
  return <div data-testid="probe">{isLoading ? 'loading' : `${roleName}:${canAccessAdmin}`}</div>
}

function Harness({ organizationId }: { organizationId: string }) {
  return (
    <UiModeProvider organizationId={organizationId}>
      <OrgSwitchProbe />
    </UiModeProvider>
  )
}

describe('UiModeContext -- platformRole-derived mode (Phase R1.1)', () => {
  beforeEach(() => {
    vi.mocked(organizationsApi.getMyMembership).mockReset()
  })

  it('an ADMIN platform user always gets admin mode, regardless of their organization role', async () => {
    mockAuth('ADMIN')
    vi.mocked(organizationsApi.getMyMembership).mockResolvedValue({
      organizationId: 'org-1',
      userId: 1,
      roleId: 'role-1',
      roleName: 'ADMIN',
      permissions: ['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE'],
    })

    const { result } = renderHook(() => useUiMode(), { wrapper: wrapper('org-1') })
    await waitFor(() => expect(result.current.isLoading).toBe(false))

    expect(result.current.mode).toBe('admin')
    expect(result.current.canAccessAdmin).toBe(true)
  })

  it('a CLIENT who is the OWNER of their own organization still gets client mode -- key regression (section 20)', async () => {
    mockAuth('CLIENT')
    vi.mocked(organizationsApi.getMyMembership).mockResolvedValue({
      organizationId: 'org-1',
      userId: 2,
      roleId: 'role-owner',
      roleName: 'OWNER',
      permissions: ['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'ORGANIZATION_DELETE', 'MEMBER_MANAGE'],
    })

    const { result } = renderHook(() => useUiMode(), { wrapper: wrapper('org-1') })
    await waitFor(() => expect(result.current.isLoading).toBe(false))

    // even though this user holds every organization permission there is, including the one R1
    // used to key off of (ORGANIZATION_MANAGE) -- platformRole alone decides the mode now.
    expect(result.current.mode).toBe('client')
    expect(result.current.canAccessAdmin).toBe(false)
    expect(result.current.hasPermission('ORGANIZATION_MANAGE')).toBe(true)
  })

  it('a CLIENT who is only a VIEWER of their organization gets client mode, same as any other CLIENT', async () => {
    mockAuth('CLIENT')
    vi.mocked(organizationsApi.getMyMembership).mockResolvedValue({
      organizationId: 'org-1',
      userId: 3,
      roleId: 'role-viewer',
      roleName: 'VIEWER',
      permissions: ['ORGANIZATION_VIEW'],
    })

    const { result } = renderHook(() => useUiMode(), { wrapper: wrapper('org-1') })
    await waitFor(() => expect(result.current.isLoading).toBe(false))

    expect(result.current.mode).toBe('client')
  })

  it('there is no setMode -- mode is derived, never a user choice', async () => {
    mockAuth('ADMIN')
    vi.mocked(organizationsApi.getMyMembership).mockResolvedValue({
      organizationId: 'org-1',
      userId: 1,
      roleId: 'role-1',
      roleName: 'ADMIN',
      permissions: [],
    })

    const { result } = renderHook(() => useUiMode(), { wrapper: wrapper('org-1') })
    await waitFor(() => expect(result.current.isLoading).toBe(false))

    expect('setMode' in result.current).toBe(false)
  })

  it('re-resolves organization-scoped permissions (but never platformRole/mode) when organizationId changes', async () => {
    mockAuth('CLIENT')
    vi.mocked(organizationsApi.getMyMembership).mockImplementation((organizationId: string) =>
      Promise.resolve(
        organizationId === 'org-1'
          ? { organizationId, userId: 1, roleId: 'r1', roleName: 'OWNER', permissions: ['ORGANIZATION_MANAGE'] }
          : { organizationId, userId: 1, roleId: 'r2', roleName: 'VIEWER', permissions: ['ORGANIZATION_VIEW'] },
      ),
    )

    const { rerender } = render(<Harness organizationId="org-1" />)
    await waitFor(() => expect(screen.getByText('OWNER:false')).toBeInTheDocument())

    rerender(<Harness organizationId="org-2" />)
    await waitFor(() => expect(screen.getByText('VIEWER:false')).toBeInTheDocument())
  })
})
