import type { ReactNode } from 'react'
import styles from './FormField.module.css'

interface FormFieldProps {
  label: string
  htmlFor: string
  error?: string
  hint?: string
  /** Renders a small required-field marker next to the label. Purely visual -- put the actual
   * `required` attribute on the input itself for real validation/semantics. */
  required?: boolean
  children: ReactNode
}

export function FormField({ label, htmlFor, error, hint, required, children }: FormFieldProps) {
  return (
    <div className={styles.field}>
      {/* The required marker is a CSS ::after (data-required), not DOM text -- so it never
       * changes the label's textContent and can't break `getByLabelText('Business name')`-style
       * exact-match queries the moment a field turns required. */}
      <label className={styles.label} htmlFor={htmlFor} data-required={required || undefined}>
        {label}
      </label>
      {children}
      {error ? <p className={styles.error}>{error}</p> : hint ? <p className={styles.hint}>{hint}</p> : null}
    </div>
  )
}
