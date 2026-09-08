package com.aiagent.platform.evaluation;

import com.aiagent.platform.journey.JourneyActionAttempt;
import com.aiagent.platform.journey.JourneyConditionEvaluation;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.journey.JourneyStepSnapshot;
import java.util.List;

/** Everything {@link EvaluationScorer#scoreJourney} needs -- the real rows {@link JourneyEvaluationExecutor} observed after driving one journey evaluation case's execution forward. {@code execution} is {@code null} only when none was ever created. */
public record JourneyCaseExecution(
        JourneyExecution execution, List<JourneyActionAttempt> attempts, List<JourneyConditionEvaluation> conditionEvaluations,
        List<JourneyStepSnapshot> steps) {

    public static JourneyCaseExecution notStarted() {
        return new JourneyCaseExecution(null, List.of(), List.of(), List.of());
    }
}
