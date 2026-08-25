package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Covers the phase's explicit tool-call-assembly requirements: fragmented JSON, fragmented indices, oversized arguments, malformed arguments, never executing from partial JSON. */
class StreamingToolCallAssemblerTest {

    private StreamingToolCallAssembler assembler() {
        return new StreamingToolCallAssembler(JsonMapper.builder().build());
    }

    @Test
    void aSingleChunkToolCallAssemblesCleanly() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_1", "check_availability");
        assembler.onArgumentsDelta(0, "{\"date\":\"2026-01-01\"}");

        var result = assembler.onComplete(0);

        assertThat(result).isPresent();
        assertThat(result.get().isMalformed()).isFalse();
        assertThat(result.get().toolCall().id()).isEqualTo("toolu_1");
        assertThat(result.get().toolCall().toolName()).isEqualTo("check_availability");
        assertThat(result.get().toolCall().argumentsJson()).isEqualTo("{\"date\":\"2026-01-01\"}");
    }

    @Test
    void fragmentedJsonAcrossManyDeltasAssemblesCorrectly() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_2", "book_appointment");
        for (String fragment : new String[] {"{\"", "date", "\":\"", "2026", "-01-01", "\"}"}) {
            assembler.onArgumentsDelta(0, fragment);
        }

        var result = assembler.onComplete(0);

        assertThat(result.get().toolCall().argumentsJson()).isEqualTo("{\"date\":\"2026-01-01\"}");
    }

    @Test
    void multipleConcurrentToolCallsAtDifferentIndicesDoNotCrossContaminate() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_a", "check_availability");
        assembler.onStart(1, "toolu_b", "capture_lead");
        assembler.onArgumentsDelta(0, "{\"date\":\"x\"}");
        assembler.onArgumentsDelta(1, "{\"name\":\"y\"}");

        var resultA = assembler.onComplete(0);
        var resultB = assembler.onComplete(1);

        assertThat(resultA.get().toolCall().argumentsJson()).isEqualTo("{\"date\":\"x\"}");
        assertThat(resultB.get().toolCall().argumentsJson()).isEqualTo("{\"name\":\"y\"}");
        assertThat(resultA.get().toolCall().id()).isEqualTo("toolu_a");
        assertThat(resultB.get().toolCall().id()).isEqualTo("toolu_b");
    }

    @Test
    void emptyArgumentsAssembleToAnEmptyJsonObjectRatherThanFailing() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_3", "search_knowledge_base");

        var result = assembler.onComplete(0);

        assertThat(result.get().isMalformed()).isFalse();
        assertThat(result.get().toolCall().argumentsJson()).isEqualTo("{}");
    }

    @Test
    void oversizedArgumentsAreReportedAsMalformedRatherThanExecuted() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_4", "send_email");
        String hugeChunk = "a".repeat(10_000);
        assembler.onArgumentsDelta(0, hugeChunk);
        assembler.onArgumentsDelta(0, hugeChunk);
        assembler.onArgumentsDelta(0, hugeChunk); // pushes cumulative size over the bound

        var result = assembler.onComplete(0);

        assertThat(result).isPresent();
        assertThat(result.get().isMalformed()).isTrue();
        assertThat(result.get().toolCall()).isNotNull();
        assertThat(result.get().toolCall().toolName()).isEqualTo("send_email");
    }

    @Test
    void malformedJsonIsReportedAsMalformedRatherThanExecuted() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_5", "add_crm_note");
        assembler.onArgumentsDelta(0, "{not valid json");

        var result = assembler.onComplete(0);

        assertThat(result.get().isMalformed()).isTrue();
        assertThat(result.get().malformedReason()).contains("not valid JSON");
    }

    @Test
    void aDeltaForAnIndexThatWasNeverStartedIsIgnoredRatherThanThrowing() {
        StreamingToolCallAssembler assembler = assembler();

        assembler.onArgumentsDelta(5, "{\"foo\":\"bar\"}"); // no onStart(5, ...) ever called

        assertThat(assembler.onComplete(5)).isEmpty();
    }

    @Test
    void completingAnIndexThatWasNeverATooCallReturnsEmptyRatherThanThrowing() {
        StreamingToolCallAssembler assembler = assembler();
        // Simulates a plain text content block's own content_block_stop event at index 0 --
        // the assembler was never told a tool call started there.

        assertThat(assembler.onComplete(0)).isEmpty();
    }

    @Test
    void aSecondDeltaAfterAnIndexIsAlreadyOversizedIsStillIgnoredRatherThanGrowingForever() {
        StreamingToolCallAssembler assembler = assembler();
        assembler.onStart(0, "toolu_6", "send_email");
        assembler.onArgumentsDelta(0, "a".repeat(25_000)); // immediately oversized in one shot

        assembler.onArgumentsDelta(0, "more text that must not be appended");
        var result = assembler.onComplete(0);

        assertThat(result.get().isMalformed()).isTrue();
    }
}
