import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useUiMode } from '../../context/UiModeContext'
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
import { ClientChannelsTab } from './ClientChannelsTab'

const ADMIN_TABS = [
  { key: 'general', label: 'General' },
  { key: 'members', label: 'Members' },
  { key: 'quota', label: 'Quota' },
  { key: 'billing', label: 'Billing' },
  { key: 'integrations', label: 'Integrations' },
  { key: 'guardrails', label: 'Guardrails' },
]

/**
 * Client mode keeps only the business-relevant surface (general info, team, billing) -- Quota,
 * Integrations, and Guardrails are engineering/config concerns for a day-to-day business operator.
 * This hides tabs, not capability: anyone who reaches these tabs by direct URL still sees exactly
 * what their real permissions allow (integration status is readable by any active member; write
 * controls stay gated on canManage below either way).
 */
const CLIENT_TABS = [
  { key: 'general', label: 'General' },
  { key: 'members', label: 'Team' },
  { key: 'channels', label: 'Channels' },
  { key: 'billing', label: 'Billing' },
]

export function OrganizationSettingsPage() {
  const { organization } = useCurrentOrganization()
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

  // Permission-based (ORGANIZATION_MANAGE), not a role-name check -- purely drives frontend-only
  // show/hide of edit controls; the backend independently re-checks every write regardless.
  const { hasPermission, mode } = useUiMode()
  const canManage = hasPermission('ORGANIZATION_MANAGE')

  const tabs = mode === 'client' ? CLIENT_TABS : ADMIN_TABS
  // Falls back to 'general' if the previously-selected tab isn't offered in the current mode
  // (e.g. an OAuth callback redirected here with ?crm=connected while in client mode).
  const effectiveTab = tabs.some((tab) => tab.key === activeTab) ? activeTab : 'general'

  if (!organization) {
    return null
  }

  return (
    <div>
      <PageHeader title="Settings" description={`Manage ${organization.name}'s details, members, and quota.`} />
      <Tabs tabs={tabs} activeKey={effectiveTab} onChange={setActiveTab} />

      {effectiveTab === 'general' && <GeneralSettingsTab organization={organization} canManage={canManage} />}
      {effectiveTab === 'members' && <MembersSettingsTab organizationId={organization.id} canManage={canManage} />}
      {effectiveTab === 'quota' && <QuotaSettingsTab organizationId={organization.id} canManage={canManage} />}
      {effectiveTab === 'billing' && <BillingTab organizationId={organization.id} canManage={canManage} />}
      {effectiveTab === 'integrations' && (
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
      {effectiveTab === 'guardrails' && <GuardrailsTab organizationId={organization.id} canManage={canManage} />}
      {effectiveTab === 'channels' && <ClientChannelsTab organizationId={organization.id} />}
    </div>
  )
}
