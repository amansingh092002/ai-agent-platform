import { Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './ProtectedRoute'
import { PublicOnlyRoute } from './PublicOnlyRoute'
import { OrganizationGate } from './OrganizationGate'
import { RootRedirect } from './RootRedirect'
import { DashboardLayout } from '../layouts/DashboardLayout'
import { LoginPage } from '../pages/auth/LoginPage'
import { RegisterPage } from '../pages/auth/RegisterPage'
import { ForgotPasswordPage } from '../pages/auth/ForgotPasswordPage'
import { ResetPasswordPage } from '../pages/auth/ResetPasswordPage'
import { OrganizationsListPage } from '../pages/organizations/OrganizationsListPage'
import { OrganizationSettingsPage } from '../pages/organizations/OrganizationSettingsPage'
import { DashboardOverviewPage } from '../pages/DashboardOverviewPage'
import { AgentListPage } from '../pages/agents/AgentListPage'
import { AgentCreatePage } from '../pages/agents/AgentCreatePage'
import { AgentDetailPage } from '../pages/agents/AgentDetailPage'
import { KnowledgeBaseListPage } from '../pages/knowledge/KnowledgeBaseListPage'
import { KnowledgeBaseDetailPage } from '../pages/knowledge/KnowledgeBaseDetailPage'
import { ConversationListPage } from '../pages/conversations/ConversationListPage'
import { ConversationDetailPage } from '../pages/conversations/ConversationDetailPage'
import { CallsListPage } from '../pages/calls/CallsListPage'
import { ApprovalsListPage } from '../pages/approvals/ApprovalsListPage'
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
      </Route>

      <Route element={<ProtectedRoute />}>
        <Route element={<DashboardLayout />}>
          <Route path="/" element={<RootRedirect />} />
          <Route path="/organizations" element={<OrganizationsListPage />} />

          <Route element={<OrganizationGate />}>
            <Route path="/organizations/:organizationId" element={<DashboardOverviewPage />} />
            <Route path="/organizations/:organizationId/settings" element={<OrganizationSettingsPage />} />
            <Route path="/organizations/:organizationId/agents" element={<AgentListPage />} />
            <Route path="/organizations/:organizationId/agents/new" element={<AgentCreatePage />} />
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
          </Route>
        </Route>
      </Route>

      <Route path="*" element={<NotFoundPage />} />
    </Routes>
  )
}
