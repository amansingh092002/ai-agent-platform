/**
 * Injected into the widget's own Shadow DOM root (see widget.ts) -- never into the host page's
 * document. Shadow DOM gives full, two-way style isolation: none of this can leak out onto the
 * host site, and none of the host site's stylesheets (resets, `* { box-sizing: ... }`,
 * third-party CSS frameworks, etc.) can leak in and distort this widget's own layout. All colors
 * route through the `--aap-theme-color` custom property, set inline per-widget from its fetched
 * config (see widget.ts) -- this stylesheet itself never hardcodes a specific organization's color.
 */
export const WIDGET_STYLES = `
  :host, * {
    box-sizing: border-box;
  }

  .aap-root {
    all: initial;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
    font-size: 14px;
    color: #1a1a1a;
    position: fixed;
    bottom: 20px;
    z-index: 2147483000;
  }
  .aap-root[data-position="BOTTOM_RIGHT"] { right: 20px; }
  .aap-root[data-position="BOTTOM_LEFT"] { left: 20px; }

  .aap-launcher {
    all: unset;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 56px;
    height: 56px;
    border-radius: 50%;
    background: var(--aap-theme-color, #4F46E5);
    box-shadow: 0 4px 14px rgba(0, 0, 0, 0.25);
    cursor: pointer;
    transition: transform 0.15s ease;
  }
  .aap-launcher:hover { transform: scale(1.05); }
  .aap-launcher svg { width: 26px; height: 26px; fill: #ffffff; }

  .aap-panel {
    position: absolute;
    bottom: 72px;
    width: 360px;
    max-width: calc(100vw - 40px);
    height: 520px;
    max-height: calc(100vh - 120px);
    background: #ffffff;
    border-radius: 16px;
    box-shadow: 0 12px 40px rgba(0, 0, 0, 0.2);
    display: flex;
    flex-direction: column;
    overflow: hidden;
    opacity: 0;
    transform: translateY(12px) scale(0.98);
    pointer-events: none;
    transition: opacity 0.16s ease, transform 0.16s ease;
  }
  .aap-root[data-position="BOTTOM_RIGHT"] .aap-panel { right: 0; }
  .aap-root[data-position="BOTTOM_LEFT"] .aap-panel { left: 0; }
  .aap-panel[data-open="true"] {
    opacity: 1;
    transform: translateY(0) scale(1);
    pointer-events: auto;
  }

  .aap-header {
    background: var(--aap-theme-color, #4F46E5);
    color: #ffffff;
    padding: 16px;
    display: flex;
    align-items: center;
    justify-content: space-between;
    flex-shrink: 0;
  }
  .aap-header-title { font-weight: 600; font-size: 15px; margin: 0; }
  .aap-close-button {
    all: unset;
    cursor: pointer;
    width: 28px;
    height: 28px;
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: 6px;
  }
  .aap-close-button:hover { background: rgba(255, 255, 255, 0.15); }
  .aap-close-button svg { width: 16px; height: 16px; fill: #ffffff; }

  .aap-messages {
    flex: 1;
    overflow-y: auto;
    padding: 16px;
    display: flex;
    flex-direction: column;
    gap: 10px;
    background: #f7f7f8;
  }

  .aap-welcome {
    background: #ffffff;
    border: 1px solid #e5e5e5;
    border-radius: 12px;
    padding: 10px 12px;
    color: #444444;
    align-self: flex-start;
    max-width: 85%;
    white-space: pre-wrap;
    word-break: break-word;
  }

  .aap-message {
    max-width: 85%;
    padding: 10px 12px;
    border-radius: 14px;
    line-height: 1.4;
    white-space: pre-wrap;
    word-break: break-word;
  }
  .aap-message[data-role="USER"] {
    align-self: flex-end;
    background: var(--aap-theme-color, #4F46E5);
    color: #ffffff;
    border-bottom-right-radius: 4px;
  }
  .aap-message[data-role="ASSISTANT"] {
    align-self: flex-start;
    background: #ffffff;
    border: 1px solid #e5e5e5;
    color: #1a1a1a;
    border-bottom-left-radius: 4px;
  }

  .aap-loading {
    align-self: flex-start;
    display: flex;
    gap: 4px;
    padding: 12px 14px;
    background: #ffffff;
    border: 1px solid #e5e5e5;
    border-radius: 14px;
    border-bottom-left-radius: 4px;
  }
  .aap-loading span {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: #999999;
    animation: aap-bounce 1.2s infinite ease-in-out;
  }
  .aap-loading span:nth-child(2) { animation-delay: 0.15s; }
  .aap-loading span:nth-child(3) { animation-delay: 0.3s; }
  @keyframes aap-bounce {
    0%, 60%, 100% { transform: translateY(0); opacity: 0.5; }
    30% { transform: translateY(-4px); opacity: 1; }
  }

  .aap-error {
    align-self: stretch;
    background: #fdecea;
    border: 1px solid #f5c2c0;
    color: #9c1c1c;
    border-radius: 10px;
    padding: 10px 12px;
    font-size: 13px;
  }

  .aap-input-row {
    flex-shrink: 0;
    display: flex;
    gap: 8px;
    padding: 12px;
    border-top: 1px solid #e5e5e5;
    background: #ffffff;
  }
  .aap-input {
    all: unset;
    flex: 1;
    box-sizing: border-box;
    border: 1px solid #d9d9d9;
    border-radius: 20px;
    padding: 9px 14px;
    font-size: 14px;
    color: #1a1a1a;
    max-height: 90px;
    overflow-y: auto;
  }
  .aap-input:focus { border-color: var(--aap-theme-color, #4F46E5); }

  .aap-send-button {
    all: unset;
    cursor: pointer;
    width: 36px;
    height: 36px;
    border-radius: 50%;
    background: var(--aap-theme-color, #4F46E5);
    display: flex;
    align-items: center;
    justify-content: center;
    flex-shrink: 0;
  }
  .aap-send-button[disabled] { opacity: 0.5; cursor: default; }
  .aap-send-button svg { width: 16px; height: 16px; fill: #ffffff; }

  @media (max-width: 480px) {
    .aap-panel {
      position: fixed;
      inset: 0;
      width: 100%;
      height: 100%;
      max-width: 100%;
      max-height: 100%;
      border-radius: 0;
    }
    .aap-root[data-position="BOTTOM_RIGHT"] .aap-panel,
    .aap-root[data-position="BOTTOM_LEFT"] .aap-panel {
      right: auto;
      left: auto;
    }
  }
`
