package com.aiagent.platform.tool;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A deliberately small, purpose-built validator against the flat, single-level JSON Schema
 * object shape every {@code ToolDefinition.inputSchema} in this codebase uses -- not a general
 * JSON Schema implementation (no new dependency pulled in for one). Covers exactly what Phase 7
 * requires: reject malformed JSON, missing required fields, wrong-typed fields, and oversized
 * input, before a {@link Tool} implementation ever sees the arguments. Never deserializes
 * arbitrary JSON into an arbitrary Java type -- everything stays a {@link JsonNode}.
 */
@Component
public class ToolArgumentValidator {

    /** A single string field beyond this length is rejected outright, independent of the overall argument-size budget -- keeps one field from consuming the whole allowance. */
    private static final int MAX_STRING_FIELD_LENGTH = 2000;

    private final ObjectMapper objectMapper;

    public ToolArgumentValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Returns the parsed, validated arguments on success; throws {@link ToolArgumentValidationException} (a safe message) on any failure. */
    @SuppressWarnings("unchecked")
    public JsonNode validate(Map<String, Object> schema, String argumentsJson, int maxArgumentSizeBytes) {
        String json = argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson;
        if (json.getBytes(StandardCharsets.UTF_8).length > maxArgumentSizeBytes) {
            throw new ToolArgumentValidationException("Tool arguments exceed the maximum allowed size");
        }

        JsonNode node;
        try {
            node = objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            throw new ToolArgumentValidationException("Tool arguments are not valid JSON");
        }
        if (!node.isObject()) {
            throw new ToolArgumentValidationException("Tool arguments must be a JSON object");
        }

        List<String> required = schema == null ? List.of() : (List<String>) schema.getOrDefault("required", List.of());
        for (String field : required) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                throw new ToolArgumentValidationException("Missing required field: " + field);
            }
        }

        Map<String, Object> properties = schema == null ? Map.of() : (Map<String, Object>) schema.getOrDefault("properties", Map.of());
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            JsonNode value = node.get(entry.getKey());
            if (value == null || value.isNull()) {
                continue;
            }
            Map<String, Object> fieldSchema = (Map<String, Object>) entry.getValue();
            String type = (String) fieldSchema.get("type");
            if (!matchesType(value, type)) {
                throw new ToolArgumentValidationException("Field '" + entry.getKey() + "' has an invalid type");
            }
            if (value.isTextual() && value.asString().length() > MAX_STRING_FIELD_LENGTH) {
                throw new ToolArgumentValidationException("Field '" + entry.getKey() + "' is too long");
            }
        }
        return node;
    }

    private boolean matchesType(JsonNode value, String type) {
        if (type == null) {
            return true;
        }
        return switch (type) {
            case "string" -> value.isTextual();
            case "number" -> value.isNumber();
            case "integer" -> value.isIntegralNumber();
            case "boolean" -> value.isBoolean();
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            default -> true;
        };
    }
}
