import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { dashboardApi } from '../../api/dashboard'
import { PageHeader } from '../../components/ui/PageHeader'
import { Tabs } from '../../components/ui/Tabs'
import { GeneralSettingsTab } from './GeneralSettingsTab'
import { MembersSettingsTab } from './MembersSettingsTab'
import { QuotaSettingsTab } from './QuotaSettingsTab'
import { CalendarIntegrationTab } from './CalendarIntegrationTab'
import { CrmIntegrationTab } from './CrmIntegrationTab'
import { EmailIntegrationTab } from './EmailIntegrationTab'
import { WhatsAppIntegrationTab } from './WhatsAppIntegrationTab'
import { InstagramIntegrationTab } from './InstagramIntegrationTab'
import { VoiceIntegrationTab } from './VoiceIntegrationTab'
import { LeadIntakeTab } from './LeadIntakeTab'
import { BillingTab } from './BillingTab'
import { GuardrailsTab } from './GuardrailsTab'

const TABS = [
  { key: 'general', label: 'General' },
  { key: 'members', label: 'Members' },
  { key: 'quota', label: 'Quota' },
  { key: 'billing', label: 'Billing' },
  { key: 'integrations', label: 'Integrations' },
  { key: 'guardrails', label: 'Guardrails' },
]

export function OrganizationSettingsPage() {
  const { organizationId, organization } = useCurrentOrganization()
  const [searchParams] = useSearchParams()
  // The Google Calendar / HubSpot OAuth callbacks redirect back to this exact page with
  // ?googleCalendar=connected|error / ?crm=connected|error -- land on the Integrations tab so
  // that result is visible immediately, instead of the customer having to find it themselves
  // after the redirect. Stripe Checkout redirects back with ?checkout=success|cancel -- same
  // reasoning, landing on the Billing tab instead.
  const [activeTab, setActiveTab] = useState(
    searchParams.has('googleCalendar') || searchParams.has('crm') || searchParams.has('instagram')
      ? 'integrations'
      : searchParams.has('checkout')
        ? 'billing'
        : 'general',
  )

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
      {activeTab === 'billing' && <BillingTab organizationId={organization.id} canManage={canManage} />}
      {activeTab === 'integrations' && (
        <>
          <CalendarIntegrationTab organizationId={organization.id} canManage={canManage} />
          <CrmIntegrationTab organizationId={organization.id} canManage={canManage} />
          <EmailIntegrationTab organizationId={organization.id} />
          <WhatsAppIntegrationTab organizationId={organization.id} canManage={canManage} />
          <InstagramIntegrationTab organizationId={organization.id} canManage={canManage} />
          <VoiceIntegrationTab organizationId={organization.id} canManage={canManage} />
          <LeadIntakeTab organizationId={organization.id} canManage={canManage} />
        </>
      )}
      {activeTab === 'guardrails' && <GuardrailsTab organizationId={organization.id} canManage={canManage} />}
    </div>
  )
}
