import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { MembersSettingsTab } from './MembersSettingsTab'
import { organizationsApi } from '../../api/organizations'
import { useUiMode } from '../../context/UiModeContext'
import type { OrganizationMemberResponse, SystemRoleResponse } from '../../types/organization'

vi.mock('../../api/organizations', () => ({
  organizationsApi: {
    listMembers: vi.fn(),
    listAssignableRoles: vi.fn(),
    findMemberCandidateByEmail: vi.fn(),
    addMember: vi.fn(),
    updateMemberRole: vi.fn(),
    removeMember: vi.fn(),
  },
}))

vi.mock('../../context/UiModeContext', () => ({ useUiMode: vi.fn() }))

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

const ROLES: SystemRoleResponse[] = [
  { id: 'role-owner', name: 'OWNER' },
  { id: 'role-admin', name: 'ADMIN' },
  { id: 'role-member', name: 'MEMBER' },
  { id: 'role-viewer', name: 'VIEWER' },
]

const OWNER_MEMBER: OrganizationMemberResponse = {
  id: 'member-1',
  organizationId: 'org-1',
  userId: 1,
  roleId: 'role-owner',
  roleName: 'OWNER',
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00',
  updatedAt: '2026-01-01T00:00:00',
}

function mockUiMode(canAssignOwner: boolean) {
  vi.mocked(useUiMode).mockReturnValue({
    roleName: canAssignOwner ? 'OWNER' : 'ADMIN',
    permissions: new Set(),
    hasPermission: (code: string) => (code === 'ORGANIZATION_DELETE' ? canAssignOwner : true),
    canAccessAdmin: true,
    mode: 'admin',
    isLoading: false,
    error: null,
  })
}

function renderTab(canManage: boolean) {
  return render(<MembersSettingsTab organizationId="org-1" canManage={canManage} />)
}

/** Opens the "Add member" modal (disambiguating it from the same-named submit button inside, since
 * this Modal renders inline rather than unmounting the rest of the page) and returns a query
 * object scoped to the dialog for every subsequent interaction. */
async function openAddMemberModal(user: ReturnType<typeof userEvent.setup>) {
  await user.click(await screen.findByRole('button', { name: 'Add member' }))
  const dialog = await screen.findByRole('dialog')
  await waitFor(() => expect(within(dialog).getByLabelText('Role')).toBeInTheDocument())
  return within(dialog)
}

describe('MembersSettingsTab -- Add Member flow', () => {
  beforeEach(() => {
    vi.mocked(organizationsApi.listMembers).mockReset()
    vi.mocked(organizationsApi.listAssignableRoles).mockReset()
    vi.mocked(organizationsApi.findMemberCandidateByEmail).mockReset()
    vi.mocked(organizationsApi.addMember).mockReset()
    vi.mocked(organizationsApi.listMembers).mockResolvedValue([OWNER_MEMBER])
    vi.mocked(organizationsApi.listAssignableRoles).mockResolvedValue(ROLES)
    mockUiMode(true)
  })

  it('shows the Add member button and role selector only to an authorized (canManage) user', async () => {
    renderTab(true)
    expect(await screen.findByRole('button', { name: 'Add member' })).toBeInTheDocument()
  })

  it('an unauthorized (canManage=false) user sees no Add member button and no role selector', async () => {
    renderTab(false)
    await screen.findByText('OWNER')
    expect(screen.queryByRole('button', { name: 'Add member' })).not.toBeInTheDocument()
  })

  it('adding a MEMBER: looks up the email, then adds with the resolved userId and chosen role', async () => {
    vi.mocked(organizationsApi.findMemberCandidateByEmail).mockResolvedValue({ userId: 42, username: 'newperson', email: 'new@example.com' })
    vi.mocked(organizationsApi.addMember).mockResolvedValue({ ...OWNER_MEMBER, id: 'member-2', userId: 42, roleId: 'role-member', roleName: 'MEMBER' })
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)

    await user.type(dialog.getByLabelText('Email'), 'new@example.com')
    await waitFor(() => expect(dialog.getByLabelText('Role')).toHaveValue('role-member'))
    await user.click(dialog.getByRole('button', { name: 'Add member' }))

    await waitFor(() => expect(organizationsApi.findMemberCandidateByEmail).toHaveBeenCalledWith('org-1', 'new@example.com'))
    await waitFor(() =>
      expect(organizationsApi.addMember).toHaveBeenCalledWith('org-1', { userId: 42, roleId: 'role-member' }),
    )
    // the member list is refreshed after a successful add
    await waitFor(() => expect(organizationsApi.listMembers).toHaveBeenCalledTimes(2))
  })

  it('adding a VIEWER: selecting the Viewer role sends its roleId', async () => {
    vi.mocked(organizationsApi.findMemberCandidateByEmail).mockResolvedValue({ userId: 43, username: 'vieweronly', email: 'viewer@example.com' })
    vi.mocked(organizationsApi.addMember).mockResolvedValue({ ...OWNER_MEMBER, id: 'member-3', userId: 43, roleId: 'role-viewer', roleName: 'VIEWER' })
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)

    await user.type(dialog.getByLabelText('Email'), 'viewer@example.com')
    await user.selectOptions(dialog.getByLabelText('Role'), 'role-viewer')
    await user.click(dialog.getByRole('button', { name: 'Add member' }))

    await waitFor(() =>
      expect(organizationsApi.addMember).toHaveBeenCalledWith('org-1', { userId: 43, roleId: 'role-viewer' }),
    )
  })

  it('shows a friendly message, not a raw 404, when no account exists for the entered email', async () => {
    vi.mocked(organizationsApi.findMemberCandidateByEmail).mockRejectedValue(axiosErrorWithStatus(404))
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)
    await user.type(dialog.getByLabelText('Email'), 'nobody@example.com')
    await user.click(dialog.getByRole('button', { name: 'Add member' }))

    expect(
      await dialog.findByText('No account found with that email address. Ask them to create an account first, then try again.'),
    ).toBeInTheDocument()
    expect(organizationsApi.addMember).not.toHaveBeenCalled()
  })

  it('validates a blank email client-side without calling the API', async () => {
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)
    await user.click(dialog.getByRole('button', { name: 'Add member' }))

    expect(await dialog.findByText('Enter an email address.')).toBeInTheDocument()
    expect(organizationsApi.findMemberCandidateByEmail).not.toHaveBeenCalled()
  })

  it('shows a friendly forbidden message when the caller lacks MEMBER_MANAGE server-side', async () => {
    vi.mocked(organizationsApi.findMemberCandidateByEmail).mockRejectedValue(axiosErrorWithStatus(403))
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)
    await user.type(dialog.getByLabelText('Email'), 'someone@example.com')
    await user.click(dialog.getByRole('button', { name: 'Add member' }))

    expect(await dialog.findByText("You don't have permission to perform this action.")).toBeInTheDocument()
  })

  it('hides OWNER from the role selector for a caller who cannot assign it (no ORGANIZATION_DELETE)', async () => {
    mockUiMode(false)
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)

    const options = dialog.getAllByRole('option').map((o) => o.textContent)
    expect(options).not.toContain('OWNER')
    expect(options).toContain('MEMBER')
    expect(options).toContain('VIEWER')
  })

  it('offers OWNER in the role selector for a caller who can assign it (holds ORGANIZATION_DELETE)', async () => {
    mockUiMode(true)
    const user = userEvent.setup()

    renderTab(true)
    const dialog = await openAddMemberModal(user)

    const options = dialog.getAllByRole('option').map((o) => o.textContent)
    expect(options).toContain('OWNER')
  })
})
