import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { organizationsApi } from '../../api/organizations'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Modal } from '../../components/ui/Modal'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import { formatDate } from '../../utils/formatters'
import type { OrganizationMemberResponse, SystemRoleResponse } from '../../types/organization'
import styles from './SettingsTabs.module.css'

export function MembersSettingsTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { hasPermission } = useUiMode()
  // ORGANIZATION_DELETE is OWNER-exclusive (see UiModeContext's own reasoning for
  // ORGANIZATION_MANAGE) -- used only to decide whether OWNER appears as an assignable role
  // option; the backend independently re-checks this exact escalation on every request regardless.
  const canAssignOwner = hasPermission('ORGANIZATION_DELETE')

  const { data: members, isLoading, error, reload } = useAsync(() => organizationsApi.listMembers(organizationId), [organizationId])
  const { data: roles } = useAsync(() => organizationsApi.listAssignableRoles(organizationId), [organizationId])
  const assignableRoles = (roles ?? []).filter((role) => canAssignOwner || role.name !== 'OWNER')

  const [isAddOpen, setIsAddOpen] = useState(false)
  const [rowError, setRowError] = useState<string | null>(null)
  const [busyMemberId, setBusyMemberId] = useState<string | null>(null)
  const [removeTarget, setRemoveTarget] = useState<OrganizationMemberResponse | null>(null)

  async function handleChangeRole(member: OrganizationMemberResponse, roleId: string) {
    setRowError(null)
    setBusyMemberId(member.id)
    try {
      await organizationsApi.updateMemberRole(organizationId, member.id, { roleId })
      reload()
    } catch (error) {
      setRowError(toFriendlyError(error).message)
    } finally {
      setBusyMemberId(null)
    }
  }

  async function handleRemove(member: OrganizationMemberResponse) {
    setRowError(null)
    setBusyMemberId(member.id)
    try {
      await organizationsApi.removeMember(organizationId, member.id)
      reload()
    } catch (error) {
      setRowError(toFriendlyError(error).message)
    } finally {
      setBusyMemberId(null)
      setRemoveTarget(null)
    }
  }

  return (
    <Card
      title="Members"
      actions={canManage ? <Button onClick={() => setIsAddOpen(true)}>Add member</Button> : undefined}
    >
      {rowError && <p className={styles.error}>{rowError}</p>}

      <AsyncBoundary data={members} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading members...">
        {(memberList) => (
          <div className={styles.tableScroll}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>User ID</th>
                  <th>Role</th>
                  <th>Status</th>
                  <th>Joined</th>
                  {canManage && <th></th>}
                </tr>
              </thead>
              <tbody>
                {memberList.map((member) => (
                  <tr key={member.id}>
                    <td>{member.userId}</td>
                    <td>
                      {canManage ? (
                        <RoleSelect
                          value={member.roleId}
                          roles={
                            // a role this member already holds always stays selectable, even if
                            // it wouldn't otherwise be offered (e.g. viewing OWNER as a non-owner)
                            assignableRoles.some((role) => role.id === member.roleId) || !roles
                              ? assignableRoles
                              : [...assignableRoles, { id: member.roleId, name: member.roleName as SystemRoleResponse['name'] }]
                          }
                          disabled={busyMemberId === member.id}
                          onChange={(roleId) => handleChangeRole(member, roleId)}
                        />
                      ) : (
                        member.roleName
                      )}
                    </td>
                    <td>
                      <Badge>{member.status}</Badge>
                    </td>
                    <td>{formatDate(member.createdAt)}</td>
                    {canManage && (
                      <td className={styles.tableActions}>
                        <Button variant="ghost" disabled={busyMemberId === member.id} onClick={() => setRemoveTarget(member)}>
                          Remove
                        </Button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </AsyncBoundary>

      {isAddOpen && (
        <AddMemberModal
          organizationId={organizationId}
          roles={assignableRoles}
          onClose={() => setIsAddOpen(false)}
          onAdded={() => {
            setIsAddOpen(false)
            reload()
          }}
        />
      )}

      {removeTarget && (
        <ConfirmDialog
          title="Remove member"
          description="Remove this member from the organization?"
          confirmLabel="Remove"
          tone="danger"
          onConfirm={() => handleRemove(removeTarget)}
          onCancel={() => setRemoveTarget(null)}
        />
      )}
    </Card>
  )
}

function RoleSelect({
  value,
  roles,
  disabled,
  onChange,
}: {
  value: string
  roles: SystemRoleResponse[]
  disabled?: boolean
  onChange: (roleId: string) => void
}) {
  return (
    <Select value={value} disabled={disabled} onChange={(e) => onChange(e.target.value)}>
      {roles.map((role) => (
        <option key={role.id} value={role.id}>
          {role.name}
        </option>
      ))}
    </Select>
  )
}

function AddMemberModal({
  organizationId,
  roles,
  onClose,
  onAdded,
}: {
  organizationId: string
  roles: SystemRoleResponse[]
  onClose: () => void
  onAdded: () => void
}) {
  const [email, setEmail] = useState('')
  const [roleId, setRoleId] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  // Defaults to MEMBER once the role list loads, rather than leaving the picker on OWNER/ADMIN --
  // MEMBER/VIEWER are the roles this flow exists to make easy to assign (see the task's own intent).
  useEffect(() => {
    if (roleId || roles.length === 0) {
      return
    }
    setRoleId(roles.find((role) => role.name === 'MEMBER')?.id ?? roles[0].id)
  }, [roles, roleId])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)

    const trimmedEmail = email.trim()
    if (!trimmedEmail) {
      setSubmitError('Enter an email address.')
      return
    }
    if (!roleId) {
      setSubmitError('Choose a role.')
      return
    }

    setIsSubmitting(true)
    try {
      const candidate = await organizationsApi.findMemberCandidateByEmail(organizationId, trimmedEmail)
      await organizationsApi.addMember(organizationId, { userId: candidate.userId, roleId })
      onAdded()
    } catch (error) {
      const friendly = toFriendlyError(error)
      if (friendly.status === 404) {
        setSubmitError('No account found with that email address. Ask them to create an account first, then try again.')
      } else {
        setSubmitError(friendly.message)
      }
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Modal title="Add member" onClose={onClose}>
      <form onSubmit={handleSubmit} className={styles.form}>
        {submitError && <p className={styles.error}>{submitError}</p>}

        <FormField label="Email" htmlFor="memberEmail" hint="They must already have an account on this platform.">
          <Input
            id="memberEmail"
            type="email"
            autoFocus
            placeholder="teammate@example.com"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </FormField>

        <FormField label="Role" htmlFor="memberRole">
          <Select id="memberRole" required value={roleId} onChange={(e) => setRoleId(e.target.value)}>
            {roles.length === 0 && <option value="">Loading roles...</option>}
            {roles.map((role) => (
              <option key={role.id} value={role.id}>
                {role.name}
              </option>
            ))}
          </Select>
        </FormField>

        <div className={styles.formActions}>
          <Button type="button" variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" isLoading={isSubmitting}>
            Add member
          </Button>
        </div>
      </form>
    </Modal>
  )
}
