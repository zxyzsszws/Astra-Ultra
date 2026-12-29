package com.astra.core.audit.service;

import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditService;
import com.astra.core.audit.entity.AuditLog;
import com.astra.core.audit.mapper.AuditLogMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.stereotype.Service;

/**
 * AuditService 生产实现：只追加 audit_log；加入调用者事务（无事务时自动提交）。
 * 摘要由调用方保证脱敏（不含正文/密钥/Prompt）。
 */
@Service
public class AuditServiceImpl implements AuditService {
  private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  private final AuditLogMapper auditLogMapper;

  public AuditServiceImpl(AuditLogMapper auditLogMapper) {
    this.auditLogMapper = auditLogMapper;
  }

  @Override
  public void append(CurrentUser actor, Entry entry) {
    if (entry == null) {
      throw new IllegalArgumentException("审计条目不能为空");
    }
    AuditLog row = new AuditLog();
    row.setOccurredAt(LocalDateTime.now(ZONE));
    row.setActorId(actor == null ? null : actor.userId());
    row.setActionType(entry.actionType().name());
    row.setTargetType(entry.targetType() == null ? null : entry.targetType().name());
    row.setTargetId(entry.targetId());
    row.setTargetCode(entry.targetCode() == null ? "" : entry.targetCode());
    row.setSummary(entry.summary() == null ? "" : entry.summary());
    row.setResult(entry.result() == null ? Result.SUCCESS.name() : entry.result().name());
    row.setRequestId(entry.requestId());
    auditLogMapper.insert(row);
  }
}
