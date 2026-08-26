export interface LeadIntakeStatusResponse {
  enabled: boolean
  defaultAgentId: string | null
}

/** The plaintext key -- present only in the response of the enable/rotate call itself, never retrievable again. */
export interface LeadIntakeKeyResponse {
  apiKey: string
}
