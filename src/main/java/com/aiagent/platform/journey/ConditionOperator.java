package com.aiagent.platform.journey;

/** Section 4's small, closed operator set. {@code IS_TRUE}/{@code IS_FALSE}/{@code IS_PRESENT}/{@code IS_NOT_PRESENT} never read {@code conditionValue}; every other operator requires it. */
public enum ConditionOperator {
    EQUALS,
    NOT_EQUALS,
    GREATER_THAN,
    LESS_THAN,
    GREATER_THAN_OR_EQUAL,
    LESS_THAN_OR_EQUAL,
    IS_TRUE,
    IS_FALSE,
    IS_PRESENT,
    IS_NOT_PRESENT,
    IN,
    NOT_IN
}
