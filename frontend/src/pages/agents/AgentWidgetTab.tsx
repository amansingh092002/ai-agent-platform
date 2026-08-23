import { useEffect, useState, type FormEvent } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { widgetApi } from '../../api/widget'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { FormField } from '../../components/ui/FormField'
import { Input, Select, Textarea } from '../../components/ui/Input'
import { toFriendlyError } from '../../utils/errors'
import type { AgentStatus } from '../../types/agent'
import type { UpdateWidgetConfigRequest, WidgetConfigResponse, WidgetLauncherPosition } from '../../types/widget'
import styles from './AgentWidgetTab.module.css'

const WIDGET_SCRIPT_URL = import.meta.env.VITE_WIDGET_URL as string | undefined

export function AgentWidgetTab({
  organizationId,
  agentId,
  agentStatus,
}: {
  organizationId: string
  agentId: string
  agentStatus: AgentStatus
}) {
  const { data: widget, isLoading, error, reload } = useAsync(
    () => widgetApi.get(organizationId, agentId),
    [organizationId, agentId],
  )

  return (
    <AsyncBoundary data={widget} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading widget configuration...">
      {(currentWidget) => (
        <div className={styles.stack}>
          <StatusCard
            organizationId={organizationId}
            agentId={agentId}
            agentStatus={agentStatus}
            widget={currentWidget}
            onChanged={reload}
          />
          <Card title="Appearance">
            <WidgetForm organizationId={organizationId} agentId={agentId} widget={currentWidget} onSaved={reload} />
          </Card>
          {currentWidget.configured && currentWidget.embedSnippet && (
            <EmbedCard snippet={currentWidget.embedSnippet} />
          )}
          {currentWidget.configured && (
            <PreviewCard widget={currentWidget} />
          )}
        </div>
      )}
    </AsyncBoundary>
  )
}

function StatusCard({
  agentStatus,
  widget,
  organizationId,
  agentId,
  onChanged,
}: {
  organizationId: string
  agentId: string
  agentStatus: AgentStatus
  widget: WidgetConfigResponse
  onChanged: () => void
}) {
  const [isToggling, setIsToggling] = useState(false)
  const [toggleError, setToggleError] = useState<string | null>(null)

  async function handleToggle() {
    setToggleError(null)
    setIsToggling(true)
    try {
      if (widget.enabled) {
        await widgetApi.disable(organizationId, agentId)
      } else {
        await widgetApi.enable(organizationId, agentId)
      }
      onChanged()
    } catch (err) {
      setToggleError(toFriendlyError(err).message)
    } finally {
      setIsToggling(false)
    }
  }

  return (
    <Card
      title="Widget status"
      actions={
        <Button variant={widget.enabled ? 'secondary' : 'primary'} disabled={isToggling} onClick={handleToggle}>
          {widget.enabled ? 'Disable widget' : 'Enable widget'}
        </Button>
      }
    >
      <p className={styles.statusRow}>
        Status: <Badge tone={widget.enabled ? 'success' : 'neutral'}>{widget.enabled ? 'Enabled' : 'Disabled'}</Badge>
      </p>
      {toggleError && <p className={styles.error}>{toggleError}</p>}
      {widget.enabled && agentStatus !== 'ACTIVE' && (
        <p className={styles.warning}>
          This agent isn't ACTIVE -- visitors to your widget won't be able to get a response until you activate it
          from the Overview tab.
        </p>
      )}
    </Card>
  )
}

interface FormValues {
  title: string
  welcomeMessage: string
  launcherPosition: WidgetLauncherPosition
  themeColor: string
  placeholderText: string
  avatarUrl: string
  allowedOrigins: string
}

function toFormValues(widget: WidgetConfigResponse): FormValues {
  return {
    title: widget.title,
    welcomeMessage: widget.welcomeMessage ?? '',
    launcherPosition: widget.launcherPosition,
    themeColor: widget.themeColor,
    placeholderText: widget.placeholderText,
    avatarUrl: widget.avatarUrl ?? '',
    allowedOrigins: widget.allowedOrigins ?? '',
  }
}

function WidgetForm({
  organizationId,
  agentId,
  widget,
  onSaved,
}: {
  organizationId: string
  agentId: string
  widget: WidgetConfigResponse
  onSaved: () => void
}) {
  const [values, setValues] = useState<FormValues>(toFormValues(widget))
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [submitSuccess, setSubmitSuccess] = useState(false)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})

  // Keeps the form in sync after enable/disable or a save elsewhere reloads the parent's data,
  // without clobbering in-progress edits on every keystroke (this only re-runs when the
  // underlying widget identity/timestamps actually change).
  useEffect(() => {
    setValues(toFormValues(widget))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [widget.agentId, widget.updatedAt])

  function update<K extends keyof FormValues>(key: K, value: FormValues[K]) {
    setValues((current) => ({ ...current, [key]: value }))
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    setSubmitSuccess(false)
    setFieldErrors({})
    setIsSubmitting(true)

    const request: UpdateWidgetConfigRequest = {
      title: values.title,
      welcomeMessage: values.welcomeMessage || null,
      launcherPosition: values.launcherPosition,
      themeColor: values.themeColor,
      placeholderText: values.placeholderText,
      avatarUrl: values.avatarUrl || null,
      allowedOrigins: values.allowedOrigins || null,
    }

    try {
      await widgetApi.update(organizationId, agentId, request)
      setSubmitSuccess(true)
      onSaved()
    } catch (err) {
      const friendly = toFriendlyError(err)
      setSubmitError(friendly.message)
      setFieldErrors(friendly.fieldErrors ?? {})
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <form onSubmit={handleSubmit} className={styles.form}>
      {submitError && <p className={styles.error}>{submitError}</p>}
      {submitSuccess && <p className={styles.success}>Widget configuration saved.</p>}

      <FormField label="Widget title" htmlFor="widgetTitle" error={fieldErrors.title}>
        <Input
          id="widgetTitle"
          required
          maxLength={150}
          value={values.title}
          onChange={(e) => update('title', e.target.value)}
        />
      </FormField>

      <FormField label="Welcome message" htmlFor="widgetWelcome" error={fieldErrors.welcomeMessage} hint="Shown as the first message when a visitor opens the chat. Optional.">
        <Textarea
          id="widgetWelcome"
          maxLength={500}
          value={values.welcomeMessage}
          onChange={(e) => update('welcomeMessage', e.target.value)}
        />
      </FormField>

      <div className={styles.row}>
        <FormField label="Launcher position" htmlFor="widgetPosition" error={fieldErrors.launcherPosition}>
          <Select
            id="widgetPosition"
            value={values.launcherPosition}
            onChange={(e) => update('launcherPosition', e.target.value as WidgetLauncherPosition)}
          >
            <option value="BOTTOM_RIGHT">Bottom right</option>
            <option value="BOTTOM_LEFT">Bottom left</option>
          </Select>
        </FormField>

        <FormField label="Theme color" htmlFor="widgetThemeColorText" error={fieldErrors.themeColor}>
          <div className={styles.colorRow}>
            <input
              type="color"
              className={styles.colorSwatch}
              aria-label="Pick theme color"
              value={/^#[0-9A-Fa-f]{6}$/.test(values.themeColor) ? values.themeColor : '#4F46E5'}
              onChange={(e) => update('themeColor', e.target.value.toUpperCase())}
            />
            <Input
              id="widgetThemeColorText"
              required
              maxLength={7}
              placeholder="#4F46E5"
              value={values.themeColor}
              onChange={(e) => update('themeColor', e.target.value)}
            />
          </div>
        </FormField>
      </div>

      <FormField label="Input placeholder text" htmlFor="widgetPlaceholder" error={fieldErrors.placeholderText}>
        <Input
          id="widgetPlaceholder"
          required
          maxLength={200}
          value={values.placeholderText}
          onChange={(e) => update('placeholderText', e.target.value)}
        />
      </FormField>

      <FormField label="Avatar URL" htmlFor="widgetAvatar" error={fieldErrors.avatarUrl} hint="Optional. Shown in the chat header.">
        <Input
          id="widgetAvatar"
          maxLength={500}
          value={values.avatarUrl}
          onChange={(e) => update('avatarUrl', e.target.value)}
        />
      </FormField>

      <FormField
        label="Allowed domains"
        htmlFor="widgetOrigins"
        error={fieldErrors.allowedOrigins}
        hint="Optional. Comma-separated origins (e.g. https://example.com) allowed to use this widget. Leave blank to allow any website."
      >
        <Textarea
          id="widgetOrigins"
          maxLength={2000}
          placeholder="https://example.com, https://www.example.com"
          value={values.allowedOrigins}
          onChange={(e) => update('allowedOrigins', e.target.value)}
        />
      </FormField>

      <div className={styles.actions}>
        <Button type="submit" isLoading={isSubmitting}>
          Save widget configuration
        </Button>
      </div>
    </form>
  )
}

function EmbedCard({ snippet }: { snippet: string }) {
  const [copied, setCopied] = useState(false)

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(snippet)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      // Clipboard access can be denied by the browser (permissions, insecure context) -- the
      // snippet is still visible and selectable, so this is a soft failure, not a blocker.
    }
  }

  return (
    <Card title="Embed on your website">
      <div className={styles.snippetBlock}>
        <pre className={styles.snippet}>{snippet}</pre>
        <Button variant="secondary" onClick={handleCopy}>
          {copied ? 'Copied!' : 'Copy embed code'}
        </Button>
      </div>
      <p className={styles.note}>Paste this snippet just before the closing &lt;/body&gt; tag of your website.</p>
    </Card>
  )
}

function PreviewCard({ widget }: { widget: WidgetConfigResponse }) {
  const [previewLoaded, setPreviewLoaded] = useState(false)

  function handlePreview() {
    if (!WIDGET_SCRIPT_URL || !widget.publicId) {
      return
    }
    // Removes any previously injected preview instance first -- otherwise clicking "Preview"
    // more than once would stack multiple floating launchers on this dashboard page.
    document.querySelectorAll(`[data-aap-widget-host="${widget.publicId}"]`).forEach((el) => el.remove())
    document.querySelectorAll('script[data-aap-widget-preview]').forEach((el) => el.remove())

    const script = document.createElement('script')
    script.src = WIDGET_SCRIPT_URL
    script.dataset.widgetId = widget.publicId
    script.dataset.aapWidgetPreview = 'true'
    document.body.appendChild(script)
    setPreviewLoaded(true)
  }

  useEffect(() => {
    return () => {
      if (widget.publicId) {
        document.querySelectorAll(`[data-aap-widget-host="${widget.publicId}"]`).forEach((el) => el.remove())
      }
      document.querySelectorAll('script[data-aap-widget-preview]').forEach((el) => el.remove())
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  if (!WIDGET_SCRIPT_URL) {
    return (
      <Card title="Preview">
        <div className={styles.previewPlaceholder}>
          Set VITE_WIDGET_URL to preview the live widget here.
        </div>
      </Card>
    )
  }

  return (
    <Card title="Preview">
      {!previewLoaded ? (
        <div className={styles.previewPlaceholder}>
          <Button variant="secondary" onClick={handlePreview} disabled={!widget.enabled}>
            {widget.enabled ? 'Load live preview' : 'Enable the widget first to preview it'}
          </Button>
        </div>
      ) : (
        <p className={styles.note}>
          The real widget launcher has been loaded on this page -- look for it in the corner of your screen.
        </p>
      )}
    </Card>
  )
}
