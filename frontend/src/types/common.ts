/** Mirrors com.aiagent.platform.common.web.ApiError exactly. */
export interface ApiError {
  status: number
  message: string
  errorCode: string | null
  timestamp: string
}

/** Mirrors com.aiagent.platform.common.web.PageResponse<T> exactly. */
export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  last: boolean
}
