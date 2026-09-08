import { useId, useState, type ReactElement } from 'react'
import { cloneElement } from 'react'
import styles from './Tooltip.module.css'

interface TooltipTargetProps {
  'aria-describedby'?: string
  onMouseEnter?: () => void
  onMouseLeave?: () => void
  onFocus?: () => void
  onBlur?: () => void
}

/** Wraps a single focusable child (button, link, icon button) and shows `label` on hover/focus,
 * linked via aria-describedby so screen readers announce it too. Shows on focus (not just hover)
 * so keyboard users get the same information -- this is the whole reason to use this over the
 * native `title` attribute, which is mouse-only and inconsistently announced. */
export function Tooltip({ label, children }: { label: string; children: ReactElement<TooltipTargetProps> }) {
  const [visible, setVisible] = useState(false)
  const id = useId()

  return (
    <span className={styles.wrapper}>
      {cloneElement(children, {
        'aria-describedby': id,
        onMouseEnter: () => setVisible(true),
        onMouseLeave: () => setVisible(false),
        onFocus: () => setVisible(true),
        onBlur: () => setVisible(false),
      })}
      <span role="tooltip" id={id} className={styles.tooltip} data-visible={visible}>
        {label}
      </span>
    </span>
  )
}
