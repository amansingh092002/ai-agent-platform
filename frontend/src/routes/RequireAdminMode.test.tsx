import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { RequireAdminMode } from './RequireAdminMode'

vi.mock('../context/UiModeContext', () => ({
  useUiMode: vi.fn(),
}))

import { useUiMode } from '../context/UiModeContext'

function renderGuard() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1/traces']}>
      <Routes>
        <Route path="/organizations/:organizationId" element={<div>Overview Page</div>} />
        <Route element={<RequireAdminMode />}>
          <Route path="/organizations/:organizationId/traces" element={<div>Traces Page</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

describe('RequireAdminMode -- Traces/Evaluations mode gating', () => {
  it('blocks Traces in client mode -- even though TRACE_VIEW is technically held -- and redirects to overview', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'VIEWER',
      permissions: new Set(['ORGANIZATION_VIEW', 'TRACE_VIEW']),
      hasPermission: (code: string) => code === 'TRACE_VIEW' || code === 'ORGANIZATION_VIEW',
      canAccessAdmin: false,
      mode: 'client',
      isLoading: false,
      error: null,
    })

    renderGuard()

    expect(screen.queryByText('Traces Page')).not.toBeInTheDocument()
    expect(screen.getByText('Overview Page')).toBeInTheDocument()
  })

  it('allows Traces in admin mode', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: 'OWNER',
      permissions: new Set(['ORGANIZATION_VIEW', 'ORGANIZATION_MANAGE', 'TRACE_VIEW']),
      hasPermission: vi.fn(() => true),
      canAccessAdmin: true,
      mode: 'admin',
      isLoading: false,
      error: null,
    })

    renderGuard()

    expect(screen.getByText('Traces Page')).toBeInTheDocument()
  })

  it('renders nothing while the mode is still loading, never a flash of the page', () => {
    vi.mocked(useUiMode).mockReturnValue({
      roleName: null,
      permissions: new Set(),
      hasPermission: vi.fn(() => false),
      canAccessAdmin: false,
      mode: 'client',
      isLoading: true,
      error: null,
    })

    renderGuard()

    expect(screen.queryByText('Traces Page')).not.toBeInTheDocument()
    expect(screen.queryByText('Overview Page')).not.toBeInTheDocument()
  })
})
