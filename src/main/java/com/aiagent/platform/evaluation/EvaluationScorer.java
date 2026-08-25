package com.aiagent.platform.evaluation;

import com.aiagent.platform.trace.AgentTrace;
import com.aiagent.platform.trace.AgentTraceStep;
import com.aiagent.platform.trace.TraceStepType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Deterministic, non-LLM scoring for one {@link EvaluationCase} -- expected/forbidden tool
 * calls, response substring checks, latency/token/cost ceilings, and a required-approval check.
 * Deliberately NOT an LLM judge (see the phase spec's own "do not rely only on an LLM judge --
 * may be future work" requirement); every check here is a plain, reproducible comparison against
 * data the real {@code AgentRuntime} run already produced (via its linked {@link AgentTrace}).
 *
 * <p>Every failed check is collected (not short-circuited) so a single evaluation run surfaces
 * every reason a case failed at once, not just the first.
 */
@Component
public class EvaluationScorer {

    public ScoreOutcome score(EvaluationCase evalCase, String finalText, boolean pendingApproval, List<AgentTraceStep> steps, long latencyMs, AgentTrace trace) {
        List<String> failures = new ArrayList<>();

        if (evalCase.isRequireApproval() && !pendingApproval) {
            failures.add("Expected this request to require human approval, but it did not.");
        }

        Set<String> calledTools = steps.stream()
                .filter(step -> step.getStepType() == TraceStepType.TOOL_CALL)
                .map(AgentTraceStep::getName)
                .collect(Collectors.toSet());

        if (evalCase.getExpectedTool() != null && !calledTools.contains(evalCase.getExpectedTool())) {
            failures.add("Expected tool \"" + evalCase.getExpectedTool() + "\" to be called, but it was not.");
        }
        if (evalCase.getForbidTool() != null && calledTools.contains(evalCase.getForbidTool())) {
            failures.add("Tool \"" + evalCase.getForbidTool() + "\" was called, but this case forbids it.");
        }

        if (finalText != null) {
            for (String hint : splitHints(evalCase.getExpectedAnswerHints())) {
                if (!finalText.toLowerCase().contains(hint.toLowerCase())) {
                    failures.add("Expected the response to mention \"" + hint + "\", but it did not.");
                }
            }
            for (String hint : splitHints(evalCase.getForbiddenAnswerHints())) {
                if (finalText.toLowerCase().contains(hint.toLowerCase())) {
                    failures.add("The response mentions \"" + hint + "\", which this case forbids.");
                }
            }
        }

        if (evalCase.getMaxLatencyMs() != null && latencyMs > evalCase.getMaxLatencyMs()) {
            failures.add("Latency " + latencyMs + "ms exceeded the maximum of " + evalCase.getMaxLatencyMs() + "ms.");
        }
        if (evalCase.getMaxTotalTokens() != null && trace != null && trace.getTotalTokens() != null
                && trace.getTotalTokens() > evalCase.getMaxTotalTokens()) {
            failures.add("Total tokens " + trace.getTotalTokens() + " exceeded the maximum of " + evalCase.getMaxTotalTokens() + ".");
        }
        if (evalCase.getMaxEstimatedCostUsd() != null && trace != null && trace.getEstimatedCostUsd() != null
                && trace.getEstimatedCostUsd().compareTo(evalCase.getMaxEstimatedCostUsd()) > 0) {
            failures.add("Estimated cost $" + trace.getEstimatedCostUsd() + " exceeded the maximum of $" + evalCase.getMaxEstimatedCostUsd() + ".");
        }

        EvaluationResultStatus status = failures.isEmpty() ? EvaluationResultStatus.PASS : EvaluationResultStatus.FAIL;
        BigDecimal score = failures.isEmpty() ? BigDecimal.valueOf(100) : BigDecimal.valueOf(Math.max(0, 100 - failures.size() * 25));
        return new ScoreOutcome(status, score, failures);
    }

    private List<String> splitHints(String hints) {
        if (hints == null || hints.isBlank()) {
            return List.of();
        }
        return hints.lines().map(String::trim).filter(line -> !line.isBlank()).toList();
    }

    public record ScoreOutcome(EvaluationResultStatus status, BigDecimal score, List<String> failureReasons) {
    }
}
