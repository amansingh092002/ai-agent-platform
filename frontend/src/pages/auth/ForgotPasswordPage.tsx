import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { AuthLayout } from '../../layouts/AuthLayout'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Button } from '../../components/ui/Button'
import { authApi } from '../../api/auth'
import { toFriendlyError } from '../../utils/errors'
import styles from './AuthForm.module.css'

export function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [successMessage, setSuccessMessage] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    setIsSubmitting(true)
    try {
      const response = await authApi.forgotPassword({ email })
      setSuccessMessage(response.message)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <AuthLayout title="Forgot password" subtitle="We'll send password reset instructions to your email.">
      <form className={styles.form} onSubmit={handleSubmit}>
        {submitError && <p className={styles.submitError}>{submitError}</p>}
        {successMessage && <p className={styles.successMessage}>{successMessage}</p>}

        <FormField label="Email" htmlFor="email">
          <Input
            id="email"
            type="email"
            autoComplete="email"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </FormField>

        <Button type="submit" isLoading={isSubmitting}>
          Send reset instructions
        </Button>

        <p className={styles.centeredFooter}>
          Have a reset token already? <Link to="/reset-password">Reset your password</Link>
        </p>
        <p className={styles.centeredFooter}>
          <Link to="/login">Back to log in</Link>
        </p>
      </form>
    </AuthLayout>
  )
}
