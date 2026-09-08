import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { RootRedirect } from './RootRedirect'

vi.mock('../context/OrganizationsContext', () => ({ useOrganizations: vi.fn() }))
vi.mock('../context/AuthContext', () => ({ useAuth: vi.fn() }))

import { useOrganizations } from '../context/OrganizationsContext'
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

function renderRedirect() {
  return render(
    <MemoryRouter initialEntries={['/']}>
      <Routes>
        <Route path="/" element={<RootRedirect />} />
        <Route path="/admin/clients" element={<div>Admin Clients Page</div>} />
        <Route path="/organizations" element={<div>Organizations List</div>} />
        <Route path="/organizations/:organizationId" element={<div>Org Overview</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('RootRedirect -- platformRole-based post-login routing (Phase R1.1, section 15/16)', () => {
  it('routes a platform ADMIN directly to the Admin Clients dashboard, regardless of their own organizations', async () => {
    mockAuth('ADMIN')
    vi.mocked(useOrganizations).mockReturnValue({
      organizations: [{ id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' }],
      isLoading: false,
      error: null,
      refresh: vi.fn(),
    })

    renderRedirect()

    expect(await screen.findByText('Admin Clients Page')).toBeInTheDocument()
  })

  it('routes a CLIENT with an organization directly into it -- unchanged pre-R1.1 behavior', async () => {
    mockAuth('CLIENT')
    vi.mocked(useOrganizations).mockReturnValue({
      organizations: [{ id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' }],
      isLoading: false,
      error: null,
      refresh: vi.fn(),
    })

    renderRedirect()

    expect(await screen.findByText('Org Overview')).toBeInTheDocument()
  })

  it('routes a CLIENT with no organizations to the organizations list', async () => {
    mockAuth('CLIENT')
    vi.mocked(useOrganizations).mockReturnValue({ organizations: [], isLoading: false, error: null, refresh: vi.fn() })

    renderRedirect()

    expect(await screen.findByText('Organizations List')).toBeInTheDocument()
  })

  it('shows a spinner, not a guess, while platformRole is still loading', () => {
    mockAuth(null, true)
    vi.mocked(useOrganizations).mockReturnValue({ organizations: [], isLoading: false, error: null, refresh: vi.fn() })

    renderRedirect()

    expect(screen.queryByText('Admin Clients Page')).not.toBeInTheDocument()
    expect(screen.queryByText('Organizations List')).not.toBeInTheDocument()
    expect(screen.getByText('Loading your workspace...')).toBeInTheDocument()
  })
})
