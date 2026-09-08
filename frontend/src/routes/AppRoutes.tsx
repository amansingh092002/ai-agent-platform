import { Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './ProtectedRoute'
import { PublicOnlyRoute } from './PublicOnlyRoute'
import { OrganizationGate } from './OrganizationGate'
import { RequirePermission } from './RequirePermission'
import { RequireAdminMode } from './RequireAdminMode'
import { RequirePlatformAdmin } from './RequirePlatformAdmin'
import { RootRedirect } from './RootRedirect'
import { DashboardLayout } from '../layouts/DashboardLayout'
import { LoginPage } from '../pages/auth/LoginPage'
import { RegisterPage } from '../pages/auth/RegisterPage'
import { ForgotPasswordPage } from '../pages/auth/ForgotPasswordPage'
import { ResetPasswordPage } from '../pages/auth/ResetPasswordPage'
import { AcceptInvitationPage } from '../pages/auth/AcceptInvitationPage'
import { ClientsListPage } from '../pages/admin/ClientsListPage'
import { ClientDetailPage } from '../pages/admin/ClientDetailPage'
import { OrganizationsListPage } from '../pages/organizations/OrganizationsListPage'
import { OrganizationSettingsPage } from '../pages/organizations/OrganizationSettingsPage'
import { DashboardOverviewPage } from '../pages/DashboardOverviewPage'
import { AgentListPage } from '../pages/agents/AgentListPage'
import { AgentCreatePage } from '../pages/agents/AgentCreatePage'
import { AgentDetailPage } from '../pages/agents/AgentDetailPage'
import { AiEmployeeBuilderPage } from '../pages/agents/builder/AiEmployeeBuilderPage'
import { KnowledgeBaseListPage } from '../pages/knowledge/KnowledgeBaseListPage'
import { KnowledgeBaseDetailPage } from '../pages/knowledge/KnowledgeBaseDetailPage'
import { ConversationListPage } from '../pages/conversations/ConversationListPage'
import { ConversationDetailPage } from '../pages/conversations/ConversationDetailPage'
import { CallsListPage } from '../pages/calls/CallsListPage'
import { ApprovalsListPage } from '../pages/approvals/ApprovalsListPage'
import { AnalyticsPage } from '../pages/analytics/AnalyticsPage'
import { TracesListPage } from '../pages/traces/TracesListPage'
import { TraceDetailPage } from '../pages/traces/TraceDetailPage'
import { EvaluationDatasetsPage } from '../pages/evaluations/EvaluationDatasetsPage'
import { EvaluationDatasetDetailPage } from '../pages/evaluations/EvaluationDatasetDetailPage'
import { JourneysListPage } from '../pages/journeys/JourneysListPage'
import { JourneyFormPage } from '../pages/journeys/JourneyFormPage'
import { JourneyExecutionsPage } from '../pages/journeys/JourneyExecutionsPage'
import { JourneyExecutionDetailPage } from '../pages/journeys/JourneyExecutionDetailPage'
import { CustomersListPage } from '../pages/customers/CustomersListPage'
import { CustomerProfilePage } from '../pages/customers/CustomerProfilePage'
import { UsagePage } from '../pages/UsagePage'
import { NotFoundPage } from '../pages/NotFoundPage'

export function AppRoutes() {
  return (
    <Routes>
      <Route element={<PublicOnlyRoute />}>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route path="/accept-invitation" element={<AcceptInvitationPage />} />
      </Route>

      <Route element={<ProtectedRoute />}>
        <Route element={<DashboardLayout />}>
          <Route path="/" element={<RootRedirect />} />
          <Route path="/organizations" element={<OrganizationsListPage />} />

          <Route element={<RequirePlatformAdmin />}>
            <Route path="/admin/clients" element={<ClientsListPage />} />
            <Route path="/admin/clients/:organizationId" element={<ClientDetailPage />} />
          </Route>

          <Route element={<OrganizationGate />}>
            <Route path="/organizations/:organizationId" element={<DashboardOverviewPage />} />
            <Route path="/organizations/:organizationId/settings" element={<OrganizationSettingsPage />} />
            <Route path="/organizations/:organizationId/agents" element={<AgentListPage />} />
            <Route element={<RequirePermission permission="AGENT_MANAGE" />}>
              <Route path="/organizations/:organizationId/agents/new" element={<AgentCreatePage />} />
              <Route path="/organizations/:organizationId/agents/build" element={<AiEmployeeBuilderPage />} />
            </Route>
            <Route path="/organizations/:organizationId/agents/:agentId" element={<AgentDetailPage />} />
            <Route path="/organizations/:organizationId/knowledge-bases" element={<KnowledgeBaseListPage />} />
            <Route
              path="/organizations/:organizationId/knowledge-bases/:knowledgeBaseId"
              element={<KnowledgeBaseDetailPage />}
            />
            <Route path="/organizations/:organizationId/conversations" element={<ConversationListPage />} />
            <Route
              path="/organizations/:organizationId/conversations/:conversationId"
              element={<ConversationDetailPage />}
            />
            <Route path="/organizations/:organizationId/calls" element={<CallsListPage />} />
            <Route path="/organizations/:organizationId/usage" element={<UsagePage />} />
            <Route path="/organizations/:organizationId/approvals" element={<ApprovalsListPage />} />
            <Route path="/organizations/:organizationId/analytics" element={<AnalyticsPage />} />
            <Route element={<RequireAdminMode />}>
              <Route path="/organizations/:organizationId/traces" element={<TracesListPage />} />
              <Route path="/organizations/:organizationId/traces/:traceId" element={<TraceDetailPage />} />
              <Route path="/organizations/:organizationId/evaluations" element={<EvaluationDatasetsPage />} />
              <Route path="/organizations/:organizationId/evaluations/:datasetId" element={<EvaluationDatasetDetailPage />} />
            </Route>
            <Route path="/organizations/:organizationId/journeys" element={<JourneysListPage />} />
            <Route path="/organizations/:organizationId/journeys/executions" element={<JourneyExecutionsPage />} />
            <Route path="/organizations/:organizationId/journeys/executions/:executionId" element={<JourneyExecutionDetailPage />} />
            <Route element={<RequirePermission permission="JOURNEY_MANAGE" />}>
              <Route path="/organizations/:organizationId/journeys/new" element={<JourneyFormPage />} />
              <Route path="/organizations/:organizationId/journeys/:journeyId" element={<JourneyFormPage />} />
            </Route>
            <Route path="/organizations/:organizationId/customers" element={<CustomersListPage />} />
            <Route path="/organizations/:organizationId/customers/:customerId" element={<CustomerProfilePage />} />
          </Route>
        </Route>
      </Route>

      <Route path="*" element={<NotFoundPage />} />
    </Routes>
  )
}
