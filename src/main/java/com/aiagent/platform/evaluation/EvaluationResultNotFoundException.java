package com.aiagent.platform.evaluation;

public class EvaluationResultNotFoundException extends RuntimeException {

    public EvaluationResultNotFoundException() {
        super("Evaluation result not found");
    }
}
