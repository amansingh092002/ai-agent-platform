package com.aiagent.platform.trace;

/** Spring Data interface projection for {@link AgentTraceStepRepository#countGuardrailStepsByReason} -- Phase O's "where is the AI being limited by policy?" analytics (section 22), read directly from the EXISTING trace data, never a duplicated outcome-event copy of it. */
public interface GuardrailReasonProjection {

    String getReason();

    boolean isSuccess();

    long getCount();
}
