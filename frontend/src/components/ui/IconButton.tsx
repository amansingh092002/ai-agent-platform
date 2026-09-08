import { forwardRef, type ButtonHTMLAttributes } from 'react'
import styles from './IconButton.module.css'

interface IconButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'ghost' | 'secondary'
  size?: 'sm' | 'md'
  /** Required, not optional -- an icon-only button with no accessible name is a dead end for
   * screen reader and keyboard users. */
  'aria-label': string
}

export const IconButton = forwardRef<HTMLButtonElement, IconButtonProps>(
  ({ variant = 'ghost', size = 'md', className, children, ...rest }, ref) => (
    <button
      ref={ref}
      type="button"
      className={[styles.button, styles[variant], styles[size], className].filter(Boolean).join(' ')}
      {...rest}
    >
      {children}
    </button>
  ),
)
IconButton.displayName = 'IconButton'
