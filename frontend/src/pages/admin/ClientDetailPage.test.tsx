import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ClientDetailPage } from './ClientDetailPage'

vi.mock('../../api/admin', () => ({ adminApi: { getClientDetail: vi.fn() } }))

import { adminApi } from '../../api/admin'

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/admin/clients/org-1']}>
      <Routes>
        <Route path="/admin/clients/:organizationId" element={<ClientDetailPage />} />
        <Route path="/organizations/:organizationId" element={<div>Org Overview Page</div>} />
        <Route path="/organizations/:organizationId/agents" element={<div>Agents Page</div>} />
        <Route path="/organizations/:organizationId/settings" element={<div>Org Settings Page</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

const DETAIL = {
  organizationId: 'org-1',
  businessName: 'Acme Dental',
  slug: 'acme-dental',
  organizationStatus: 'ACTIVE',
  invitationEmail: 'owner@acmedental.com',
  invitationStatus: 'ACCEPTED' as const,
  invitedAt: '2026-08-01T00:00:00',
  plan: 'FREE',
  agentCount: 2,
  whatsappConnected: true,
  instagramConnected: false,
  voiceConnected: false,
}

describe('ClientDetailPage -- business details, activation status, channels, and actions', () => {
  it('shows business name, client email, plan, AI Employee count, and per-channel connection status', async () => {
    vi.mocked(adminApi.getClientDetail).mockResolvedValue(DETAIL)

    renderPage()

    expect(await screen.findByText('owner@acmedental.com')).toBeInTheDocument()
    expect(screen.getAllByText('Acme Dental').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('FREE')).toBeInTheDocument()
    expect(screen.getByText('2')).toBeInTheDocument()
    expect(screen.getByText('Active')).toBeInTheDocument()
    expect(screen.getAllByText('Connected')).toHaveLength(1)
    expect(screen.getAllByText('Not connected')).toHaveLength(2)
  })

  it('"Open client" navigates the ADMIN into the client organization directly -- no credential switch/impersonation', async () => {
    vi.mocked(adminApi.getClientDetail).mockResolvedValue(DETAIL)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('owner@acmedental.com')
    await user.click(screen.getByRole('button', { name: 'Open client' }))

    expect(await screen.findByText('Org Overview Page')).toBeInTheDocument()
  })

  it('"Configure AI" navigates to the client organization\'s agents page', async () => {
    vi.mocked(adminApi.getClientDetail).mockResolvedValue(DETAIL)
    const user = userEvent.setup()

    renderPage()
    await screen.findByText('owner@acmedental.com')
    await user.click(screen.getByRole('button', { name: 'Configure AI' }))

    expect(await screen.findByText('Agents Page')).toBeInTheDocument()
  })
})
