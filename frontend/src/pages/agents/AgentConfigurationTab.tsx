import { useState } from 'react'
import { Card } from '../../components/ui/Card'
import { AgentForm, type AgentFormValues } from './AgentForm'
import { agentsApi } from '../../api/agents'
import { toFriendlyError } from '../../utils/errors'
import type { AgentResponse, CreateAgentRequest } from '../../types/agent'

export function AgentConfigurationTab({
  organizationId,
  agent,
  onSaved,
}: {
  organizationId: string
  agent: AgentResponse
  onSaved: () => void
}) {
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [submitSuccess, setSubmitSuccess] = useState(false)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})

  const initialValues: AgentFormValues = {
    name: agent.name,
    description: agent.description ?? '',
    systemPrompt: agent.systemPrompt,
    provider: agent.provider as AgentFormValues['provider'],
    model: agent.model,
    temperature: agent.temperature.toString(),
    maxTokens: agent.maxTokens.toString(),
  }

  async function handleSubmit(request: CreateAgentRequest) {
    setSubmitError(null)
    setSubmitSuccess(false)
    setFieldErrors({})
    setIsSubmitting(true)
    try {
      await agentsApi.update(organizationId, agent.id, request)
      setSubmitSuccess(true)
      onSaved()
    } catch (error) {
      const friendly = toFriendlyError(error)
      setSubmitError(friendly.message)
      setFieldErrors(friendly.fieldErrors ?? {})
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <Card title="Configuration">
      {submitSuccess && (
        <p style={{ color: 'var(--color-success)', marginBottom: 'var(--space-4)', fontSize: '0.85rem' }}>
          Configuration saved.
        </p>
      )}
      <AgentForm
        initialValues={initialValues}
        submitLabel="Save configuration"
        isSubmitting={isSubmitting}
        submitError={submitError}
        fieldErrors={fieldErrors}
        onSubmit={handleSubmit}
      />
    </Card>
  )
}
