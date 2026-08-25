-- Real-Time Voice V2 -- extends the existing voice_sessions row rather than creating a second
-- session table (see VoiceSession's Javadoc for why this state was deliberately added here
-- instead of a new RealtimeVoiceSession entity). Everything here is either a durable identity
-- (stream_token, media_stream_sid) or a coarse, occasionally-persisted snapshot of realtime state
-- for observability/recovery -- the actual hot-path per-connection state (open WebSocket handle,
-- in-flight STT/TTS cancellation flags) lives only in memory, in RealtimeSessionRegistry, and is
-- never persisted here.

ALTER TABLE voice_sessions
    ADD COLUMN stream_token VARCHAR(64),
    ADD COLUMN media_stream_sid VARCHAR(100),
    ADD COLUMN realtime_status VARCHAR(30),
    ADD COLUMN current_turn_version INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN last_activity_at TIMESTAMP;

-- Minted once when a session is created for a realtime call and handed to Twilio inside the
-- TwiML <Stream><Parameter> -- the WebSocket handler's "start" event must present this exact
-- value before anything else on that connection is trusted (see RealtimeMediaStreamHandler's
-- Javadoc). Multiple NULLs are safe under Postgres's unique-index semantics (every non-realtime,
-- V1 Gather/Say call simply never sets this column) -- identical precedent to
-- voice_sessions.external_call_id itself.
CREATE UNIQUE INDEX uq_voice_sessions_stream_token ON voice_sessions (stream_token);
