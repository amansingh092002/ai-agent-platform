import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { OrganizationGate } from './OrganizationGate'

vi.mock('../hooks/useCurrentOrganization', () => ({
  useCurrentOrganization: vi.fn(),
}))

import { useCurrentOrganization } from '../hooks/useCurrentOrganization'

function renderGate() {
  return render(
    <MemoryRouter initialEntries={['/organizations/org-1']}>
      <Routes>
        <Route element={<OrganizationGate />}>
          <Route path="/organizations/:organizationId" element={<div>Organization Content</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

describe('OrganizationGate', () => {
  it('shows a loading state while the organization list is still loading', () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({
      organizationId: 'org-1',
      organization: undefined,
      isLoading: true,
    })

    renderGate()

    expect(screen.getByText(/loading organization/i)).toBeInTheDocument()
    expect(screen.queryByText('Organization Content')).not.toBeInTheDocument()
  })

  it('shows a not-found state when the id does not match any organization the user belongs to', () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({
      organizationId: 'org-1',
      organization: undefined,
      isLoading: false,
    })

    renderGate()

    expect(screen.getByText(/organization not found/i)).toBeInTheDocument()
    expect(screen.queryByText('Organization Content')).not.toBeInTheDocument()
  })

  it('renders the routed content once the organization is resolved', () => {
    vi.mocked(useCurrentOrganization).mockReturnValue({
      organizationId: 'org-1',
      organization: {
        id: 'org-1',
        name: 'Acme',
        slug: 'acme',
        status: 'ACTIVE',
        createdAt: '2026-01-01T00:00:00',
        updatedAt: '2026-01-01T00:00:00',
      },
      isLoading: false,
    })

    renderGate()

    expect(screen.getByText('Organization Content')).toBeInTheDocument()
  })
})
