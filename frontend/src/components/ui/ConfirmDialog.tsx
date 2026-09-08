import { useState } from 'react'
import { Modal } from './Modal'
import { Button } from './Button'
import styles from './ConfirmDialog.module.css'

interface ConfirmDialogProps {
  title: string
  description: string
  confirmLabel?: string
  cancelLabel?: string
  /** `danger` renders the confirm action in the destructive button style (delete/archive/remove
   * actions); `primary` is for confirmations that aren't inherently destructive. */
  tone?: 'danger' | 'primary'
  onConfirm: () => void | Promise<void>
  onCancel: () => void
}

/**
 * An accessible, on-brand replacement for `window.confirm()` -- built on the existing `Modal`
 * (same focus handling, Escape-to-close, overlay click-to-close) so every "are you sure?" prompt
 * in the app looks and behaves consistently instead of falling back to the browser's native,
 * unstyled confirm dialog.
 */
export function ConfirmDialog({
  title,
  description,
  confirmLabel = 'Confirm',
  cancelLabel = 'Cancel',
  tone = 'primary',
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const [isConfirming, setIsConfirming] = useState(false)

  async function handleConfirm() {
    setIsConfirming(true)
    try {
      await onConfirm()
    } finally {
      setIsConfirming(false)
    }
  }

  return (
    <Modal title={title} onClose={onCancel}>
      <p className={styles.description}>{description}</p>
      <div className={styles.actions}>
        <Button type="button" variant="secondary" onClick={onCancel} disabled={isConfirming}>
          {cancelLabel}
        </Button>
        <Button type="button" variant={tone === 'danger' ? 'danger' : 'primary'} onClick={handleConfirm} isLoading={isConfirming}>
          {confirmLabel}
        </Button>
      </div>
    </Modal>
  )
}
