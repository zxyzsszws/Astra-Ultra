package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;
import com.astra.core.api.MessageQuery;
import java.time.OffsetDateTime;
import java.util.List;

/** The only range reader. No fallback to the unpaged, latest-N chat query. */
@FunctionalInterface
public interface MessagePages {
  record Page(List<MessageQuery.Message> items, String nextCursor, boolean hasMore) {}

  Page read(CurrentUser actor, long conversationId, OffsetDateTime from, OffsetDateTime to,
            String cursor, int limit);

  // Bind only the public C1 signature from #54 while main still ships the earlier interface.
  static MessagePages core(MessageQuery query) {
    return (actor, id, from, to, cursor, limit) -> {
      try {
        var read = MessageQuery.class.getMethod("visiblePage", CurrentUser.class, long.class,
            OffsetDateTime.class, OffsetDateTime.class, String.class, int.class);
        var page = read.invoke(query, actor, id, from, to, cursor, limit);
        var type = read.getReturnType();
        @SuppressWarnings("unchecked")
        var items = (List<MessageQuery.Message>) type.getMethod("items").invoke(page);
        return new Page(items, (String) type.getMethod("nextCursor").invoke(page),
            (boolean) type.getMethod("hasMore").invoke(page));
      } catch (ReflectiveOperationException ex) {
        if (ex.getCause() instanceof RuntimeException failure) throw failure;
        throw new ToolValidationException("稳定分页暂不可用");
      }
    };
  }
}
