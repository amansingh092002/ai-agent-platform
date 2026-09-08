import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { VoiceSessionsTable } from './VoiceSessionsTable'
import type { VoiceSessionResponse } from '../../types/voice'

const SESSION: VoiceSessionResponse = {
  id: 'session-1',
  agentId: 'agent-1',
  direction: 'INBOUND',
  phoneNumber: '+15550001111',
  status: 'COMPLETED',
  startedAt: '2026-01-01T00:00:00',
  endedAt: '2026-01-01T00:05:00',
  durationSeconds: 300,
  outcome: 'APPOINTMENT_BOOKED',
  conversationId: null,
  transcriptAvailable: true,
  summary: null,
  usedRealtimeVoice: true,
}

describe('VoiceSessionsTable -- Client/Admin call history', () => {
  it('client mode shows Agent and Outcome columns and hides the technical Experience column', () => {
    render(<VoiceSessionsTable sessions={[SESSION]} mode="client" agentNameById={{ 'agent-1': 'Sales Assistant' }} />)

    expect(screen.getByText('Agent')).toBeInTheDocument()
    expect(screen.getByText('Sales Assistant')).toBeInTheDocument()
    expect(screen.getByText('Outcome')).toBeInTheDocument()
    expect(screen.getByText('APPOINTMENT BOOKED')).toBeInTheDocument()
    expect(screen.queryByText('Experience')).not.toBeInTheDocument()
    expect(screen.queryByText('Real-time')).not.toBeInTheDocument()
  })

  it('admin mode keeps the original Experience column and omits Agent/Outcome', () => {
    render(<VoiceSessionsTable sessions={[SESSION]} mode="admin" />)

    expect(screen.getByText('Experience')).toBeInTheDocument()
    expect(screen.getByText('Real-time')).toBeInTheDocument()
    expect(screen.queryByText('Outcome')).not.toBeInTheDocument()
  })
})
