var C=Object.defineProperty;var k=(r,i,l)=>i in r?C(r,i,{enumerable:!0,configurable:!0,writable:!0,value:l}):r[i]=l;var n=(r,i,l)=>k(r,typeof i!="symbol"?i+"":i,l);(function(){"use strict";const r="http://localhost:8089";class i extends Error{constructor(a,t,s){super(t);n(this,"status");n(this,"errorCode");this.status=a,this.errorCode=s}}async function l(o){let e="Something went wrong. Please try again.",a=null;try{const t=await o.json();t.message&&(e=t.message),a=t.errorCode}catch{}throw new i(o.status,e,a)}async function u(o){const e=await fetch(`${r}/api/public/widgets/${encodeURIComponent(o)}/config`,{method:"GET",headers:{Accept:"application/json"}});return e.ok?await e.json():l(e)}async function f(o,e,a){const t=await fetch(`${r}/api/public/widgets/${encodeURIComponent(o)}/chat`,{method:"POST",headers:{"Content-Type":"application/json",Accept:"application/json"},body:JSON.stringify({conversationId:e,message:a})});return t.ok?await t.json():l(t)}const g='<svg viewBox="0 0 24 24" xmlns="http://www.w3.org/2000/svg"><path d="M4 4h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H8l-4.6 3.8A1 1 0 0 1 2 20V5a1 1 0 0 1 1-1h1z"/></svg>',m='<svg viewBox="0 0 24 24" xmlns="http://www.w3.org/2000/svg"><path d="M18.3 5.71 12 12.01l-6.3-6.3-1.4 1.42 6.29 6.29-6.3 6.3 1.42 1.4 6.29-6.29 6.3 6.3 1.4-1.42-6.29-6.29 6.3-6.3z"/></svg>',b='<svg viewBox="0 0 24 24" xmlns="http://www.w3.org/2000/svg"><path d="M3 20v-6l8-2-8-2V4l19 8z"/></svg>',x="aap-widget:";function c(o){return`${x}${o}:conversationId`}function w(o){try{return window.localStorage.getItem(c(o))}catch{return null}}function E(o,e){try{window.localStorage.setItem(c(o),e)}catch{}}const v=`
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
`;class y{constructor(e){n(this,"config");n(this,"hostElement");n(this,"shadowRoot");n(this,"panelEl");n(this,"messagesEl");n(this,"inputEl");n(this,"sendButtonEl");n(this,"conversationId");n(this,"isOpen",!1);n(this,"isSending",!1);n(this,"loadingEl",null);n(this,"errorEl",null);this.config=e,this.conversationId=w(e.publicId),this.hostElement=document.createElement("div"),this.hostElement.setAttribute("data-aap-widget-host",e.publicId),this.shadowRoot=this.hostElement.attachShadow({mode:"open"});const a=document.createElement("style");a.textContent=v,this.shadowRoot.appendChild(a);const t=document.createElement("div");t.className="aap-root",t.setAttribute("data-position",e.launcherPosition),t.style.setProperty("--aap-theme-color",e.themeColor);const s=document.createElement("div");s.className="aap-panel",s.setAttribute("role","dialog"),s.setAttribute("aria-label",e.title),s.setAttribute("data-open","false");const S=this.buildHeader(),d=document.createElement("div");d.className="aap-messages";const p=this.buildInputRow();s.append(S,d,p);const I=this.buildLauncher();t.append(s,I),this.shadowRoot.appendChild(t),document.body.appendChild(this.hostElement),this.panelEl=s,this.messagesEl=d,this.inputEl=p.querySelector(".aap-input"),this.sendButtonEl=p.querySelector(".aap-send-button"),this.renderWelcomeMessage()}get root(){return this.shadowRoot}destroy(){this.hostElement.remove()}buildHeader(){const e=document.createElement("div");e.className="aap-header";const a=document.createElement("p");a.className="aap-header-title",a.textContent=this.config.title;const t=document.createElement("button");return t.type="button",t.className="aap-close-button",t.setAttribute("aria-label","Close chat"),t.innerHTML=m,t.addEventListener("click",()=>this.setOpen(!1)),e.append(a,t),e}buildInputRow(){const e=document.createElement("div");e.className="aap-input-row";const a=document.createElement("textarea");a.className="aap-input",a.rows=1,a.placeholder=this.config.placeholderText,a.addEventListener("keydown",s=>{s.key==="Enter"&&!s.shiftKey&&(s.preventDefault(),this.handleSend())});const t=document.createElement("button");return t.type="button",t.className="aap-send-button",t.setAttribute("aria-label","Send message"),t.innerHTML=b,t.addEventListener("click",()=>void this.handleSend()),e.append(a,t),e}buildLauncher(){const e=document.createElement("button");return e.type="button",e.className="aap-launcher",e.setAttribute("aria-label",`Open chat: ${this.config.title}`),e.innerHTML=g,e.addEventListener("click",()=>this.setOpen(!this.isOpen)),e}setOpen(e){this.isOpen=e,this.panelEl.setAttribute("data-open",String(e)),e&&this.inputEl.focus()}renderWelcomeMessage(){if(!this.config.welcomeMessage)return;const e=document.createElement("div");e.className="aap-welcome",e.textContent=this.config.welcomeMessage,this.messagesEl.appendChild(e)}appendMessage(e){const a=document.createElement("div");a.className="aap-message",a.setAttribute("data-role",e.role),a.textContent=e.content,this.messagesEl.appendChild(a),this.scrollToBottom()}setSending(e){this.isSending=e,this.sendButtonEl.disabled=e,this.inputEl.disabled=e,e?(this.loadingEl=document.createElement("div"),this.loadingEl.className="aap-loading",this.loadingEl.setAttribute("aria-label","Assistant is typing"),this.loadingEl.append(document.createElement("span"),document.createElement("span"),document.createElement("span")),this.messagesEl.appendChild(this.loadingEl),this.scrollToBottom()):this.loadingEl&&(this.loadingEl.remove(),this.loadingEl=null)}showError(e){var a;(a=this.errorEl)==null||a.remove(),this.errorEl=document.createElement("div"),this.errorEl.className="aap-error",this.errorEl.textContent=e,this.messagesEl.appendChild(this.errorEl),this.scrollToBottom()}scrollToBottom(){this.messagesEl.scrollTop=this.messagesEl.scrollHeight}async handleSend(){var a;const e=this.inputEl.value.trim();if(!(!e||this.isSending)){(a=this.errorEl)==null||a.remove(),this.errorEl=null,this.appendMessage({id:`local-${Date.now()}`,role:"USER",content:e}),this.inputEl.value="",this.setSending(!0);try{const t=await f(this.config.publicId,this.conversationId,e);this.conversationId=t.conversationId,E(this.config.publicId,t.conversationId),t.state==="COMPLETED"&&t.message?this.appendMessage({id:t.message.id,role:"ASSISTANT",content:t.message.content}):this.appendMessage({id:`system-${Date.now()}`,role:"ASSISTANT",content:t.safeMessage??"I'll get back to you on that shortly."})}catch(t){const s=t instanceof i&&t.status!==500?t.message:"Sorry, something went wrong. Please try again.";this.showError(s)}finally{this.setSending(!1)}}}}function T(){const o=document.currentScript;if(o!=null&&o.dataset.widgetId)return o.dataset.widgetId;const e=document.querySelector("script[data-widget-id]");return(e==null?void 0:e.dataset.widgetId)??null}async function h(){const o=T();if(!o){console.error("[ai-agent-widget] Missing required data-widget-id attribute on the embed <script> tag.");return}try{const e=await u(o);new y(e)}catch{}}document.readyState==="loading"?document.addEventListener("DOMContentLoaded",()=>void h()):h()})();
