package com.aiagent.platform.evaluation;

/**
 * Phase Q1.1: which execution path {@code EvaluationRunner} sends this case through. {@code CHAT}
 * (the default -- see {@link EvaluationCase#getCaseType()}) is Phase L's original path (a single
 * user message through {@code ChatService}); {@code JOURNEY} drives a {@code JourneyExecution}
 * through the real {@code JourneyExecutionRunner} in dry-run mode instead. Deliberately just these
 * two -- see the phase's own "do not create a separate runner hierarchy unless necessary"
 * requirement.
 */
public enum EvaluationCaseType {
    CHAT,
    JOURNEY
}
