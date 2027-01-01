package com.astra.agent.tool;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/** Shared proposal/execution boundary. The raw ToolCall is never rewritten. */
public final class WriteArguments {
  private WriteArguments() {}

  public static List<String> missing(ToolName name, Map<String, Object> args) {
    var required = switch (name) {
      case CREATE_TASK -> List.of("eventId", "text", "sourceMessageIds");
      case CREATE_QUESTION -> List.of("title", "questionText", "sourceMessageIds");
      default -> throw new ToolValidationException("非写入工具");
    };
    return required.stream().filter(k -> args.get(k) == null
        || args.get(k) instanceof String s && s.isBlank()).toList();
  }

  public static Map<String, Object> normalize(Map<String, Object> args) {
    Map<String, Object> result = new LinkedHashMap<>();
    args.forEach((key, raw) -> {
      Object value = raw instanceof String s ? s.strip() : raw;
      if (value == null || ("dueText".equals(key) && "".equals(value))) return;
      if (key.equals("sourceMessageIds")) {
        value = List.copyOf(new TreeSet<>(ToolArgs.optLongList(args, key)));
      } else if (value instanceof Number n) {
        value = n.longValue();
      }
      result.put(key, value);
    });
    return Collections.unmodifiableMap(result);
  }

  public static List<String> changed(Map<String, Object> original, Map<String, Object> approved) {
    if (approved == null) return List.of();
    var before = normalize(original);
    var after = normalize(approved);
    var keys = new TreeSet<>(before.keySet());
    keys.addAll(after.keySet());
    return keys.stream().filter(k -> !Objects.equals(before.get(k), after.get(k))).toList();
  }

  public static Map<String, Object> check(ToolHandler handler, CurrentUser actor,
                                           Map<String, Object> raw, boolean proposal) {
    try {
      ToolArgumentValidator.validate(handler.inputSchema(), raw);
      var args = normalize(raw);
      if (!proposal && !missing(handler.name(), args).isEmpty()) {
        throw new ToolValidationException("请补齐必填参数");
      }
      if (raw.get("sourceMessageIds") instanceof List<?> ids
          && ids.size() != ((List<?>) args.get("sourceMessageIds")).size()) {
        throw new ToolValidationException("来源消息不能重复");
      }
      if (actor != null) handler.validate(actor, args);
      return args;
    } catch (ToolValidationException ex) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, ex.getMessage());
    }
  }
}
