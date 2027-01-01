package com.astra.agent.run;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.astra.agent.tool.ToolName;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class ToolCallRepositoryImpl implements ToolCallRepository {
  private final ToolCallMapper mapper;
  private final ObjectMapper json;

  public ToolCallRepositoryImpl(ToolCallMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public ToolCall insert(ToolCall call) {
    ToolCallEntity e = new ToolCallEntity();
    e.setRunId(call.runId());
    e.setToolName(call.toolName().wireName());
    e.setArguments(AgentJson.write(json, call.arguments()));
    e.setCallStatus(call.status().name());
    e.setReadOnly(call.readOnly());
    e.setResultSummary(call.resultSummary());
    e.setResultData(call.resultData() == null ? null : AgentJson.write(json, call.resultData()));
    e.setErrorMessage(call.errorMessage());
    e.setCreatedAt(AgentTime.toLocal(call.createdAt()));
    e.setStartedAt(AgentTime.toLocal(call.startedAt()));
    e.setEndedAt(AgentTime.toLocal(call.endedAt()));
    mapper.insert(e);
    return new ToolCall(e.getId(), call.runId(), call.toolName(), call.arguments(), call.status(),
        call.readOnly(), call.resultSummary(), call.resultData(), call.errorMessage(),
        call.createdAt(), call.startedAt(), call.endedAt());
  }

  @Override
  public Optional<ToolCall> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public List<ToolCall> findByRunId(long runId) {
    return mapper.selectList(Wrappers.<ToolCallEntity>lambdaQuery()
            .eq(ToolCallEntity::getRunId, runId)
            .orderByAsc(ToolCallEntity::getId))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public boolean updateIfStatus(ToolCall call, ToolCallStatus expected) {
    LambdaUpdateWrapper<ToolCallEntity> update = Wrappers.<ToolCallEntity>lambdaUpdate()
        .eq(ToolCallEntity::getId, call.id())
        .eq(ToolCallEntity::getCallStatus, expected.name())
        .set(ToolCallEntity::getCallStatus, call.status().name())
        .set(ToolCallEntity::getResultSummary, call.resultSummary())
        .set(ToolCallEntity::getResultData,
            call.resultData() == null ? null : AgentJson.write(json, call.resultData()))
        .set(ToolCallEntity::getErrorMessage, call.errorMessage())
        .set(ToolCallEntity::getStartedAt, AgentTime.toLocal(call.startedAt()))
        .set(ToolCallEntity::getEndedAt, AgentTime.toLocal(call.endedAt()));
    return mapper.update(null, update) > 0;
  }

  @Override
  public void deleteByRunId(long runId) {
    mapper.delete(Wrappers.<ToolCallEntity>lambdaQuery().eq(ToolCallEntity::getRunId, runId));
  }

  private ToolCall toDomain(ToolCallEntity e) {
    Map<String, Object> args = AgentJson.read(json, e.getArguments(),
        new TypeReference<Map<String, Object>>() {});
    Map<String, Object> data = e.getResultData() == null ? null
        : AgentJson.read(json, e.getResultData(), new TypeReference<Map<String, Object>>() {});
    return new ToolCall(e.getId(), e.getRunId(), ToolName.fromWire(e.getToolName()), args,
        ToolCallStatus.valueOf(e.getCallStatus()), Boolean.TRUE.equals(e.getReadOnly()),
        e.getResultSummary(), data, e.getErrorMessage(), AgentTime.toOffset(e.getCreatedAt()),
        AgentTime.toOffset(e.getStartedAt()), AgentTime.toOffset(e.getEndedAt()));
  }
}
