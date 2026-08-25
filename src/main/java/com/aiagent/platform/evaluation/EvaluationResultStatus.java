package com.aiagent.platform.evaluation;

/** {@link #ERROR} is distinct from {@link #FAIL}: a case that scored badly is {@code FAIL}; a case whose execution itself blew up (provider failure, quota rejection, an unexpected exception) is {@code ERROR} -- never silently reported as a normal pass/fail. */
public enum EvaluationResultStatus {
    PASS,
    FAIL,
    ERROR
}
