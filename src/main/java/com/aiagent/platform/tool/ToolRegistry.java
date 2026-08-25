package com.aiagent.platform.tool;

import com.aiagent.platform.llm.ToolDefinition;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The complete, closed set of tools this application can ever execute. Populated exclusively
 * from Spring-managed {@link Tool} beans discovered via constructor injection (matching {@code
 * LlmUsageGuard}'s {@code List<LlmProvider> providers} pattern exactly) -- there is no runtime
 * {@code register} entry point reachable from any request, no reflection, and no way for a tool
 * name supplied by a user or an LLM to cause a new class to be instantiated. An unknown name at
 * lookup time is a data problem ({@link #get} returns empty), not a server error.
 *
 * <p>Fails fast at application startup, not at request time, if two tools declare the same name
 * -- a configuration bug should never surface as a confusing runtime failure for an end user.
 */
@Component
public class ToolRegistry {

    private final Map<String, Tool> toolsByName;

    public ToolRegistry(List<Tool> tools) {
        Map<String, Tool> byName = new LinkedHashMap<>();
        for (Tool tool : tools) {
            String name = tool.definition().name();
            if (byName.containsKey(name)) {
                throw new IllegalStateException("Duplicate tool name registered: " + name);
            }
            byName.put(name, tool);
        }
        this.toolsByName = Map.copyOf(byName);
    }

    public Optional<Tool> get(String name) {
        return Optional.ofNullable(toolsByName.get(name));
    }

    public Tool require(String name) {
        return get(name).orElseThrow(() -> new ToolNotFoundException(name));
    }

    public List<ToolDefinition> list() {
        return toolsByName.values().stream().map(Tool::definition).toList();
    }

    /** Every registered {@link Tool} bean itself (not just its {@link ToolDefinition}) -- used where metadata (category/risk/configuration schema) is needed, e.g. {@code AgentToolService}'s available-tools catalog. */
    public List<Tool> listAll() {
        return List.copyOf(toolsByName.values());
    }
}
