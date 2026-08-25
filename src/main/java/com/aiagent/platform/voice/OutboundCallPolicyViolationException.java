package com.aiagent.platform.voice;

/** A single, safe, generic exception for every outbound-calling safeguard (quiet hours, rate limit, duplicate in-flight call, voice-minute quota exhausted) -- the caller never needs to distinguish which one fired to react correctly (retry later / do not retry), and none of these reasons are sensitive. */
public class OutboundCallPolicyViolationException extends RuntimeException {
    public OutboundCallPolicyViolationException(String message) {
        super(message);
    }
}
