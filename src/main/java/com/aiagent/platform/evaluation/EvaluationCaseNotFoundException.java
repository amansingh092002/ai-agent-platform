package com.aiagent.platform.evaluation;

public class EvaluationCaseNotFoundException extends RuntimeException {

    public EvaluationCaseNotFoundException() {
        super("Evaluation case not found");
    }
}
