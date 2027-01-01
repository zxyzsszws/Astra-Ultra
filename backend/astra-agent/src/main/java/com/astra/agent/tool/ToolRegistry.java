package com.astra.agent.tool;

import com.astra.agent.runtime.LlmToolDefinition;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Fixed registry containing exactly the five reviewed P0 tools. */
@Component
public class ToolRegistry {
  private final Map<ToolName, ToolHandler> handlers = new EnumMap<>(ToolName.class);

  public ToolRegistry(List<ToolHandler> toolHandlers) {
    for (ToolHandler handler : toolHandlers) {
      if (handlers.putIfAbsent(handler.name(), handler) != null) {
        throw new IllegalStateException("Duplicate tool handler: " + handler.name());
      }
    }
    for (ToolName name : ToolName.values()) {
      if (!handlers.containsKey(name)) {
        throw new IllegalStateException("Missing tool handler: " + name.wireName());
      }
    }
  }

  public ToolHandler handler(ToolName name) {
    ToolHandler handler = handlers.get(name);
    if (handler == null) {
      throw new IllegalArgumentException("Unknown tool: " + name);
    }
    return handler;
  }

  public ToolDefinition definition(ToolName name) {
    ToolHandler handler = handler(name);
    return new ToolDefinition(name, name.readOnly(), handler.description(), handler.inputSchema());
  }

  public List<ToolDefinition> definitions(Collection<ToolName> allowed) {
    List<ToolDefinition> result = new ArrayList<>();
    for (ToolName name : ToolName.values()) {
      if (allowed.contains(name)) {
        result.add(definition(name));
      }
    }
    return List.copyOf(result);
  }

  public List<LlmToolDefinition> llmDefinitions(Collection<ToolName> allowed) {
    return definitions(allowed).stream()
        .map(d -> new LlmToolDefinition(d.name().wireName(), d.description(), d.inputSchema()))
        .toList();
  }

  public record ToolDefinition(ToolName name, boolean readOnly, String description,
                               Map<String, Object> inputSchema) {}
}
