import { useState } from 'react'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { dashboardApi } from '../../api/dashboard'
import { PageHeader } from '../../components/ui/PageHeader'
import { Tabs } from '../../components/ui/Tabs'
import { GeneralSettingsTab } from './GeneralSettingsTab'
import { MembersSettingsTab } from './MembersSettingsTab'
import { QuotaSettingsTab } from './QuotaSettingsTab'

const TABS = [
  { key: 'general', label: 'General' },
  { key: 'members', label: 'Members' },
  { key: 'quota', label: 'Quota' },
]

export function OrganizationSettingsPage() {
  const { organizationId, organization } = useCurrentOrganization()
  const [activeTab, setActiveTab] = useState('general')

  // currentUserRole isn't exposed by GET /api/organizations/{id}, only by the dashboard overview
  // -- reused here rather than adding a new backend endpoint, purely to drive frontend-only
  // show/hide of edit controls (the backend independently re-checks every write regardless).
  const { data: overview } = useAsync(() => dashboardApi.overview(organizationId!), [organizationId])
  const canManage = overview?.currentUserRole === 'OWNER' || overview?.currentUserRole === 'ADMIN'

  if (!organization) {
    return null
  }

  return (
    <div>
      <PageHeader title="Settings" description={`Manage ${organization.name}'s details, members, and quota.`} />
      <Tabs tabs={TABS} activeKey={activeTab} onChange={setActiveTab} />

      {activeTab === 'general' && <GeneralSettingsTab organization={organization} canManage={canManage} />}
      {activeTab === 'members' && <MembersSettingsTab organizationId={organization.id} canManage={canManage} />}
      {activeTab === 'quota' && <QuotaSettingsTab organizationId={organization.id} canManage={canManage} />}
    </div>
  )
}
