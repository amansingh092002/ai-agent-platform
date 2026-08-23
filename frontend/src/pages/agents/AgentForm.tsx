import { useState, type FormEvent } from 'react'
import { FormField } from '../../components/ui/FormField'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { Button } from '../../components/ui/Button'
import type { CreateAgentRequest, LlmProviderType } from '../../types/agent'
import styles from './AgentForm.module.css'

export interface AgentFormValues {
  name: string
  description: string
  systemPrompt: string
  provider: LlmProviderType
  model: string
  temperature: string
  maxTokens: string
}

const EMPTY_VALUES: AgentFormValues = {
  name: '',
  description: '',
  systemPrompt: '',
  provider: 'ANTHROPIC',
  model: '',
  temperature: '0.7',
  maxTokens: '1024',
}

interface AgentFormProps {
  initialValues?: AgentFormValues
  submitLabel: string
  isSubmitting: boolean
  submitError: string | null
  fieldErrors?: Record<string, string>
  onSubmit: (request: CreateAgentRequest) => void
  onCancel?: () => void
}

export function AgentForm({
  initialValues = EMPTY_VALUES,
  submitLabel,
  isSubmitting,
  submitError,
  fieldErrors = {},
  onSubmit,
  onCancel,
}: AgentFormProps) {
  const [values, setValues] = useState<AgentFormValues>(initialValues)

  function update<K extends keyof AgentFormValues>(key: K, value: AgentFormValues[K]) {
    setValues((current) => ({ ...current, [key]: value }))
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    onSubmit({
      name: values.name,
      description: values.description || null,
      systemPrompt: values.systemPrompt,
      provider: values.provider,
      model: values.model,
      temperature: Number(values.temperature),
      maxTokens: Number(values.maxTokens),
    })
  }

  return (
    <form onSubmit={handleSubmit} className={styles.form}>
      {submitError && <p className={styles.error}>{submitError}</p>}

      <FormField label="Name" htmlFor="agentName" error={fieldErrors.name}>
        <Input id="agentName" required maxLength={150} value={values.name} onChange={(e) => update('name', e.target.value)} />
      </FormField>

      <FormField label="Description" htmlFor="agentDescription" error={fieldErrors.description} hint="Optional, shown only in the dashboard.">
        <Input
          id="agentDescription"
          maxLength={1000}
          value={values.description}
          onChange={(e) => update('description', e.target.value)}
        />
      </FormField>

      <FormField label="System prompt" htmlFor="agentSystemPrompt" error={fieldErrors.systemPrompt}>
        <Textarea
          id="agentSystemPrompt"
          required
          maxLength={20000}
          value={values.systemPrompt}
          onChange={(e) => update('systemPrompt', e.target.value)}
        />
      </FormField>

      <div className={styles.row}>
        <FormField label="Provider" htmlFor="agentProvider" error={fieldErrors.provider}>
          <Select id="agentProvider" value={values.provider} onChange={(e) => update('provider', e.target.value as LlmProviderType)}>
            <option value="ANTHROPIC">Anthropic</option>
            <option value="OPENAI">OpenAI</option>
          </Select>
        </FormField>

        <FormField label="Model" htmlFor="agentModel" error={fieldErrors.model}>
          <Input
            id="agentModel"
            required
            maxLength={100}
            placeholder="e.g. claude-sonnet-5"
            value={values.model}
            onChange={(e) => update('model', e.target.value)}
          />
        </FormField>
      </div>

      <div className={styles.row}>
        <FormField label="Temperature" htmlFor="agentTemperature" error={fieldErrors.temperature} hint="0.0 to 2.0">
          <Input
            id="agentTemperature"
            type="number"
            min={0}
            max={2}
            step={0.1}
            required
            value={values.temperature}
            onChange={(e) => update('temperature', e.target.value)}
          />
        </FormField>

        <FormField label="Max tokens" htmlFor="agentMaxTokens" error={fieldErrors.maxTokens} hint="1 to 100,000">
          <Input
            id="agentMaxTokens"
            type="number"
            min={1}
            max={100000}
            required
            value={values.maxTokens}
            onChange={(e) => update('maxTokens', e.target.value)}
          />
        </FormField>
      </div>

      <div className={styles.actions}>
        {onCancel && (
          <Button type="button" variant="secondary" onClick={onCancel}>
            Cancel
          </Button>
        )}
        <Button type="submit" isLoading={isSubmitting}>
          {submitLabel}
        </Button>
      </div>
    </form>
  )
}
