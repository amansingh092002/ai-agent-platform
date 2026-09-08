import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { RequirePermission } from './RequirePermission'

vi.mock('../context/UiModeContext', () => ({
  useUiMode: vi.fn(),
}))

import { useUiMode } from '../context/UiModeContext'

function renderGuard(permission: string) {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/journeys/new']}>
      <Routes>
        <Route path="/organizations/:organizationId" element={<div>Overview Page</div>} />
        <Route element={<RequirePermission permission={permission} />}>
          <Route path="/organizations/:organizationId/journeys/new" element={<div>Journey Form</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

describe('RequirePermission -- route protection', () => {
  it('renders nothing while the permission set is still loading, never the guarded page', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: null,
      permissions: new Set(),
      hasPermission: vi.fn(() => false),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: true,
      error: null,
    })

    renderGuard('JOURNEY_MANAGE')

    expect(screen.queryByText('Journey Form')).not.toBeInTheDocument()
    expect(screen.queryByText('Overview Page')).not.toBeInTheDocument()
  })

  it('redirects to the organization overview when the caller lacks the required permission -- direct URL access cannot bypass this', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'VIEWER',
      permissions: new Set(['ORGANIZATION_VIEW', 'JOURNEY_VIEW']),
      hasPermission: (code: string) => code === 'ORGANIZATION_VIEW' || code === 'JOURNEY_VIEW',
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })

    renderGuard('JOURNEY_MANAGE')

    expect(screen.queryByText('Journey Form')).not.toBeInTheDocument()
    expect(screen.getByText('Overview Page')).toBeInTheDocument()
  })

  it('renders the guarded page once the caller is confirmed to hold the required permission', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'ADMIN',
      permissions: new Set(['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'JOURNEY_VIEW', 'JOURNEY_MANAGE']),
      hasPermission: (code: string) => ['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'JOURNEY_VIEW', 'JOURNEY_MANAGE'].includes(code),
      canAccessAdmin: true,
      mode: 'admin',
      isLoading: false,
      error: null,
    })

    renderGuard('JOURNEY_MANAGE')

    expect(screen.getByText('Journey Form')).toBeInTheDocument()
  })
})
