import { forwardRef, type ButtonHTMLAttributes } from 'react'
import styles from './Button.module.css'

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'danger' | 'ghost'
  size?: 'sm' | 'md' | 'lg'
  isLoading?: boolean
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(
  ({ variant = 'primary', size = 'md', isLoading = false, disabled, className, children, ...rest }, ref) => {
    return (
      <button
        ref={ref}
        className={[styles.button, styles[variant], size !== 'md' ? styles[size] : '', className].filter(Boolean).join(' ')}
        disabled={disabled || isLoading}
        {...rest}
      >
        {isLoading ? 'Please wait...' : children}
      </button>
    )
  },
)
Button.displayName = 'Button'
