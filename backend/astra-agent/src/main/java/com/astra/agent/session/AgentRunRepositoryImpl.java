package com.astra.agent.session;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class AgentRunRepositoryImpl implements AgentRunRepository {
  private final AgentRunMapper mapper;
  private final ObjectMapper json;

  public AgentRunRepositoryImpl(AgentRunMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public AgentRun insert(AgentRun run) {
    AgentRunEntity e = toEntity(run);
    e.setId(null);
    mapper.insert(e);
    return withId(run, e.getId());
  }

  @Override
  public boolean updateIfStatus(AgentRun run, AgentRunStatus expectedStatus) {
    LambdaUpdateWrapper<AgentRunEntity> update = Wrappers.<AgentRunEntity>lambdaUpdate()
        .eq(AgentRunEntity::getId, run.id())
        .eq(AgentRunEntity::getRunStatus, expectedStatus.name())
        .set(AgentRunEntity::getRunStatus, run.status().name())
        .set(AgentRunEntity::getOutputMessageId, run.outputMessageId())
        .set(AgentRunEntity::getStepCount, run.stepCount())
        .set(AgentRunEntity::getErrorCode, run.errorCode())
        .set(AgentRunEntity::getErrorMessage, run.errorMessage())
        .set(AgentRunEntity::getEndedAt, AgentTime.toLocal(run.endedAt()))
        .set(AgentRunEntity::getUpdatedAt, AgentTime.toLocal(run.updatedAt()));
    return mapper.update(null, update) > 0;
  }

  @Override
  public Optional<AgentRun> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public Optional<AgentRun> lock(long id) {
    return Optional.ofNullable(mapper.selectOne(Wrappers.<AgentRunEntity>lambdaQuery()
        .eq(AgentRunEntity::getId, id).last("FOR UPDATE"))).map(this::toDomain);
  }

  @Override
  public Optional<AgentRun> active(long userId, boolean forUpdate) {
    return mapper.selectList(Wrappers.<AgentRunEntity>lambdaQuery()
        .eq(AgentRunEntity::getUserId, userId)
        .in(AgentRunEntity::getRunStatus, "RUNNING", "WAITING_APPROVAL")
        .orderByDesc(AgentRunEntity::getStartedAt)
        .last(forUpdate ? "LIMIT 1 FOR UPDATE" : "LIMIT 1"))
        .stream().findFirst().map(this::toDomain);
  }

  @Override
  public List<AgentRun> activeRuns() {
    return mapper.selectList(Wrappers.<AgentRunEntity>lambdaQuery()
        .in(AgentRunEntity::getRunStatus, "RUNNING", "WAITING_APPROVAL"))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public Optional<AgentRun> findActiveBySessionId(long sessionId) {
    return mapper.selectList(Wrappers.<AgentRunEntity>lambdaQuery()
            .eq(AgentRunEntity::getSessionId, sessionId)
            .in(AgentRunEntity::getRunStatus, AgentRunStatus.RUNNING.name(),
                AgentRunStatus.WAITING_APPROVAL.name())
            .orderByDesc(AgentRunEntity::getId)
            .last("LIMIT 1"))
        .stream().findFirst().map(this::toDomain);
  }

  @Override
  public List<AgentRun> findBySessionId(long sessionId) {
    return mapper.selectList(Wrappers.<AgentRunEntity>lambdaQuery()
            .eq(AgentRunEntity::getSessionId, sessionId)
            .orderByAsc(AgentRunEntity::getId))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public void deleteById(long id) {
    mapper.deleteById(id);
  }

  @Override
  public void deleteBySessionId(long sessionId) {
    mapper.delete(Wrappers.<AgentRunEntity>lambdaQuery()
        .eq(AgentRunEntity::getSessionId, sessionId));
  }

  private AgentRunEntity toEntity(AgentRun r) {
    AgentRunEntity e = new AgentRunEntity();
    e.setId(r.id() > 0 ? r.id() : null);
    e.setSessionId(r.sessionId());
    e.setUserId(r.userId());
    e.setSkillId(r.skillId());
    e.setRunStatus(r.status().name());
    e.setInputMessageId(r.inputMessageId());
    e.setOutputMessageId(r.outputMessageId());
    e.setContextRefs(AgentJson.write(json, r.contextRefs()));
    e.setStepCount(r.stepCount());
    e.setErrorCode(r.errorCode());
    e.setErrorMessage(r.errorMessage());
    e.setStartedAt(AgentTime.toLocal(r.startedAt()));
    e.setEndedAt(AgentTime.toLocal(r.endedAt()));
    e.setCreatedAt(AgentTime.toLocal(r.createdAt()));
    e.setUpdatedAt(AgentTime.toLocal(r.updatedAt()));
    return e;
  }

  private AgentRun toDomain(AgentRunEntity e) {
    List<AgentContextRef> refs = e.getContextRefs() == null ? List.of()
        : AgentJson.read(json, e.getContextRefs(), new TypeReference<List<AgentContextRef>>() {});
    Integer steps = e.getStepCount();
    LocalDateTime started = e.getStartedAt() == null ? e.getCreatedAt() : e.getStartedAt();
    return new AgentRun(e.getId(), e.getSessionId(), e.getUserId(), e.getSkillId(),
        AgentRunStatus.valueOf(e.getRunStatus()), e.getInputMessageId(), e.getOutputMessageId(),
        refs, steps == null ? 0 : steps, e.getErrorCode(), e.getErrorMessage(),
        AgentTime.toOffset(started), AgentTime.toOffset(e.getEndedAt()),
        AgentTime.toOffset(e.getCreatedAt()), AgentTime.toOffset(e.getUpdatedAt()));
  }

  private static AgentRun withId(AgentRun r, long id) {
    return new AgentRun(id, r.sessionId(), r.userId(), r.skillId(), r.status(), r.inputMessageId(),
        r.outputMessageId(), r.contextRefs(), r.stepCount(), r.errorCode(), r.errorMessage(),
        r.startedAt(), r.endedAt(), r.createdAt(), r.updatedAt());
  }
}
