import { useState } from 'react'
import { agentsApi } from '../../../api/agents'
import { Button } from '../../../components/ui/Button'
import { Input } from '../../../components/ui/Input'
import { Alert } from '../../../components/ui/Alert'
import { toFriendlyError } from '../../../utils/errors'
import { StepShell } from './StepShell'
import type { BuilderState } from './builderState'
import type { AgentTemplateKey } from '../../../types/agentTemplate'
import styles from './Step8Test.module.css'

interface DisplayMessage {
  id: string
  role: 'USER' | 'ASSISTANT' | 'SYSTEM'
  content: string
}

const EXAMPLE_SCENARIOS: Partial<Record<AgentTemplateKey | 'SCRATCH', string[]>> = {
  SALES: ['Hi, I want to know the pricing.', "What's included in your plans?"],
  CUSTOMER_SUPPORT: ["My order hasn't arrived.", 'How do I reset my password?'],
  LEAD_QUALIFICATION: ["I'm interested in your service.", "What's the next step to get started?"],
  APPOINTMENT_SETTER: ['Can I book an appointment for next week?', 'I need to reschedule.'],
  FOLLOW_UP: ['Hi, just checking back in.', "I'm still deciding, can you tell me more?"],
  HEALTHCARE_RECEPTIONIST: ["I'd like to book an appointment.", 'What are your opening hours?'],
  REAL_ESTATE_SALES: ['Do you have any 2-bedroom apartments available?', "What's the price range in this area?"],
  SCRATCH: ['Hi, can you help me?'],
  GENERIC: ['Hi, can you help me?'],
}

interface Props {
  organizationId: string
  state: BuilderState
  onNext: () => void
  onBack: () => void
}

/**
 * A REAL test: every message goes through {@code agentsApi.testChat}, which invokes the exact
 * same runtime, guardrails, tools, and knowledge retrieval a real customer message would (see
 * {@code AgentTestChatService}'s Javadoc) -- never a scripted or fake reply. The response shape
 * deliberately does not include which tool ran or which knowledge source was used (the backend
 * never returns that level of detail to any dashboard chat call, by design -- see
 * `ChatResponse`'s own Javadoc), so this step honestly shows only what the API actually returns:
 * the reply itself, and whether the turn is waiting on human approval.
 */
export function Step8Test({ organizationId, state, onNext, onBack }: Props) {
  const [messages, setMessages] = useState<DisplayMessage[]>([])
  const [conversationId, setConversationId] = useState<string | null>(null)
  const [draft, setDraft] = useState('')
  const [isSending, setIsSending] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const scenarios = EXAMPLE_SCENARIOS[state.templateKey ?? 'SCRATCH'] ?? EXAMPLE_SCENARIOS.SCRATCH!

  async function send(text: string) {
    const trimmed = text.trim()
    if (!trimmed || !state.agent || isSending) {
      return
    }
    setError(null)
    setMessages((current) => [...current, { id: `user-${current.length}`, role: 'USER', content: trimmed }])
    setDraft('')
    setIsSending(true)
    try {
      const response = await agentsApi.testChat(organizationId, state.agent.id, { conversationId, message: trimmed })
      setConversationId(response.conversationId)
      if (response.state === 'COMPLETED' && response.message) {
        setMessages((current) => [...current, { id: response.message!.id, role: 'ASSISTANT', content: response.message!.content }])
      } else if (response.state === 'APPROVAL_REQUIRED') {
        setMessages((current) => [
          ...current,
          { id: `approval-${current.length}`, role: 'SYSTEM', content: response.safeMessage ?? 'This action needs human approval before it can proceed.' },
        ])
      } else {
        setMessages((current) => [
          ...current,
          { id: `failed-${current.length}`, role: 'SYSTEM', content: response.safeMessage ?? "Something went wrong and this employee couldn't respond." },
        ])
      }
    } catch (err) {
      setError(toFriendlyError(err).message)
    } finally {
      setIsSending(false)
    }
  }

  return (
    <StepShell
      title="Test your AI Employee"
      description="Try a real conversation before deploying. This uses the same AI that will talk to your customers."
      error={error}
      onBack={onBack}
      onNext={onNext}
      nextLabel="Looks good, continue"
    >
      {messages.length === 0 && (
        <div className={styles.scenarios}>
          <p className={styles.scenariosLabel}>Try asking:</p>
          <div className={styles.scenarioButtons}>
            {scenarios.map((scenario) => (
              <button key={scenario} type="button" className={styles.scenarioButton} onClick={() => send(scenario)}>
                {scenario}
              </button>
            ))}
          </div>
        </div>
      )}

      <div className={styles.chat}>
        {messages.map((message) => (
          <div key={message.id} className={styles.messageRow} data-role={message.role}>
            <div className={styles.bubble}>{message.content}</div>
          </div>
        ))}
        {isSending && (
          <div className={styles.messageRow} data-role="ASSISTANT">
            <div className={styles.bubble}>Thinking...</div>
          </div>
        )}
      </div>

      {messages.length === 0 && (
        <Alert tone="info">Send a message below (or try one of the examples above) to see how your AI Employee responds.</Alert>
      )}

      <form
        className={styles.composer}
        onSubmit={(e) => {
          e.preventDefault()
          send(draft)
        }}
      >
        <Input placeholder="Type a test message..." value={draft} onChange={(e) => setDraft(e.target.value)} disabled={isSending} />
        <Button type="submit" disabled={!draft.trim()} isLoading={isSending}>
          Send
        </Button>
      </form>
    </StepShell>
  )
}
