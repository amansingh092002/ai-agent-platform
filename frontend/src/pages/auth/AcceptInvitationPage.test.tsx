import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AxiosError, AxiosHeaders } from 'axios'
import { AcceptInvitationPage } from './AcceptInvitationPage'

vi.mock('../../api/auth', () => ({ authApi: { acceptInvitation: vi.fn() } }))

import { authApi } from '../../api/auth'

beforeEach(() => {
  vi.clearAllMocks()
})

function axiosErrorWithStatus(status: number, message?: string): AxiosError {
  const error = new AxiosError('Request failed', String(status))
  error.response = {
    status,
    data: message ? { message, status, errorCode: null, timestamp: '' } : {},
    statusText: '',
    headers: new AxiosHeaders(),
    config: { headers: new AxiosHeaders() },
  }
  return error
}

function renderPage(initialEntry = '/accept-invitation?token=raw-token-123') {
  return render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <Routes>
        <Route path="/accept-invitation" element={<AcceptInvitationPage />} />
        <Route path="/login" element={<div>Login Page</div>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('AcceptInvitationPage -- client sets their own password, admin never sees it', () => {
  it('submits the token from the URL and the chosen password, then redirects to login', async () => {
    vi.mocked(authApi.acceptInvitation).mockResolvedValue({ message: 'Account activated.' })
    const user = userEvent.setup()

    renderPage()

    await user.type(screen.getByLabelText('Password'), 'a-strong-password')
    await user.type(screen.getByLabelText('Confirm password'), 'a-strong-password')
    await user.click(screen.getByRole('button', { name: 'Activate account' }))

    await waitFor(() =>
      expect(authApi.acceptInvitation).toHaveBeenCalledWith({ token: 'raw-token-123', password: 'a-strong-password' }),
    )
    expect(await screen.findByText(/Account activated/)).toBeInTheDocument()
  })

  it('rejects a password/confirmation mismatch without calling the API', async () => {
    const user = userEvent.setup()
    renderPage()

    await user.type(screen.getByLabelText('Password'), 'a-strong-password')
    await user.type(screen.getByLabelText('Confirm password'), 'different-password')
    await user.click(screen.getByRole('button', { name: 'Activate account' }))

    expect(await screen.findByText('Passwords do not match.')).toBeInTheDocument()
    expect(authApi.acceptInvitation).not.toHaveBeenCalled()
  })

  it('shows a friendly error for an expired/consumed/invalid token, without ever displaying the raw token', async () => {
    vi.mocked(authApi.acceptInvitation).mockRejectedValue(
      axiosErrorWithStatus(400, 'This invitation link is invalid or has expired.'),
    )
    const user = userEvent.setup()

    renderPage()

    await user.type(screen.getByLabelText('Password'), 'a-strong-password')
    await user.type(screen.getByLabelText('Confirm password'), 'a-strong-password')
    await user.click(screen.getByRole('button', { name: 'Activate account' }))

    expect(await screen.findByText('This invitation link is invalid or has expired.')).toBeInTheDocument()
    expect(screen.queryByText('raw-token-123')).not.toBeInTheDocument()
  })
})
