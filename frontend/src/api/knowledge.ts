import { apiClient } from './client'
import type {
  CreateKnowledgeBaseRequest,
  KnowledgeBaseResponse,
  KnowledgeDocumentResponse,
  UpdateAgentKnowledgeBasesRequest,
  UpdateKnowledgeBaseRequest,
} from '../types/knowledge'

/** Mirrors KnowledgeBaseController + KnowledgeDocumentController + AgentKnowledgeBaseController exactly. */
export const knowledgeApi = {
  listKnowledgeBases: (organizationId: string) =>
    apiClient.get<KnowledgeBaseResponse[]>(`/api/organizations/${organizationId}/knowledge-bases`).then((r) => r.data),

  getKnowledgeBase: (organizationId: string, knowledgeBaseId: string) =>
    apiClient
      .get<KnowledgeBaseResponse>(`/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}`)
      .then((r) => r.data),

  createKnowledgeBase: (organizationId: string, request: CreateKnowledgeBaseRequest) =>
    apiClient.post<KnowledgeBaseResponse>(`/api/organizations/${organizationId}/knowledge-bases`, request).then((r) => r.data),

  updateKnowledgeBase: (organizationId: string, knowledgeBaseId: string, request: UpdateKnowledgeBaseRequest) =>
    apiClient
      .patch<KnowledgeBaseResponse>(`/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}`, request)
      .then((r) => r.data),

  deleteKnowledgeBase: (organizationId: string, knowledgeBaseId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}`).then(() => undefined),

  listDocuments: (organizationId: string, knowledgeBaseId: string) =>
    apiClient
      .get<KnowledgeDocumentResponse[]>(`/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}/documents`)
      .then((r) => r.data),

  uploadDocument: (organizationId: string, knowledgeBaseId: string, file: File) => {
    const formData = new FormData()
    formData.append('file', file)
    return apiClient
      .post<KnowledgeDocumentResponse>(
        `/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}/documents`,
        formData,
      )
      .then((r) => r.data)
  },

  deleteDocument: (organizationId: string, knowledgeBaseId: string, documentId: string) =>
    apiClient
      .delete<void>(`/api/organizations/${organizationId}/knowledge-bases/${knowledgeBaseId}/documents/${documentId}`)
      .then(() => undefined),

  listAgentKnowledgeBases: (organizationId: string, agentId: string) =>
    apiClient
      .get<KnowledgeBaseResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/knowledge-bases`)
      .then((r) => r.data),

  updateAgentKnowledgeBases: (organizationId: string, agentId: string, request: UpdateAgentKnowledgeBasesRequest) =>
    apiClient
      .put<KnowledgeBaseResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/knowledge-bases`, request)
      .then((r) => r.data),
}
