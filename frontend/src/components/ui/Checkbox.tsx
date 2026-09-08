import { forwardRef, type InputHTMLAttributes, type ReactNode } from 'react'
import styles from './Checkbox.module.css'

interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label: ReactNode
}

/** A styled `<input type="checkbox">` -- still a real checkbox (role="checkbox", native keyboard
 * behavior, works with `getByRole('checkbox', { name })`), just visually replaced via CSS instead
 * of left as the browser default. Use for genuine multi-select lists; for a single on/off setting,
 * prefer {@link Switch}. */
export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(({ label, className, id, ...rest }, ref) => {
  const inputId = id ?? rest.name
  return (
    <label className={[styles.row, className].filter(Boolean).join(' ')} htmlFor={inputId}>
      <span className={styles.box}>
        <input ref={ref} id={inputId} type="checkbox" className={styles.input} {...rest} />
        <svg className={styles.check} viewBox="0 0 16 16" aria-hidden="true">
          <path d="M3.5 8.5l3 3 6-6" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </span>
      <span>{label}</span>
    </label>
  )
})
Checkbox.displayName = 'Checkbox'
