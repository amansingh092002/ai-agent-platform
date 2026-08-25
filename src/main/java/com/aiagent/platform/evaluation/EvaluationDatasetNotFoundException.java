package com.aiagent.platform.evaluation;

public class EvaluationDatasetNotFoundException extends RuntimeException {

    public EvaluationDatasetNotFoundException() {
        super("Evaluation dataset not found");
    }
}
