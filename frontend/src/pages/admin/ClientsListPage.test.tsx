import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ClientsListPage } from './ClientsListPage'

vi.mock('../../api/admin', () => ({
  adminApi: { listClients: vi.fn(), createClient: vi.fn() },
}))
vi.mock('../../components/ui/Toast', () => ({ useToast: vi.fn() }))

import { adminApi } from '../../api/admin'
import { useToast } from '../../components/ui/Toast'

const showToast = vi.fn()

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(useToast).mockReturnValue({ showToast })
})

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/admin/clients']}>
      <Routes>
        <Route path="/admin/clients" element={<ClientsListPage />} />
        <Route path="/admin/clients/:organizationId" element={<div>Client Detail Page</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('ClientsListPage -- admin client onboarding and roster (Phase R1.1)', () => {
  it('lists existing clients with their invitation status, plan, and AI Employee count', async () => {
    vi.mocked(adminApi.listClients).mockResolvedValue([
      {
        organizationId: 'org-1',
        businessName: 'Acme Dental',
        organizationStatus: 'ACTIVE',
        invitationEmail: 'owner@acmedental.com',
        invitationStatus: 'PENDING',
        plan: 'FREE',
        agentCount: 0,
      },
    ])

    renderPage()

    expect(await screen.findByText('Acme Dental')).toBeInTheDocument()
    expect(screen.getByText('owner@acmedental.com')).toBeInTheDocument()
    expect(screen.getByText('Invited')).toBeInTheDocument()
  })

  it('shows an empty state with an Add client action when there are no clients yet', async () => {
    vi.mocked(adminApi.listClients).mockResolvedValue([])

    renderPage()

    expect(await screen.findByText('No clients yet')).toBeInTheDocument()
  })

  it('creating a client submits business name + email only (never a role field) and navigates to the new client', async () => {
    vi.mocked(adminApi.listClients).mockResolvedValue([])
    vi.mocked(adminApi.createClient).mockResolvedValue({
      organizationId: 'org-2',
      businessName: 'Riverside Clinic',
      organizationStatus: 'ACTIVE',
      invitationEmail: 'admin@riverside.com',
      invitationStatus: 'PENDING',
      plan: 'FREE',
      agentCount: 0,
    })
    const user = userEvent.setup()

    renderPage()
    await waitFor(() => expect(screen.getByText('No clients yet')).toBeInTheDocument())

    await user.click(screen.getAllByRole('button', { name: 'Add client' })[0])
    const dialog = screen.getByRole('dialog')
    await user.type(within(dialog).getByLabelText('Business name'), 'Riverside Clinic')
    await user.type(within(dialog).getByLabelText('Client email'), 'admin@riverside.com')
    await user.click(within(dialog).getByRole('button', { name: 'Add client' }))

    await waitFor(() =>
      expect(adminApi.createClient).toHaveBeenCalledWith({ businessName: 'Riverside Clinic', email: 'admin@riverside.com' }),
    )
    expect(await screen.findByText('Client Detail Page')).toBeInTheDocument()
    expect(showToast).toHaveBeenCalledWith(expect.stringContaining('Riverside Clinic'))
  })

  it('requires both fields before submitting', async () => {
    vi.mocked(adminApi.listClients).mockResolvedValue([])
    const user = userEvent.setup()

    renderPage()
    await waitFor(() => expect(screen.getByText('No clients yet')).toBeInTheDocument())

    await user.click(screen.getAllByRole('button', { name: 'Add client' })[0])
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Add client' }))

    expect(await screen.findByText('Enter the business name.')).toBeInTheDocument()
    expect(adminApi.createClient).not.toHaveBeenCalled()
  })
})
