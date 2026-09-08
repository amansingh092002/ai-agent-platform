import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from 'react'
import { CheckCircleIcon, InfoCircleIcon, XCircleIcon } from './icons'
import styles from './Toast.module.css'

type ToastTone = 'success' | 'info' | 'danger'

interface ToastItem {
  id: number
  tone: ToastTone
  message: string
}

interface ToastContextValue {
  showToast: (message: string, tone?: ToastTone) => void
}

const ToastContext = createContext<ToastContextValue | undefined>(undefined)

const ICONS: Record<ToastTone, typeof InfoCircleIcon> = {
  success: CheckCircleIcon,
  info: InfoCircleIcon,
  danger: XCircleIcon,
}

const AUTO_DISMISS_MS = 4000

/**
 * A transient, self-dismissing confirmation -- for "Invitation sent", "Member removed", etc.
 * Distinct from the existing inline `<p className={styles.error}>`-style form errors (which stay
 * on screen next to the field they explain) and from {@link Alert} (a persistent page banner):
 * a toast is for an action that already succeeded and doesn't need to keep occupying space.
 * Mount `ToastProvider` once near the app root; call `useToast().showToast(...)` from anywhere
 * inside it.
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([])
  const nextId = useRef(0)

  const showToast = useCallback((message: string, tone: ToastTone = 'success') => {
    const id = nextId.current++
    setToasts((current) => [...current, { id, tone, message }])
    setTimeout(() => {
      setToasts((current) => current.filter((toast) => toast.id !== id))
    }, AUTO_DISMISS_MS)
  }, [])

  const value = useMemo(() => ({ showToast }), [showToast])

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className={styles.viewport} role="status" aria-live="polite">
        {toasts.map((toast) => {
          const Icon = ICONS[toast.tone]
          return (
            <div key={toast.id} className={styles.toast} data-tone={toast.tone}>
              <Icon width={18} height={18} aria-hidden="true" />
              <span>{toast.message}</span>
            </div>
          )
        })}
      </div>
    </ToastContext.Provider>
  )
}

// A context file exporting both its provider component and its accompanying hook is the
// standard, intentional pattern here (see also AuthContext.tsx); only affects Fast Refresh
// granularity, not correctness.
// eslint-disable-next-line react-refresh/only-export-components
export function useToast(): ToastContextValue {
  const context = useContext(ToastContext)
  if (!context) {
    throw new Error('useToast must be used within a ToastProvider')
  }
  return context
}
