import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { Topbar } from './Topbar'

vi.mock('../../context/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../../context/OrganizationsContext', () => ({ useOrganizations: vi.fn() }))

import { useAuth } from '../../context/AuthContext'
import { useOrganizations } from '../../context/OrganizationsContext'

const logout = vi.fn()

function renderTopbar() {
  vi.mocked(useAuth).mockReturnValue({
    isAuthenticated: true,
    user: { id: 'user-1', label: 'ada@example.com' },
    platformRole: 'CLIENT',
    isPlatformRoleLoading: false,
    login: vi.fn(),
    register: vi.fn(),
    logout,
  })
  vi.mocked(useOrganizations).mockReturnValue({
    organizations: [
      { id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' },
      { id: 'org-2', name: 'Beta Co', slug: 'beta-co', status: 'ACTIVE', createdAt: '', updatedAt: '' },
    ],
    isLoading: false,
    error: null,
    refresh: vi.fn(),
  })

  return render(
    <MemoryRouter initialEntries={['/organizations/org-1']}>
      <Routes>
        <Route path="/organizations/:organizationId" element={<Topbar onOpenMobileNav={vi.fn()} />} />
        <Route path="/organizations" element={<div>Organizations List Page</div>} />
        <Route path="/login" element={<div>Login Page</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('Topbar', () => {
  it('shows the current organization name and the user label', () => {
    renderTopbar()

    expect(screen.getByText('Acme')).toBeInTheDocument()
    expect(screen.getByText('ada@example.com')).toBeInTheDocument()
  })

  it('opens the organization switcher and lists every organization plus "Manage organizations"', async () => {
    const user = userEvent.setup()
    renderTopbar()

    await user.click(screen.getByText('Acme'))

    expect(screen.getByRole('menuitem', { name: 'Acme' })).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: 'Beta Co' })).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: 'Manage organizations' })).toBeInTheDocument()
  })

  it('navigates to the organizations list when "Manage organizations" is chosen', async () => {
    const user = userEvent.setup()
    renderTopbar()

    await user.click(screen.getByText('Acme'))
    await user.click(screen.getByRole('menuitem', { name: 'Manage organizations' }))

    expect(await screen.findByText('Organizations List Page')).toBeInTheDocument()
  })

  it('logs out and redirects to login when the logout button is clicked', async () => {
    logout.mockResolvedValue(undefined)
    const user = userEvent.setup()
    renderTopbar()

    await user.click(screen.getByRole('button', { name: 'Log out' }))

    expect(logout).toHaveBeenCalled()
    expect(await screen.findByText('Login Page')).toBeInTheDocument()
  })

  it('calls onOpenMobileNav when the mobile menu button is clicked', async () => {
    const onOpenMobileNav = vi.fn()
    vi.mocked(useAuth).mockReturnValue({
      isAuthenticated: true,
      user: { id: 'user-1', label: 'ada@example.com' },
      platformRole: 'CLIENT',
      isPlatformRoleLoading: false,
      login: vi.fn(),
      register: vi.fn(),
      logout,
    })
    vi.mocked(useOrganizations).mockReturnValue({
      organizations: [{ id: 'org-1', name: 'Acme', slug: 'acme', status: 'ACTIVE', createdAt: '', updatedAt: '' }],
      isLoading: false,
      error: null,
      refresh: vi.fn(),
    })
    const user = userEvent.setup()

    render(
      <MemoryRouter initialEntries={['/organizations/org-1']}>
        <Routes>
          <Route path="/organizations/:organizationId" element={<Topbar onOpenMobileNav={onOpenMobileNav} />} />
        </Routes>
      </MemoryRouter>,
    )

    await user.click(screen.getByRole('button', { name: 'Open navigation' }))
    expect(onOpenMobileNav).toHaveBeenCalled()
  })
})
