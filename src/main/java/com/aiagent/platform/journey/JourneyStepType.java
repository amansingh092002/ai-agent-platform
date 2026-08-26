package com.aiagent.platform.journey;

/** V1's deliberately small, closed step vocabulary -- see the phase's own explicit "do not build a generic scripting language" requirement. */
public enum JourneyStepType {
    TRIGGER,
    WAIT,
    CONDITION,
    SEND_MESSAGE,
    MAKE_CALL,
    UPDATE_STAGE,
    HUMAN_HANDOFF,
    END
}
