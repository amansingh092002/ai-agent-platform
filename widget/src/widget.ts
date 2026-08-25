import { sendChatMessage, WidgetApiError } from './api'
import { CHAT_BUBBLE_ICON, CLOSE_ICON, SEND_ICON } from './icons'
import { loadConversationId, saveConversationId } from './storage'
import { WIDGET_STYLES } from './styles'
import type { DisplayMessage, PublicWidgetConfig } from './types'

/**
 * Owns one widget's entire UI and behavior, rendered inside its own Shadow DOM root (attached to
 * a plain host <div> appended to document.body). Shadow DOM gives full CSS isolation in both
 * directions regardless of open/closed mode -- neither this widget's styles nor the host page's
 * styles cross the boundary; "open" mode is used only so this widget's own DOM stays reachable
 * for testing and legitimate host-page introspection, not because closed mode would add any
 * real security boundary here (there is no secret in this DOM to protect from the host page --
 * every value in it came from the public config endpoint or is about to be sent to the public
 * chat endpoint anyway).
 *
 * All rendered content -- chat messages, and the title/welcome/placeholder text from the
 * widget's own config -- is set via `textContent`, never `innerHTML`: this widget treats every
 * one of those strings as untrusted, including the assistant's replies. An LLM's output is never
 * rendered as HTML or parsed as Markdown here; line breaks are still preserved visually through
 * CSS alone (`white-space: pre-wrap`, see styles.ts).
 */
export class ChatWidget {
  private readonly config: PublicWidgetConfig
  private readonly hostElement: HTMLDivElement
  private readonly shadowRoot: ShadowRoot
  private readonly panelEl: HTMLDivElement
  private readonly messagesEl: HTMLDivElement
  private readonly inputEl: HTMLTextAreaElement
  private readonly sendButtonEl: HTMLButtonElement

  private conversationId: string | null
  private isOpen = false
  private isSending = false
  private loadingEl: HTMLDivElement | null = null
  private errorEl: HTMLDivElement | null = null

  constructor(config: PublicWidgetConfig) {
    this.config = config
    this.conversationId = loadConversationId(config.publicId)

    this.hostElement = document.createElement('div')
    this.hostElement.setAttribute('data-aap-widget-host', config.publicId)
    this.shadowRoot = this.hostElement.attachShadow({ mode: 'open' })

    const styleEl = document.createElement('style')
    styleEl.textContent = WIDGET_STYLES
    this.shadowRoot.appendChild(styleEl)

    const root = document.createElement('div')
    root.className = 'aap-root'
    root.setAttribute('data-position', config.launcherPosition)
    root.style.setProperty('--aap-theme-color', config.themeColor)

    const panel = document.createElement('div')
    panel.className = 'aap-panel'
    panel.setAttribute('role', 'dialog')
    panel.setAttribute('aria-label', config.title)
    panel.setAttribute('data-open', 'false')

    const header = this.buildHeader()
    const messages = document.createElement('div')
    messages.className = 'aap-messages'
    const inputRow = this.buildInputRow()

    panel.append(header, messages, inputRow)

    const launcher = this.buildLauncher()

    root.append(panel, launcher)
    this.shadowRoot.appendChild(root)
    document.body.appendChild(this.hostElement)

    this.panelEl = panel
    this.messagesEl = messages
    this.inputEl = inputRow.querySelector('.aap-input') as HTMLTextAreaElement
    this.sendButtonEl = inputRow.querySelector('.aap-send-button') as HTMLButtonElement

    this.renderWelcomeMessage()
  }

  /** Exposed for tests -- inspects the widget's own rendered DOM inside its Shadow DOM root. */
  get root(): ShadowRoot {
    return this.shadowRoot
  }

  /** Removes this widget entirely from the host page -- exposed for tests to clean up between cases. */
  destroy(): void {
    this.hostElement.remove()
  }

  private buildHeader(): HTMLDivElement {
    const header = document.createElement('div')
    header.className = 'aap-header'

    const title = document.createElement('p')
    title.className = 'aap-header-title'
    title.textContent = this.config.title

    const closeButton = document.createElement('button')
    closeButton.type = 'button'
    closeButton.className = 'aap-close-button'
    closeButton.setAttribute('aria-label', 'Close chat')
    closeButton.innerHTML = CLOSE_ICON
    closeButton.addEventListener('click', () => this.setOpen(false))

    header.append(title, closeButton)
    return header
  }

  private buildInputRow(): HTMLDivElement {
    const row = document.createElement('div')
    row.className = 'aap-input-row'

    const input = document.createElement('textarea')
    input.className = 'aap-input'
    input.rows = 1
    input.placeholder = this.config.placeholderText
    input.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' && !event.shiftKey) {
        event.preventDefault()
        void this.handleSend()
      }
    })

    const sendButton = document.createElement('button')
    sendButton.type = 'button'
    sendButton.className = 'aap-send-button'
    sendButton.setAttribute('aria-label', 'Send message')
    sendButton.innerHTML = SEND_ICON
    sendButton.addEventListener('click', () => void this.handleSend())

    row.append(input, sendButton)
    return row
  }

  private buildLauncher(): HTMLButtonElement {
    const launcher = document.createElement('button')
    launcher.type = 'button'
    launcher.className = 'aap-launcher'
    launcher.setAttribute('aria-label', `Open chat: ${this.config.title}`)
    launcher.innerHTML = CHAT_BUBBLE_ICON
    launcher.addEventListener('click', () => this.setOpen(!this.isOpen))
    return launcher
  }

  private setOpen(open: boolean): void {
    this.isOpen = open
    this.panelEl.setAttribute('data-open', String(open))
    if (open) {
      this.inputEl.focus()
    }
  }

  private renderWelcomeMessage(): void {
    if (!this.config.welcomeMessage) {
      return
    }
    const bubble = document.createElement('div')
    bubble.className = 'aap-welcome'
    bubble.textContent = this.config.welcomeMessage
    this.messagesEl.appendChild(bubble)
  }

  private appendMessage(message: DisplayMessage): void {
    const bubble = document.createElement('div')
    bubble.className = 'aap-message'
    bubble.setAttribute('data-role', message.role)
    bubble.textContent = message.content
    this.messagesEl.appendChild(bubble)
    this.scrollToBottom()
  }

  private setSending(sending: boolean): void {
    this.isSending = sending
    this.sendButtonEl.disabled = sending
    this.inputEl.disabled = sending

    if (sending) {
      this.loadingEl = document.createElement('div')
      this.loadingEl.className = 'aap-loading'
      this.loadingEl.setAttribute('aria-label', 'Assistant is typing')
      this.loadingEl.append(document.createElement('span'), document.createElement('span'), document.createElement('span'))
      this.messagesEl.appendChild(this.loadingEl)
      this.scrollToBottom()
    } else if (this.loadingEl) {
      this.loadingEl.remove()
      this.loadingEl = null
    }
  }

  private showError(message: string): void {
    this.errorEl?.remove()
    this.errorEl = document.createElement('div')
    this.errorEl.className = 'aap-error'
    this.errorEl.textContent = message
    this.messagesEl.appendChild(this.errorEl)
    this.scrollToBottom()
  }

  private scrollToBottom(): void {
    this.messagesEl.scrollTop = this.messagesEl.scrollHeight
  }

  private async handleSend(): Promise<void> {
    const text = this.inputEl.value.trim()
    if (!text || this.isSending) {
      return
    }

    this.errorEl?.remove()
    this.errorEl = null
    this.appendMessage({ id: `local-${Date.now()}`, role: 'USER', content: text })
    this.inputEl.value = ''
    this.setSending(true)

    try {
      const response = await sendChatMessage(this.config.publicId, this.conversationId, text)
      this.conversationId = response.conversationId
      saveConversationId(this.config.publicId, response.conversationId)
      if (response.state === 'COMPLETED' && response.message) {
        this.appendMessage({
          id: response.message.id,
          role: 'ASSISTANT',
          content: response.message.content,
        })
      } else {
        // APPROVAL_REQUIRED/FAILED never carry a tool name or arguments -- only this generic,
        // pre-approved-safe text (see ChatResponse's Javadoc on the backend). There is nothing
        // else for the widget to poll or wait on here; the visitor simply sees this message.
        this.appendMessage({
          id: `system-${Date.now()}`,
          role: 'ASSISTANT',
          content: response.safeMessage ?? "I'll get back to you on that shortly.",
        })
      }
    } catch (error) {
      const message =
        error instanceof WidgetApiError && error.status !== 500
          ? error.message
          : 'Sorry, something went wrong. Please try again.'
      this.showError(message)
    } finally {
      this.setSending(false)
    }
  }
}
