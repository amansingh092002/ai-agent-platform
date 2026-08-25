/** Mirrors com.aiagent.platform.approval.dto.* / ApprovalStatus exactly. */

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED' | 'EXECUTED' | 'FAILED'

export interface ApprovalSummaryResponse {
  id: string
  organizationId: string
  agentId: string
  conversationId: string
  toolName: string
  riskLevel: string
  status: ApprovalStatus
  argumentsSummary: string
  requestedAt: string
  reviewedBy: number | null
  reviewedAt: string | null
  expiresAt: string
}

export interface ApprovalDetailResponse extends ApprovalSummaryResponse {
  requestedArgumentsJson: string | null
  rejectionReason: string | null
  executionResultJson: string | null
  executedAt: string | null
}

export type ChatState = 'COMPLETED' | 'APPROVAL_REQUIRED' | 'FAILED'

export interface ChatMessageResponse {
  id: string
  role: string
  content: string
  createdAt: string
}

export interface ApprovalActionResponse {
  approvalId: string
  state: ChatState
  message: ChatMessageResponse | null
  chainedApprovalId: string | null
  safeMessage: string | null
}

export interface RejectApprovalRequest {
  reason?: string
}
