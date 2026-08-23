import { useState, type FormEvent } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { AuthLayout } from '../../layouts/AuthLayout'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Button } from '../../components/ui/Button'
import { authApi } from '../../api/auth'
import { toFriendlyError } from '../../utils/errors'
import styles from './AuthForm.module.css'

export function ResetPasswordPage() {
  const [searchParams] = useSearchParams()
  const navigate = useNavigate()
  const [resetToken, setResetToken] = useState(searchParams.get('token') ?? '')
  const [newPassword, setNewPassword] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [successMessage, setSuccessMessage] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)
    setIsSubmitting(true)
    try {
      const response = await authApi.resetPassword({ resetToken, newPassword })
      setSuccessMessage(response.message)
      setTimeout(() => navigate('/login', { replace: true }), 1500)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <AuthLayout title="Reset password" subtitle="Paste your reset token and choose a new password.">
      <form className={styles.form} onSubmit={handleSubmit}>
        {submitError && <p className={styles.submitError}>{submitError}</p>}
        {successMessage && <p className={styles.successMessage}>{successMessage} Redirecting to log in...</p>}

        <FormField label="Reset token" htmlFor="resetToken">
          <Input id="resetToken" required value={resetToken} onChange={(e) => setResetToken(e.target.value)} />
        </FormField>

        <FormField label="New password" htmlFor="newPassword" hint="At least 8 characters.">
          <Input
            id="newPassword"
            type="password"
            autoComplete="new-password"
            required
            minLength={8}
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
          />
        </FormField>

        <Button type="submit" isLoading={isSubmitting}>
          Reset password
        </Button>

        <p className={styles.centeredFooter}>
          <Link to="/login">Back to log in</Link>
        </p>
      </form>
    </AuthLayout>
  )
}
