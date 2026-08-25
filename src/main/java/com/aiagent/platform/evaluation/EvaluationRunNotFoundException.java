package com.aiagent.platform.evaluation;

public class EvaluationRunNotFoundException extends RuntimeException {

    public EvaluationRunNotFoundException() {
        super("Evaluation run not found");
    }
}
