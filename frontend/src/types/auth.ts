/** Mirrors com.aiagent.platform.auth.dto.* exactly. */

export interface RegisterRequest {
  username: string
  email: string
  password: string
}

export interface RegisterResponse {
  id: string
  username: string
  email: string
}

export interface LoginRequest {
  usernameOrEmail: string
  password: string
}

export interface AuthTokenResponse {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
}

export interface RefreshRequest {
  refreshToken: string
}

export interface LogoutRequest {
  refreshToken: string
}

export interface ForgotPasswordRequest {
  email: string
}

export interface ResetPasswordRequest {
  resetToken: string
  newPassword: string
}

export interface MessageResponse {
  message: string
}

/** The platform-level product experience a user receives (Phase R1.1) -- ADMIN (platform
 * owner/implementation team) or CLIENT (a business customer). Never derived from an organization
 * role/permission such as ORGANIZATION_MANAGE -- see AuthMeResponse's backend Javadoc. */
export type PlatformRole = 'ADMIN' | 'CLIENT'

/** Mirrors AuthMeResponse -- what the frontend needs, globally (not per-organization), to route
 * to Admin UI vs. Client UI. */
export interface AuthMeResponse {
  userId: number
  username: string
  email: string
  platformRole: PlatformRole
}

export interface AcceptInvitationRequest {
  token: string
  password: string
}
