/** Mirrors com.aiagent.platform.knowledge.dto.* exactly. */

export type KnowledgeDocumentStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

export interface KnowledgeBaseResponse {
  id: string
  organizationId: string
  name: string
  description: string | null
  createdAt: string
  updatedAt: string
}

export interface CreateKnowledgeBaseRequest {
  name: string
  description: string | null
}

/** Same shape as CreateKnowledgeBaseRequest -- full replacement, not a partial patch. */
export type UpdateKnowledgeBaseRequest = CreateKnowledgeBaseRequest

export interface KnowledgeDocumentResponse {
  id: string
  knowledgeBaseId: string
  originalFilename: string
  contentType: string
  fileSize: number
  status: KnowledgeDocumentStatus
  processingError: string | null
  chunkCount: number
  createdAt: string
  updatedAt: string
}

export interface UpdateAgentKnowledgeBasesRequest {
  knowledgeBaseIds: string[]
}
