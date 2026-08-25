/** Mirrors com.aiagent.platform.email.dto.EmailConfigResponse exactly. SMTP is server-wide and environment-configured -- there is no per-organization state to write, so this is read-only status, never a credential. */

export interface EmailConfigResponse {
  configured: boolean
}
