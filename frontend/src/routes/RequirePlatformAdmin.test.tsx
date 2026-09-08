import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { RequirePlatformAdmin } from './RequirePlatformAdmin'

vi.mock('../context/AuthContext', () => ({ useAuth: vi.fn() }))

import { useAuth } from '../context/AuthContext'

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

function renderGuard() {
  return render(
    <MemoryRouter initialEntries={['/admin/clients']}>
      <Routes>
        <Route path="/" element={<div>Root Page</div>} />
        <Route element={<RequirePlatformAdmin />}>
          <Route path="/admin/clients" element={<div>Admin Clients Page</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

describe('RequirePlatformAdmin -- protects the admin client-management route tree', () => {
  it('a CLIENT is redirected away from /admin/clients -- key regression: org role/ownership never grants this', () => {
    mockAuth('CLIENT')

    renderGuard()

    expect(screen.queryByText('Admin Clients Page')).not.toBeInTheDocument()
    expect(screen.getByText('Root Page')).toBeInTheDocument()
  })

  it('a platform ADMIN can reach /admin/clients', () => {
    mockAuth('ADMIN')

    renderGuard()

    expect(screen.getByText('Admin Clients Page')).toBeInTheDocument()
  })

  it('renders nothing while platformRole is still loading, never a flash of either page', () => {
    mockAuth(null, true)

    renderGuard()

    expect(screen.queryByText('Admin Clients Page')).not.toBeInTheDocument()
    expect(screen.queryByText('Root Page')).not.toBeInTheDocument()
  })
})
