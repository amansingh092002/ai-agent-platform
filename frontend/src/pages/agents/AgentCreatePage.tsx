import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AgentForm } from './AgentForm'
import { toFriendlyError } from '../../utils/errors'
import type { CreateAgentRequest } from '../../types/agent'

export function AgentCreatePage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})

  async function handleSubmit(request: CreateAgentRequest) {
    setSubmitError(null)
    setFieldErrors({})
    setIsSubmitting(true)
    try {
      const agent = await agentsApi.create(organizationId!, request)
      navigate(`/organizations/${organizationId}/agents/${agent.id}`)
    } catch (error) {
      const friendly = toFriendlyError(error)
      setSubmitError(friendly.message)
      setFieldErrors(friendly.fieldErrors ?? {})
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <div>
      <PageHeader title="Create agent" description="Configure a new AI agent for this organization." />
      <Card>
        <AgentForm
          submitLabel="Create agent"
          isSubmitting={isSubmitting}
          submitError={submitError}
          fieldErrors={fieldErrors}
          onSubmit={handleSubmit}
          onCancel={() => navigate(`/organizations/${organizationId}/agents`)}
        />
      </Card>
    </div>
  )
}
