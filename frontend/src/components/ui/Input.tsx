import { forwardRef, type InputHTMLAttributes } from 'react'
import styles from './Input.module.css'

export const Input = forwardRef<HTMLInputElement, InputHTMLAttributes<HTMLInputElement>>(({ className, ...rest }, ref) => (
  <input ref={ref} className={[styles.input, className].filter(Boolean).join(' ')} {...rest} />
))
Input.displayName = 'Input'

export const Textarea = forwardRef<HTMLTextAreaElement, React.TextareaHTMLAttributes<HTMLTextAreaElement>>(
  ({ className, ...rest }, ref) => (
    <textarea ref={ref} className={[styles.input, styles.textarea, className].filter(Boolean).join(' ')} {...rest} />
  ),
)
Textarea.displayName = 'Textarea'

export const Select = forwardRef<HTMLSelectElement, React.SelectHTMLAttributes<HTMLSelectElement>>(
  ({ className, children, ...rest }, ref) => (
    <select ref={ref} className={[styles.input, styles.select, className].filter(Boolean).join(' ')} {...rest}>
      {children}
    </select>
  ),
)
Select.displayName = 'Select'
