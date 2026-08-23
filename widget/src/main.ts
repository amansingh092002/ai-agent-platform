import { fetchWidgetConfig } from './api'
import { ChatWidget } from './widget'

/**
 * Entry point -- this whole file runs the instant the embed snippet's `<script>` tag executes
 * (an IIFE, not a module: see vite.config.ts's `formats: ['iife']`), exactly matching the
 * documented snippet shape:
 *   <script src="https://YOUR-WIDGET-DOMAIN/widget.js" data-widget-id="PUBLIC_WIDGET_ID"></script>
 *
 * `document.currentScript` reliably identifies that exact `<script>` element only while a
 * plain, synchronous (no `async`/`defer`) script is executing -- true for the snippet above. The
 * `data-widget-id` attribute query is a fallback for any host page that embeds this differently.
 */
function resolvePublicWidgetId(): string | null {
  const currentScript = document.currentScript as HTMLScriptElement | null
  if (currentScript?.dataset.widgetId) {
    return currentScript.dataset.widgetId
  }
  const fallback = document.querySelector<HTMLScriptElement>('script[data-widget-id]')
  return fallback?.dataset.widgetId ?? null
}

async function bootstrap(): Promise<void> {
  const publicId = resolvePublicWidgetId()
  if (!publicId) {
    console.error('[ai-agent-widget] Missing required data-widget-id attribute on the embed <script> tag.')
    return
  }

  try {
    const config = await fetchWidgetConfig(publicId)
    new ChatWidget(config)
  } catch {
    // Nonexistent widget id, disabled widget, or an origin this widget's owner didn't allow --
    // all deliberately indistinguishable from this widget's side (see PublicWidgetService).
    // Rendering nothing is the only safe behavior on someone else's website: a broken launcher
    // that opens onto perpetual errors would be worse than no launcher at all.
  }
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', () => void bootstrap())
} else {
  void bootstrap()
}
