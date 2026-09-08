import { useState, type FormEvent } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { AuthLayout } from '../../layouts/AuthLayout'
import { FormField } from '../../components/ui/FormField'
import { Input } from '../../components/ui/Input'
import { Button } from '../../components/ui/Button'
import { authApi } from '../../api/auth'
import { toFriendlyError } from '../../utils/errors'
import styles from './AuthForm.module.css'

/**
 * Where a client lands from their invitation email to set their own password and activate their
 * account (Phase R1.1) -- the admin who invited them never sees or sets this password. The token
 * in the URL is the sole authorization; this page requires no prior login.
 */
export function AcceptInvitationPage() {
  const [searchParams] = useSearchParams()
  const navigate = useNavigate()
  const token = searchParams.get('token') ?? ''
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [successMessage, setSuccessMessage] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitError(null)

    if (!token) {
      setSubmitError('This invitation link is missing its token. Ask for a new invitation.')
      return
    }
    if (password.length < 8) {
      setSubmitError('Password must be at least 8 characters.')
      return
    }
    if (password !== confirmPassword) {
      setSubmitError('Passwords do not match.')
      return
    }

    setIsSubmitting(true)
    try {
      const response = await authApi.acceptInvitation({ token, password })
      setSuccessMessage(response.message)
      setTimeout(() => navigate('/login', { replace: true }), 1500)
    } catch (error) {
      setSubmitError(toFriendlyError(error).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <AuthLayout title="Activate your account" subtitle="Choose a password to finish setting up your account.">
      <form className={styles.form} onSubmit={handleSubmit}>
        {submitError && <p className={styles.submitError}>{submitError}</p>}
        {successMessage && <p className={styles.successMessage}>{successMessage} Redirecting to log in...</p>}

        <FormField label="Password" htmlFor="password" hint="At least 8 characters.">
          <Input
            id="password"
            type="password"
            autoComplete="new-password"
            autoFocus
            required
            minLength={8}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </FormField>

        <FormField label="Confirm password" htmlFor="confirmPassword">
          <Input
            id="confirmPassword"
            type="password"
            autoComplete="new-password"
            required
            minLength={8}
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
          />
        </FormField>

        <Button type="submit" isLoading={isSubmitting}>
          Activate account
        </Button>

        <p className={styles.centeredFooter}>
          <Link to="/login">Back to log in</Link>
        </p>
      </form>
    </AuthLayout>
  )
}
