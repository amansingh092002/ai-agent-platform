import { useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { organizationsApi } from '../../api/organizations'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Modal } from '../../components/ui/Modal'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Select } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import { formatDate } from '../../utils/formatters'
import { collectKnownRoles, CUSTOM_ROLE_OPTION } from '../../utils/roles'
import type { OrganizationMemberResponse } from '../../types/organization'
import styles from './SettingsTabs.module.css'

export function MembersSettingsTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: members, isLoading, error, reload } = useAsync(() => organizationsApi.listMembers(organizationId), [organizationId])
  const [isAddOpen, setIsAddOpen] = useState(false)
  const [rowError, setRowError] = useState<string | null>(null)
  const [busyMemberId, setBusyMemberId] = useState<string | null>(null)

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
    if (!window.confirm(`Remove this member from the organization?`)) {
      return
    }
    setRowError(null)
    setBusyMemberId(member.id)
    try {
      await organizationsApi.removeMember(organizationId, member.id)
      reload()
    } catch (error) {
      setRowError(toFriendlyError(error).message)
    } finally {
      setBusyMemberId(null)
    }
  }

  return (
    <Card
      title="Members"
      actions={canManage ? <Button onClick={() => setIsAddOpen(true)}>Add member</Button> : undefined}
    >
      {rowError && <p className={styles.error}>{rowError}</p>}

      <AsyncBoundary data={members} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading members...">
        {(memberList) => {
          const knownRoles = collectKnownRoles(memberList)
          return (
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
                            knownRoles={knownRoles}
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
                          <Button variant="ghost" disabled={busyMemberId === member.id} onClick={() => handleRemove(member)}>
                            Remove
                          </Button>
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )
        }}
      </AsyncBoundary>

      {isAddOpen && members && (
        <AddMemberModal
          organizationId={organizationId}
          knownRoles={collectKnownRoles(members)}
          onClose={() => setIsAddOpen(false)}
          onAdded={() => {
            setIsAddOpen(false)
            reload()
          }}
        />
      )}
    </Card>
  )
}

function RoleSelect({
  value,
  knownRoles,
  disabled,
  onChange,
}: {
  value: string
  knownRoles: { roleId: string; roleName: string }[]
  disabled?: boolean
  onChange: (roleId: string) => void
}) {
  return (
    <Select
      value={value}
      disabled={disabled}
      onChange={(e) => {
        if (e.target.value === CUSTOM_ROLE_OPTION) {
          const roleId = window.prompt('Enter the role ID (UUID) to assign:')
          if (roleId) {
            onChange(roleId.trim())
          }
          return
        }
        onChange(e.target.value)
      }}
    >
      {knownRoles.map((role) => (
        <option key={role.roleId} value={role.roleId}>
          {role.roleName}
        </option>
      ))}
      <option value={CUSTOM_ROLE_OPTION}>Custom role ID...</option>
    </Select>
  )
}

function AddMemberModal({
  organizationId,
  knownRoles,
  onClose,
  onAdded,
}: {
  organizationId: string
  knownRoles: { roleId: string; roleName: string }[]
  onClose: () => void
  onAdded: () => void
}) {
  const [userId, setUserId] = useState('')
  const [roleId, setRoleId] = useState(knownRoles[0]?.roleId ?? '')
  const [customRoleId, setCustomRoleId] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  const isUsingCustomRole = roleId === CUSTOM_ROLE_OPTION

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    const resolvedRoleId = isUsingCustomRole ? customRoleId.trim() : roleId
    if (!resolvedRoleId) {
      setSubmitError('Choose a role or enter a role ID.')
      return
    }
    setIsSubmitting(true)
    try {
      await organizationsApi.addMember(organizationId, { userId: Number(userId), roleId: resolvedRoleId })
      onAdded()
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Modal title="Add member" onClose={onClose}>
      <form onSubmit={handleSubmit} className={styles.form}>
        {submitError && <p className={styles.error}>{submitError}</p>}

        <FormField
          label="User ID"
          htmlFor="memberUserId"
          hint="The platform's internal numeric user ID for the person you want to add -- ask them for it, or find it in their account settings."
        >
          <Input
            id="memberUserId"
            type="number"
            required
            min={1}
            value={userId}
            onChange={(e) => setUserId(e.target.value)}
          />
        </FormField>

        <FormField label="Role" htmlFor="memberRole">
          <Select id="memberRole" value={roleId} onChange={(e) => setRoleId(e.target.value)}>
            {knownRoles.map((role) => (
              <option key={role.roleId} value={role.roleId}>
                {role.roleName}
              </option>
            ))}
            <option value={CUSTOM_ROLE_OPTION}>Custom role ID...</option>
          </Select>
        </FormField>

        {isUsingCustomRole && (
          <FormField label="Role ID" htmlFor="customRoleId">
            <Input id="customRoleId" required value={customRoleId} onChange={(e) => setCustomRoleId(e.target.value)} />
          </FormField>
        )}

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
