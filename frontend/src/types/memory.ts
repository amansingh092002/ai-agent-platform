/** Mirrors com.aiagent.platform.memory.dto.AgentMemoryResponse / MemoryType exactly. */

export type MemoryType = 'PREFERENCE' | 'REQUIREMENT' | 'PROFILE' | 'CONTEXT' | 'APPOINTMENT_PREFERENCE'

export interface AgentMemoryResponse {
  id: string
  memoryType: MemoryType
  key: string
  value: string
  source: string
  confidence: string
  createdAt: string
  updatedAt: string
}
