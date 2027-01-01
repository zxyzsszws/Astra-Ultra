package com.astra.agent.approval;

import com.astra.agent.support.AgentTime;
import com.astra.agent.support.AgentJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class ToolApprovalRepositoryImpl implements ToolApprovalRepository {
  private final ToolApprovalMapper mapper;
  private final ObjectMapper json;

  public ToolApprovalRepositoryImpl(ToolApprovalMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public ToolApproval insert(ToolApproval approval) {
    ToolApprovalEntity e = new ToolApprovalEntity();
    e.setToolCallId(approval.toolCallId());
    e.setUserId(approval.userId());
    e.setDecision(approval.decision() == null ? null : approval.decision().name());
    e.setDecidedAt(AgentTime.toLocal(approval.decidedAt()));
    e.setExpiresAt(AgentTime.toLocal(approval.expiresAt()));
    e.setNote(approval.note());
    e.setCreatedAt(AgentTime.toLocal(approval.createdAt()));
    mapper.insert(e);
    return new ToolApproval(e.getId(), approval.toolCallId(), approval.userId(), approval.decision(),
        approval.decidedAt(), approval.expiresAt(), approval.note(), approval.createdAt());
  }

  @Override
  public Optional<ToolApproval> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public Optional<ToolApproval> findByToolCallId(long toolCallId) {
    return Optional.ofNullable(mapper.selectOne(Wrappers.<ToolApprovalEntity>lambdaQuery()
        .eq(ToolApprovalEntity::getToolCallId, toolCallId))).map(this::toDomain);
  }

  @Override
  public Optional<ToolApproval> lock(long id) {
    return Optional.ofNullable(mapper.selectOne(Wrappers.<ToolApprovalEntity>lambdaQuery()
        .eq(ToolApprovalEntity::getId, id).last("FOR UPDATE"))).map(this::toDomain);
  }

  @Override
  public boolean decideIfPending(long id, ApprovalDecision decision, OffsetDateTime decidedAt,
                                 String note, java.util.Map<String, Object> approved) {
    LambdaUpdateWrapper<ToolApprovalEntity> update = Wrappers.<ToolApprovalEntity>lambdaUpdate()
        .eq(ToolApprovalEntity::getId, id)
        .isNull(ToolApprovalEntity::getDecision)
        .set(ToolApprovalEntity::getDecision, decision.name())
        .set(ToolApprovalEntity::getDecidedAt, AgentTime.toLocal(decidedAt))
        .set(ToolApprovalEntity::getNote, note == null ? "" : note);
    if (decision == ApprovalDecision.APPROVED) {
      if (approved == null) throw new IllegalArgumentException("Missing approved arguments");
      update.gt(ToolApprovalEntity::getExpiresAt, AgentTime.toLocal(decidedAt))
          .set(ToolApprovalEntity::getApprovedArguments, AgentJson.write(json, approved));
    }
    return mapper.update(null, update) > 0;
  }

  @Override
  public List<ToolApproval> findPendingExpired(OffsetDateTime now) {
    LambdaQueryWrapper<ToolApprovalEntity> query = Wrappers.<ToolApprovalEntity>lambdaQuery()
        .isNull(ToolApprovalEntity::getDecision)
        .le(ToolApprovalEntity::getExpiresAt, AgentTime.toLocal(now))
        .orderByAsc(ToolApprovalEntity::getId);
    return mapper.selectList(query).stream().map(this::toDomain).toList();
  }

  @Override
  public void deleteByRunId(long runId) {
    mapper.deleteByRunId(runId);
  }

  private ToolApproval toDomain(ToolApprovalEntity e) {
    return new ToolApproval(e.getId(), e.getToolCallId(), e.getUserId(),
        e.getDecision() == null ? null : ApprovalDecision.valueOf(e.getDecision()),
        AgentTime.toOffset(e.getDecidedAt()), AgentTime.toOffset(e.getExpiresAt()),
        e.getNote(), AgentTime.toOffset(e.getCreatedAt()), e.getApprovedArguments() == null
            ? null : AgentJson.readMap(json, e.getApprovedArguments()));
  }
}
