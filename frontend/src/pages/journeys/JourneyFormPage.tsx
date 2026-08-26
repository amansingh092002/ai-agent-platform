import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { journeysApi } from '../../api/journeys'
import { agentsApi } from '../../api/agents'
import { whatsappApi } from '../../api/whatsapp'
import { instagramApi } from '../../api/instagram'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import type { ConversationChannel, JourneyStepInput, JourneyStepType, JourneyTriggerType, CustomerJourneyStage } from '../../types/journey'
import styles from './Journeys.module.css'

const TRIGGER_TYPES: JourneyTriggerType[] = [
  'LEAD_CREATED',
  'LEAD_QUALIFIED',
  'APPOINTMENT_BOOKED',
  'APPOINTMENT_COMPLETED',
  'CONVERSATION_STARTED',
  'OUTCOME_EVENT',
]
const STEP_TYPES: JourneyStepType[] = ['SEND_MESSAGE', 'WAIT', 'MAKE_CALL', 'UPDATE_STAGE', 'CONDITION', 'HUMAN_HANDOFF', 'END']
const STAGES: CustomerJourneyStage[] = [
  'NEW', 'CONTACTED', 'QUALIFYING', 'INTERESTED', 'FOLLOW_UP', 'APPOINTMENT_PENDING',
  'APPOINTMENT_BOOKED', 'APPOINTMENT_COMPLETED', 'CONVERTED', 'LOST', 'OPTED_OUT',
]
const SEND_MESSAGE_CHANNELS: ConversationChannel[] = ['WHATSAPP', 'INSTAGRAM']

function emptyStep(): JourneyStepInput {
  return { stepType: 'SEND_MESSAGE', preferredChannel: null, fallbackChannels: null, waitMinutes: null, purpose: '', targetStage: null }
}

/**
 * Section 43/45's Journey Builder -- a simple, ordered step list (add/remove/reorder), never a
 * drag-and-drop canvas. Section 45's frontend validation warnings are advisory only; the backend
 * ({@code CustomerJourneyService}) remains authoritative (never trust client-side validation alone).
 */
export function JourneyFormPage() {
  const { organizationId } = useCurrentOrganization()
  const { journeyId } = useParams<{ journeyId: string }>()
  const navigate = useNavigate()
  const isEditing = journeyId !== undefined && journeyId !== 'new'

  const { data: existing, isLoading } = useAsync(
    () => (isEditing ? journeysApi.get(organizationId!, journeyId!) : Promise.resolve(null)),
    [organizationId, journeyId],
  )
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const { data: whatsappStatus } = useAsync(() => whatsappApi.getStatus(organizationId!), [organizationId])
  const { data: instagramStatus } = useAsync(() => instagramApi.getStatus(organizationId!), [organizationId])

  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [triggerType, setTriggerType] = useState<JourneyTriggerType>('LEAD_CREATED')
  const [defaultAgentId, setDefaultAgentId] = useState('')
  const [steps, setSteps] = useState<JourneyStepInput[]>([emptyStep(), { stepType: 'END', preferredChannel: null, fallbackChannels: null, waitMinutes: null, purpose: null, targetStage: null }])
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false)

  useEffect(() => {
    if (existing) {
      setName(existing.name)
      setDescription(existing.description ?? '')
      setTriggerType(existing.triggerType)
      setDefaultAgentId(existing.defaultAgentId)
      setSteps(existing.steps.map(({ id: _id, stepOrder: _stepOrder, ...rest }) => rest))
    }
  }, [existing])

  function updateStep(index: number, patch: Partial<JourneyStepInput>) {
    setSteps((prev) => prev.map((step, i) => (i === index ? { ...step, ...patch } : step)))
  }

  function addStep() {
    setSteps((prev) => [...prev.slice(0, -1), emptyStep(), prev[prev.length - 1]])
  }

  function removeStep(index: number) {
    setSteps((prev) => prev.filter((_, i) => i !== index))
  }

  function moveStep(index: number, direction: -1 | 1) {
    setSteps((prev) => {
      const target = index + direction
      if (target < 0 || target >= prev.length) return prev
      const next = [...prev]
      ;[next[index], next[target]] = [next[target], next[index]]
      return next
    })
  }

  function channelWarning(channel: ConversationChannel | null): string | null {
    if (channel === 'WHATSAPP' && whatsappStatus?.status !== 'CONNECTED') return 'WhatsApp is not connected for this organization yet.'
    if (channel === 'INSTAGRAM' && instagramStatus?.status !== 'CONNECTED') return 'Instagram is not connected for this organization yet.'
    return null
  }

  async function handleSave() {
    setError(null)
    if (!name.trim() || !defaultAgentId) {
      setError('Give the journey a name and pick a default agent.')
      return
    }
    const last = steps[steps.length - 1]
    if (last.stepType !== 'END' && last.stepType !== 'HUMAN_HANDOFF') {
      setError('A journey must end with an End or Human Handoff step.')
      return
    }
    setIsSaving(true)
    try {
      if (isEditing) {
        await journeysApi.update(organizationId!, journeyId!, { name, description: description || null, maxDurationMinutes: null, enabled: existing?.enabled ?? true, steps })
      } else {
        await journeysApi.create(organizationId!, { name, description: description || null, triggerType, defaultAgentId, maxDurationMinutes: null, steps })
      }
      navigate(`/organizations/${organizationId}/journeys`)
    } catch (err) {
      setError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  if (isEditing && isLoading) {
    return <p>Loading journey...</p>
  }

  return (
    <div>
      <PageHeader title={isEditing ? 'Edit Journey' : 'New Journey'} description="Source and follow-up channel are separate -- a step's channel only takes effect when your plan, connection, and the customer's consent all allow it at the moment it runs." />

      {error && <p className={styles.error}>{error}</p>}

      <Card title="Journey details" className={styles.formCard}>
        <div className={styles.formGrid}>
          <label>
            Name
            <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="New Lead Follow-up" />
          </label>
          <label>
            Trigger
            <Select value={triggerType} onChange={(e) => setTriggerType(e.target.value as JourneyTriggerType)} disabled={isEditing}>
              {TRIGGER_TYPES.map((t) => (
                <option key={t} value={t}>
                  {t.replaceAll('_', ' ')}
                </option>
              ))}
            </Select>
          </label>
          <label>
            Default agent
            <Select value={defaultAgentId} onChange={(e) => setDefaultAgentId(e.target.value)} disabled={isEditing}>
              <option value="">Select an agent</option>
              {agents?.map((agent) => (
                <option key={agent.id} value={agent.id}>
                  {agent.name}
                </option>
              ))}
            </Select>
          </label>
          <label className={styles.fullWidth}>
            Description
            <Textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={2} />
          </label>
        </div>
      </Card>

      <Card title="Steps">
        {steps.map((step, index) => (
          <div key={index} className={styles.stepCard}>
            <div className={styles.stepHeader}>
              <span>Step {index + 1}</span>
              <div>
                <Button variant="ghost" onClick={() => moveStep(index, -1)} disabled={index === 0}>
                  Up
                </Button>
                <Button variant="ghost" onClick={() => moveStep(index, 1)} disabled={index === steps.length - 1}>
                  Down
                </Button>
                {steps.length > 1 && (
                  <Button variant="ghost" onClick={() => removeStep(index)}>
                    Remove
                  </Button>
                )}
              </div>
            </div>
            <Select value={step.stepType} onChange={(e) => updateStep(index, { stepType: e.target.value as JourneyStepType })}>
              {STEP_TYPES.map((t) => (
                <option key={t} value={t}>
                  {t.replaceAll('_', ' ')}
                </option>
              ))}
            </Select>

            {step.stepType === 'SEND_MESSAGE' && (
              <>
                <label>
                  Preferred channel (blank = source channel)
                  <Select
                    value={step.preferredChannel ?? ''}
                    onChange={(e) => updateStep(index, { preferredChannel: (e.target.value || null) as ConversationChannel | null })}
                  >
                    <option value="">Source channel</option>
                    {SEND_MESSAGE_CHANNELS.map((c) => (
                      <option key={c} value={c}>
                        {c}
                      </option>
                    ))}
                  </Select>
                </label>
                {channelWarning(step.preferredChannel) && <p className={styles.warning}>{channelWarning(step.preferredChannel)}</p>}
                <label>
                  Purpose (what the agent should follow up about)
                  <Input value={step.purpose ?? ''} onChange={(e) => updateStep(index, { purpose: e.target.value })} placeholder="Follow up on their interest in pricing" />
                </label>
              </>
            )}

            {step.stepType === 'MAKE_CALL' && (
              <label>
                Purpose
                <Input value={step.purpose ?? ''} onChange={(e) => updateStep(index, { purpose: e.target.value })} placeholder="Follow-up call about their inquiry" />
              </label>
            )}

            {step.stepType === 'WAIT' && (
              <label>
                Wait (minutes)
                <Input
                  type="number"
                  value={step.waitMinutes ?? ''}
                  onChange={(e) => updateStep(index, { waitMinutes: e.target.value ? Number(e.target.value) : null })}
                  placeholder="1440"
                />
              </label>
            )}

            {step.stepType === 'UPDATE_STAGE' && (
              <label>
                New stage
                <Select value={step.targetStage ?? ''} onChange={(e) => updateStep(index, { targetStage: (e.target.value || null) as CustomerJourneyStage | null })}>
                  <option value="">Select a stage</option>
                  {STAGES.map((s) => (
                    <option key={s} value={s}>
                      {s.replaceAll('_', ' ')}
                    </option>
                  ))}
                </Select>
              </label>
            )}
          </div>
        ))}
        <Button variant="secondary" onClick={addStep}>
          Add step
        </Button>
      </Card>

      <div style={{ marginTop: 'var(--space-4)' }}>
        <Button isLoading={isSaving} onClick={handleSave}>
          {isEditing ? 'Save changes' : 'Create journey'}
        </Button>
      </div>
    </div>
  )
}
