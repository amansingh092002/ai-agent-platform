import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import { EmailIntegrationTab } from './EmailIntegrationTab'
import { emailApi } from '../../api/email'

vi.mock('../../api/email', () => ({
  emailApi: {
    getStatus: vi.fn(),
  },
}))

function renderTab() {
  return render(<EmailIntegrationTab organizationId="org-1" />)
}

describe('EmailIntegrationTab', () => {
  beforeEach(() => {
    vi.mocked(emailApi.getStatus).mockReset()
  })

  it('shows Configured when SMTP is set up on the server', async () => {
    vi.mocked(emailApi.getStatus).mockResolvedValue({ configured: true })

    renderTab()

    expect(await screen.findByText('Configured')).toBeInTheDocument()
    expect(screen.getByText(/send_email tool can send email/)).toBeInTheDocument()
  })

  it('shows Not configured with guidance when SMTP is unset, without any Connect/Disconnect control', async () => {
    vi.mocked(emailApi.getStatus).mockResolvedValue({ configured: false })

    renderTab()

    expect(await screen.findByText('Not configured')).toBeInTheDocument()
    expect(screen.getByText(/SMTP_HOST/)).toBeInTheDocument()
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })
})
