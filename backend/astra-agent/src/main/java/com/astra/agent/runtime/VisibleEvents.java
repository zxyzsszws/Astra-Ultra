package com.astra.agent.runtime;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.api.WorkbenchQueryService.EventOverview;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Require every referenced event to remain visible; never fill a missing row from history. */
final class VisibleEvents {
  private static final int BATCH_SIZE = 20;

  private VisibleEvents() {}

  static Map<Long, EventOverview> require(WorkbenchQueryService workbench, CurrentUser actor,
                                         Collection<Long> eventIds) {
    List<Long> ids = eventIds.stream().distinct().toList();
    var result = new LinkedHashMap<Long, EventOverview>();
    for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
      var batch = ids.subList(i, Math.min(i + BATCH_SIZE, ids.size()));
      var rows = workbench.eventOverviews(actor, batch);
      if (!rows.stream().map(EventOverview::eventId).toList().equals(batch)) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "事件引用不可访问");
      }
      rows.forEach(row -> result.put(row.eventId(), row));
    }
    return result;
  }
}
