import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../../hooks/useCurrentOrganization'
import { Breadcrumb } from '../../../components/ui/Breadcrumb'
import { CheckCircleIcon } from '../../../components/ui/icons'
import { BUILDER_STEPS, INITIAL_BUILDER_STATE, type BuilderState, type BuilderStepKey } from './builderState'
import { Step1Template } from './Step1Template'
import { Step2Identity } from './Step2Identity'
import { Step3Responsibilities } from './Step3Responsibilities'
import { Step4Knowledge } from './Step4Knowledge'
import { Step5Tools } from './Step5Tools'
import { Step6Channels } from './Step6Channels'
import { Step7Rules } from './Step7Rules'
import { Step8Test } from './Step8Test'
import { Step9Review } from './Step9Review'
import { Step10Deploy } from './Step10Deploy'
import styles from './AiEmployeeBuilderPage.module.css'

/**
 * The "Create your AI Employee" guided builder (Phase R3) -- a configuration/orchestration layer
 * over the existing Agent domain model and runtime, never a second one. Steps 1-3 are pure wizard
 * state; the real {@code Agent} is created at the end of the Identity step (see
 * {@code Step2Identity}) and every step from Knowledge onward configures that same, real,
 * already-persisted agent through the exact same APIs the Admin-facing agent tabs already use
 * (`AgentKnowledgeBasesTab`, `AgentToolsTab`, `AgentGuardrailsTab`, reused verbatim as step
 * content). There is no separate draft entity -- the freshly-created agent record IS the draft.
 */
export function AiEmployeeBuilderPage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const [stepIndex, setStepIndex] = useState(0)
  const [furthestStepIndex, setFurthestStepIndex] = useState(0)
  const [state, setState] = useState<BuilderState>(INITIAL_BUILDER_STATE)

  const currentStep = BUILDER_STEPS[stepIndex]

  function update(patch: Partial<BuilderState>) {
    setState((current) => ({ ...current, ...patch }))
  }

  function goToStep(index: number) {
    setStepIndex(index)
    setFurthestStepIndex((current) => Math.max(current, index))
  }

  function goNext() {
    goToStep(Math.min(stepIndex + 1, BUILDER_STEPS.length - 1))
  }

  function goBack() {
    goToStep(Math.max(stepIndex - 1, 0))
  }

  function handleStepClick(index: number) {
    if (index <= furthestStepIndex) {
      setStepIndex(index)
    }
  }

  const stepProps = {
    organizationId: organizationId!,
    state,
    update,
    onNext: goNext,
    onBack: goBack,
  }

  return (
    <div>
      <div className={styles.breadcrumbRow}>
        <Breadcrumb
          items={[
            { label: 'AI Employees', to: `/organizations/${organizationId}/agents` },
            { label: 'Create your AI Employee' },
          ]}
        />
      </div>

      <div className={styles.header}>
        <h1 className={styles.title}>Create your AI Employee</h1>
        <p className={styles.subtitle}>A few short steps to build, test, and deploy a new member of your AI workforce.</p>
      </div>

      <ol className={styles.stepper}>
        {BUILDER_STEPS.map((step, index) => {
          const isCompleted = index < furthestStepIndex || (index === furthestStepIndex && index < stepIndex)
          const isCurrent = index === stepIndex
          const isClickable = index <= furthestStepIndex
          return (
            <li key={step.key} className={styles.stepperItem}>
              <button
                type="button"
                className={styles.stepperButton}
                data-current={isCurrent}
                data-completed={isCompleted}
                disabled={!isClickable}
                onClick={() => handleStepClick(index)}
              >
                <span className={styles.stepperDot}>{isCompleted ? <CheckCircleIcon width={14} height={14} /> : index + 1}</span>
                <span className={styles.stepperLabel}>{step.label}</span>
              </button>
            </li>
          )
        })}
      </ol>

      <div className={styles.stepBody}>{renderStep(currentStep.key, stepProps, () => navigate(`/organizations/${organizationId}/agents`))}</div>
    </div>
  )
}

interface StepProps {
  organizationId: string
  state: BuilderState
  update: (patch: Partial<BuilderState>) => void
  onNext: () => void
  onBack: () => void
}

function renderStep(key: BuilderStepKey, props: StepProps, onFinish: () => void) {
  switch (key) {
    case 'template':
      return <Step1Template {...props} />
    case 'identity':
      return <Step2Identity {...props} />
    case 'responsibilities':
      return <Step3Responsibilities {...props} />
    case 'knowledge':
      return <Step4Knowledge {...props} />
    case 'tools':
      return <Step5Tools {...props} />
    case 'channels':
      return <Step6Channels {...props} />
    case 'rules':
      return <Step7Rules {...props} />
    case 'test':
      return <Step8Test {...props} />
    case 'review':
      return <Step9Review {...props} />
    case 'deploy':
      return <Step10Deploy {...props} onFinish={onFinish} />
  }
}
