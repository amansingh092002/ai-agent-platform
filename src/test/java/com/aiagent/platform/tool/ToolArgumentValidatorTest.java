package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context, no real tool. Exercises {@link ToolArgumentValidator} directly against the same flat JSON Schema shape every {@code ToolDefinition} in this codebase uses. */
class ToolArgumentValidatorTest {

    private final ToolArgumentValidator validator = new ToolArgumentValidator(JsonMapper.builder().build());

    private static final Map<String, Object> QUERY_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of("query", Map.of("type", "string")),
            "required", List.of("query"));

    @Test
    void validArgumentsAreParsedAndReturned() {
        var node = validator.validate(QUERY_SCHEMA, "{\"query\":\"refund policy\"}", 4096);

        assertThat(node.get("query").asString()).isEqualTo("refund policy");
    }

    @Test
    void blankArgumentsDefaultToAnEmptyObjectRatherThanThrowing() {
        var node = validator.validate(Map.of("type", "object"), "", 4096);

        assertThat(node.isObject()).isTrue();
    }

    @Test
    void malformedJsonIsRejectedSafely() {
        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, "{not valid json", 4096))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("not valid JSON");
    }

    @Test
    void aNonObjectJsonValueIsRejected() {
        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, "[\"query\", \"x\"]", 4096))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("must be a JSON object");
    }

    @Test
    void missingARequiredFieldIsRejected() {
        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, "{}", 4096))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("Missing required field: query");
    }

    @Test
    void aFieldWithTheWrongDeclaredTypeIsRejected() {
        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, "{\"query\": 12345}", 4096))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("invalid type");
    }

    @Test
    void anOverlyLongStringFieldIsRejectedIndependentlyOfTheOverallSizeBudget() {
        String longValue = "x".repeat(2001);

        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, "{\"query\":\"" + longValue + "\"}", 1_000_000))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("too long");
    }

    @Test
    void argumentsExceedingTheMaxSizeAreRejectedBeforeEvenParsing() {
        String oversized = "{\"query\":\"" + "a".repeat(10_000) + "\"}";

        assertThatThrownBy(() -> validator.validate(QUERY_SCHEMA, oversized, 4096))
                .isInstanceOf(ToolArgumentValidationException.class)
                .hasMessageContaining("exceed the maximum allowed size");
    }

    @Test
    void unknownFieldsNotInTheSchemaAreIgnoredRatherThanRejected() {
        var node = validator.validate(QUERY_SCHEMA, "{\"query\":\"hello\",\"organizationId\":\"forged-value\"}", 4096);

        // Present in the parsed node (a Tool implementation could theoretically read it), but the
        // validator itself doesn't reject it -- it is Tool implementations' own responsibility
        // (see KnowledgeSearchTool) to never treat an arbitrary field like this as authorization.
        assertThat(node.get("query").asString()).isEqualTo("hello");
    }
}
