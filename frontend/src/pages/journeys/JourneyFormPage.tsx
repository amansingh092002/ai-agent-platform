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
import {
  emptyStepInput,
  CONDITION_OPERATORS_WITHOUT_VALUE,
  type ActionHint,
  type ChannelSelectionMode,
  type ConditionField,
  type ConditionOperator,
  type ConversationChannel,
  type JourneyStepInput,
  type JourneyStepType,
  type JourneyTriggerType,
  type CustomerJourneyStage,
} from '../../types/journey'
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
const ACTION_HINTS: ActionHint[] = ['GENERIC', 'URGENT', 'VISUAL', 'REMINDER']

/** Business-friendly labels -- the condition builder never shows a raw enum name or a JSON/JSONPath expression (section 43's explicit requirement). */
const CONDITION_FIELD_LABELS: Record<ConditionField, string> = {
  CUSTOMER_CHANNEL: "Customer's channel",
  CUSTOMER_OPTED_OUT: 'Customer has opted out',
  CUSTOMER_HAS_WHATSAPP: 'Customer has WhatsApp',
  CUSTOMER_HAS_PHONE: 'Customer has a phone number (Voice)',
  CUSTOMER_HAS_INSTAGRAM: 'Customer has Instagram',
  LEAD_STATUS: 'Lead status',
  LEAD_SOURCE_CHANNEL: 'Lead source channel',
  JOURNEY_STAGE: 'Journey stage',
  JOURNEY_ATTEMPT_COUNT: 'Number of attempts so far',
  APPOINTMENT_STATUS: "Customer's most recent appointment status",
  APPOINTMENT_SCHEDULED_AT: "Customer's most recent appointment time",
  LAST_INTERACTION_CHANNEL: 'Channel of the last interaction',
  LAST_INTERACTION_DIRECTION: 'Direction of the last interaction',
  LAST_INTERACTION_AT: 'Time of the last interaction',
  CUSTOMER_LAST_RESPONSE_AT: "Time of customer's last reply",
  CURRENT_TIME_BUSINESS_HOURS: 'Right now is within business hours',
  CHANNEL_AVAILABLE: 'A specific channel is available right now',
  CUSTOMER_REPLIED: 'Customer has replied',
}

const CONDITION_OPERATOR_LABELS: Record<ConditionOperator, string> = {
  EQUALS: 'is',
  NOT_EQUALS: 'is not',
  GREATER_THAN: 'is greater than',
  LESS_THAN: 'is less than',
  GREATER_THAN_OR_EQUAL: 'is at least',
  LESS_THAN_OR_EQUAL: 'is at most',
  IS_TRUE: 'is true',
  IS_FALSE: 'is false',
  IS_PRESENT: 'is known',
  IS_NOT_PRESENT: 'is not known',
  IN: 'is one of (comma-separated)',
  NOT_IN: 'is not one of (comma-separated)',
}

function emptyStep(): JourneyStepInput {
  return emptyStepInput('SEND_MESSAGE')
}

/**
 * Section 43/45's Journey Builder -- a simple, ordered step list (add/remove/reorder), never a
 * drag-and-drop canvas. Section 45's frontend validation warnings are advisory only; the backend
 * ({@code CustomerJourneyService}) remains authoritative (never trust client-side validation alone).
 *
 * <p>Phase Q1: the CONDITION step's IF/THEN/ELSE builder and the SEND_MESSAGE step's Fixed/Smart
 * channel-selection toggle are both plain dropdowns/radios over the closed backend whitelists --
 * never raw JSON, JSONPath, or a free-form expression (section 43's explicit requirement).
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
  const [steps, setSteps] = useState<JourneyStepInput[]>([emptyStep(), emptyStepInput('END')])
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false)

  useEffect(() => {
    if (existing) {
      setName(existing.name)
      setDescription(existing.description ?? '')
      setTriggerType(existing.triggerType)
      setDefaultAgentId(existing.defaultAgentId)
      setSteps(
        existing.steps.map(({ id: _id, stepOrder: _stepOrder, onTrueStepId: _onTrueStepId, onFalseStepId: _onFalseStepId, ...rest }) => rest),
      )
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

  function toggleAllowedChannel(index: number, channel: ConversationChannel, checked: boolean) {
    setSteps((prev) =>
      prev.map((step, i) => {
        if (i !== index) return step
        const current = step.fallbackChannels ?? []
        const next = checked ? [...current, channel] : current.filter((c) => c !== channel)
        return { ...step, fallbackChannels: next }
      }),
    )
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
                <fieldset className={styles.fullWidth} style={{ border: 'none', padding: 0, margin: 0 }}>
                  <label style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', marginRight: '16px' }}>
                    <input
                      type="radio"
                      name={`channel-mode-${index}`}
                      checked={(step.channelSelectionMode ?? 'FIXED') === 'FIXED'}
                      onChange={() => updateStep(index, { channelSelectionMode: 'FIXED' })}
                    />
                    Fixed channel
                  </label>
                  <label style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                    <input
                      type="radio"
                      name={`channel-mode-${index}`}
                      checked={step.channelSelectionMode === 'SMART'}
                      onChange={() => updateStep(index, { channelSelectionMode: 'SMART' as ChannelSelectionMode })}
                    />
                    Smart (best channel automatically)
                  </label>
                </fieldset>

                {(step.channelSelectionMode ?? 'FIXED') === 'FIXED' ? (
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
                  </>
                ) : (
                  <div className={styles.fullWidth}>
                    <p style={{ margin: '4px 0' }}>Allowed channels (blank = consider both):</p>
                    {SEND_MESSAGE_CHANNELS.map((c) => (
                      <label key={c} style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', marginRight: '16px' }}>
                        <input
                          type="checkbox"
                          checked={(step.fallbackChannels ?? []).includes(c)}
                          onChange={(e) => toggleAllowedChannel(index, c, e.target.checked)}
                        />
                        {c}
                      </label>
                    ))}
                    <label style={{ display: 'block', marginTop: '8px' }}>
                      Type of message (helps pick the best channel)
                      <Select value={step.actionHint ?? 'GENERIC'} onChange={(e) => updateStep(index, { actionHint: e.target.value as ActionHint })}>
                        {ACTION_HINTS.map((h) => (
                          <option key={h} value={h}>
                            {h.charAt(0) + h.slice(1).toLowerCase()}
                          </option>
                        ))}
                      </Select>
                    </label>
                  </div>
                )}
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

            {step.stepType === 'CONDITION' && (
              <div className={styles.fullWidth}>
                <p style={{ margin: '4px 0' }}>
                  IF{' '}
                  <Select
                    value={step.conditionField ?? ''}
                    onChange={(e) =>
                      updateStep(index, {
                        conditionField: (e.target.value || null) as ConditionField | null,
                        conditionOperator: null,
                        conditionValue: null,
                      })
                    }
                    style={{ display: 'inline-block', width: 'auto' }}
                  >
                    <option value="">Always advance to the next step (no condition)</option>
                    {(Object.keys(CONDITION_FIELD_LABELS) as ConditionField[]).map((f) => (
                      <option key={f} value={f}>
                        {CONDITION_FIELD_LABELS[f]}
                      </option>
                    ))}
                  </Select>
                </p>

                {step.conditionField && (
                  <>
                    <p style={{ margin: '4px 0' }}>
                      <Select
                        value={step.conditionOperator ?? ''}
                        onChange={(e) => updateStep(index, { conditionOperator: (e.target.value || null) as ConditionOperator | null })}
                        style={{ display: 'inline-block', width: 'auto' }}
                      >
                        <option value="">Select a comparison</option>
                        {(Object.keys(CONDITION_OPERATOR_LABELS) as ConditionOperator[]).map((op) => (
                          <option key={op} value={op}>
                            {CONDITION_OPERATOR_LABELS[op]}
                          </option>
                        ))}
                      </Select>
                      {step.conditionOperator && !CONDITION_OPERATORS_WITHOUT_VALUE.includes(step.conditionOperator) && (
                        <Input
                          value={step.conditionValue ?? ''}
                          onChange={(e) => updateStep(index, { conditionValue: e.target.value })}
                          placeholder={step.conditionField === 'CHANNEL_AVAILABLE' ? 'WHATSAPP' : 'value'}
                          style={{ display: 'inline-block', width: 'auto', marginLeft: '8px' }}
                        />
                      )}
                    </p>

                    <p style={{ margin: '4px 0' }}>
                      THEN (if true) go to{' '}
                      <Select
                        value={step.onTrueStepIndex ?? ''}
                        onChange={(e) => updateStep(index, { onTrueStepIndex: e.target.value === '' ? null : Number(e.target.value) })}
                        style={{ display: 'inline-block', width: 'auto' }}
                      >
                        <option value="">Select a step</option>
                        {steps.map((_, i) =>
                          i === index ? null : (
                            <option key={i} value={i}>
                              Step {i + 1}
                            </option>
                          ),
                        )}
                      </Select>
                    </p>
                    <p style={{ margin: '4px 0' }}>
                      ELSE (if false) go to{' '}
                      <Select
                        value={step.onFalseStepIndex ?? ''}
                        onChange={(e) => updateStep(index, { onFalseStepIndex: e.target.value === '' ? null : Number(e.target.value) })}
                        style={{ display: 'inline-block', width: 'auto' }}
                      >
                        <option value="">Select a step</option>
                        {steps.map((_, i) =>
                          i === index ? null : (
                            <option key={i} value={i}>
                              Step {i + 1}
                            </option>
                          ),
                        )}
                      </Select>
                    </p>
                  </>
                )}
              </div>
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
