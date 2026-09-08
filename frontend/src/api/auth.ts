import { apiClient } from './client'
import type {
  AcceptInvitationRequest,
  AuthMeResponse,
  AuthTokenResponse,
  ForgotPasswordRequest,
  LoginRequest,
  LogoutRequest,
  MessageResponse,
  RefreshRequest,
  RegisterRequest,
  RegisterResponse,
  ResetPasswordRequest,
} from '../types/auth'

/** Mirrors AuthController's endpoints exactly (/api/auth/**). */
export const authApi = {
  register: (request: RegisterRequest) =>
    apiClient.post<RegisterResponse>('/api/auth/register', request).then((r) => r.data),

  me: () => apiClient.get<AuthMeResponse>('/api/auth/me').then((r) => r.data),

  acceptInvitation: (request: AcceptInvitationRequest) =>
    apiClient.post<MessageResponse>('/api/auth/invitations/accept', request).then((r) => r.data),

  login: (request: LoginRequest) => apiClient.post<AuthTokenResponse>('/api/auth/login', request).then((r) => r.data),

  refresh: (request: RefreshRequest) =>
    apiClient.post<AuthTokenResponse>('/api/auth/refresh', request).then((r) => r.data),

  logout: (request: LogoutRequest) =>
    apiClient.post<MessageResponse>('/api/auth/logout', request).then((r) => r.data),

  forgotPassword: (request: ForgotPasswordRequest) =>
    apiClient.post<MessageResponse>('/api/auth/forgot-password', request).then((r) => r.data),

  resetPassword: (request: ResetPasswordRequest) =>
    apiClient.post<MessageResponse>('/api/auth/reset-password', request).then((r) => r.data),
}
