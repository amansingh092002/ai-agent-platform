import { forwardRef, type InputHTMLAttributes, type ReactNode } from 'react'
import styles from './Switch.module.css'

interface SwitchProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label: ReactNode
}

/** A styled `<input type="checkbox">` presented as an on/off toggle track -- still queryable via
 * `getByRole('checkbox', { name })`, same as a plain checkbox; only the visual differs. Use for a
 * single boolean setting ("Allow the AI to hand off to a human"); for a multi-select list of
 * options, prefer {@link Checkbox}. */
export const Switch = forwardRef<HTMLInputElement, SwitchProps>(({ label, className, id, ...rest }, ref) => {
  const inputId = id ?? rest.name
  return (
    <label className={[styles.row, className].filter(Boolean).join(' ')} htmlFor={inputId}>
      <span className={styles.track}>
        <input ref={ref} id={inputId} type="checkbox" className={styles.input} {...rest} />
        <span className={styles.thumb} />
      </span>
      <span>{label}</span>
    </label>
  )
})
Switch.displayName = 'Switch'
