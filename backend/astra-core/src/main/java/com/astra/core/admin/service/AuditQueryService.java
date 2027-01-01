package com.astra.core.admin.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.admin.dto.AdminViews.AuditLogItem;
import com.astra.core.admin.dto.AdminViews.AuditLogPage;
import com.astra.core.api.AuditAction;
import com.astra.core.audit.entity.AuditLog;
import com.astra.core.audit.mapper.AuditLogMapper;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.support.CoreTimes;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 审计日志只读查询（FR-ADMIN-04）：时间/操作人/动作/关键词筛选与分页。
 * 不查询业务消息表；detail 只返回前端声明过的安全字段，避免把正文/密钥等任意 JSON 暴露。
 */
@Service
public class AuditQueryService {
  private static final int MAX_PAGE_SIZE = 100;
  private static final int MAX_KEYWORD_LENGTH = 100;
  private static final Set<String> SAFE_DETAIL_FIELDS = Set.of(
      "changedFields", "status", "reasonCode", "toolName", "latencyMs", "affectedCount");

  private final AuditLogMapper audits;
  private final IamUserMapper users;
  private final AdminGuard guard;
  private final ObjectMapper json;

  public AuditQueryService(AuditLogMapper audits, IamUserMapper users, AdminGuard guard,
                           ObjectMapper json) {
    this.audits = audits;
    this.users = users;
    this.guard = guard;
    this.json = json;
  }

  public AuditLogPage list(CurrentUser actor, OffsetDateTime from, OffsetDateTime to,
                           Long actorId, AuditAction actionType, String q, int page, int pageSize) {
    guard.requireAdmin(actor);
    if (page < 1) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "页码必须大于等于 1");
    }
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "时间范围无效");
    }
    String keyword = q == null ? "" : q.trim();
    if (keyword.length() > MAX_KEYWORD_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "搜索关键词过长");
    }

    long total = audits.selectCount(filter(from, to, actorId, actionType, keyword));
    List<AuditLog> rows = total == 0 ? List.of()
        : audits.selectList(filter(from, to, actorId, actionType, keyword)
            .orderByDesc(AuditLog::getOccurredAt).orderByDesc(AuditLog::getId)
            .last("LIMIT " + ((long) (page - 1) * pageSize) + "," + pageSize));
    return new AuditLogPage(toItems(rows), page, pageSize, total);
  }

  private LambdaQueryWrapper<AuditLog> filter(OffsetDateTime from, OffsetDateTime to, Long actorId,
                                               AuditAction actionType, String keyword) {
    LambdaQueryWrapper<AuditLog> wrapper = new LambdaQueryWrapper<>();
    if (from != null) {
      wrapper.ge(AuditLog::getOccurredAt, CoreTimes.toLocal(from));
    }
    if (to != null) {
      wrapper.le(AuditLog::getOccurredAt, CoreTimes.toLocal(to));
    }
    if (actorId != null) {
      wrapper.eq(AuditLog::getActorId, actorId);
    }
    if (actionType != null) {
      wrapper.eq(AuditLog::getActionType, actionType.name());
    }
    if (!keyword.isEmpty()) {
      wrapper.and(inner -> inner.like(AuditLog::getActionType, keyword)
          .or().like(AuditLog::getSummary, keyword)
          .or().like(AuditLog::getRequestId, keyword)
          .or().like(AuditLog::getTargetType, keyword)
          .or().like(AuditLog::getTargetCode, keyword));
    }
    return wrapper;
  }

  private List<AuditLogItem> toItems(List<AuditLog> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    Set<Long> actorIds = rows.stream().map(AuditLog::getActorId).filter(Objects::nonNull)
        .collect(Collectors.toSet());
    Map<Long, String> actorNames = new LinkedHashMap<>();
    if (!actorIds.isEmpty()) {
      for (IamUser user : users.selectBatchIds(actorIds)) {
        actorNames.put(user.getId(), user.getName());
      }
    }
    return rows.stream().map(row -> new AuditLogItem(row.getId(),
        CoreTimes.toOffset(row.getOccurredAt()), row.getActorId(),
        row.getActorId() == null ? null : actorNames.get(row.getActorId()), row.getActionType(),
        row.getTargetType(), row.getTargetId(), row.getTargetCode(), row.getSummary(),
        row.getResult(), row.getRequestId(), safeDetail(row.getDetail()))).toList();
  }

  /** 仅保留约定的安全 detail 字段；非对象、非法 JSON 或未知字段全部丢弃。 */
  private JsonNode safeDetail(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      JsonNode parsed = json.readTree(raw);
      if (parsed == null || !parsed.isObject()) {
        return null;
      }
      ObjectNode safe = json.createObjectNode();
      for (String field : SAFE_DETAIL_FIELDS) {
        if (parsed.has(field)) {
          safe.set(field, parsed.get(field));
        }
      }
      return safe.isEmpty() ? null : safe;
    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
      return null;
    }
  }
}
