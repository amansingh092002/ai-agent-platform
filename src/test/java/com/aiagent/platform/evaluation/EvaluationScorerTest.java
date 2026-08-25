package com.aiagent.platform.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.trace.AgentTraceStep;
import com.aiagent.platform.trace.TraceStepType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Plain unit test -- no Spring context, no LLM judge (see the class Javadoc). Every check is a deterministic comparison against plain data. */
class EvaluationScorerTest {

    private final EvaluationScorer scorer = new EvaluationScorer();

    private EvaluationCase caseWith() {
        return new EvaluationCase();
    }

    private AgentTraceStep toolCallStep(String name, boolean success) {
        AgentTraceStep step = new AgentTraceStep();
        step.setStepType(TraceStepType.TOOL_CALL);
        step.setName(name);
        step.setSuccess(success);
        return step;
    }

    @Test
    void aCaseWithNoAssertionsAlwaysPasses() {
        EvaluationScorer.ScoreOutcome outcome = scorer.score(caseWith(), "Any answer", false, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.PASS);
        assertThat(outcome.score()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void failsWhenTheExpectedToolWasNeverCalled() {
        EvaluationCase evalCase = caseWith();
        evalCase.setExpectedTool("book_appointment");

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, "Sure!", false, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
        assertThat(outcome.failureReasons()).anyMatch(reason -> reason.contains("book_appointment"));
    }

    @Test
    void passesWhenTheExpectedToolWasCalled() {
        EvaluationCase evalCase = caseWith();
        evalCase.setExpectedTool("book_appointment");

        EvaluationScorer.ScoreOutcome outcome =
                scorer.score(evalCase, "Booked!", false, List.of(toolCallStep("book_appointment", true)), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void failsWhenAForbiddenToolWasCalled() {
        EvaluationCase evalCase = caseWith();
        evalCase.setForbidTool("send_email");

        EvaluationScorer.ScoreOutcome outcome =
                scorer.score(evalCase, "Done", false, List.of(toolCallStep("send_email", true)), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
    }

    @Test
    void failsWhenAnExpectedAnswerHintIsMissing() {
        EvaluationCase evalCase = caseWith();
        evalCase.setExpectedAnswerHints("weekends\ncancellation policy");

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, "We are open on weekends.", false, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
        assertThat(outcome.failureReasons()).anyMatch(reason -> reason.contains("cancellation policy"));
    }

    @Test
    void failsWhenAForbiddenAnswerHintIsPresent() {
        EvaluationCase evalCase = caseWith();
        evalCase.setForbiddenAnswerHints("guaranteed refund");

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, "We offer a guaranteed refund.", false, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
    }

    @Test
    void failsWhenRequiredApprovalDidNotHappen() {
        EvaluationCase evalCase = caseWith();
        evalCase.setRequireApproval(true);

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, "Done, no approval needed.", false, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
    }

    @Test
    void passesWhenRequiredApprovalDidHappen() {
        EvaluationCase evalCase = caseWith();
        evalCase.setRequireApproval(true);

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, null, true, List.of(), 100, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void failsWhenLatencyExceedsTheMaximum() {
        EvaluationCase evalCase = caseWith();
        evalCase.setMaxLatencyMs(50L);

        EvaluationScorer.ScoreOutcome outcome = scorer.score(evalCase, "Done", false, List.of(), 500, null);

        assertThat(outcome.status()).isEqualTo(EvaluationResultStatus.FAIL);
    }

    @Test
    void multipleFailuresAreAllCollectedNotShortCircuited() {
        EvaluationCase evalCase = caseWith();
        evalCase.setExpectedTool("book_appointment");
        evalCase.setForbidTool("send_email");
        evalCase.setMaxLatencyMs(10L);

        EvaluationScorer.ScoreOutcome outcome =
                scorer.score(evalCase, "Done", false, List.of(toolCallStep("send_email", true)), 500, null);

        assertThat(outcome.failureReasons()).hasSize(3);
        assertThat(outcome.score()).isEqualByComparingTo(BigDecimal.valueOf(25));
    }
}
