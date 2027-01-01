package com.astra.agent.run;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class AgentTraceEventRepositoryImpl implements AgentTraceEventRepository {
  private final AgentTraceEventMapper mapper;
  private final ObjectMapper json;

  public AgentTraceEventRepositoryImpl(AgentTraceEventMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public AgentTraceEvent insert(AgentTraceEvent event) {
    AgentTraceEventEntity e = new AgentTraceEventEntity();
    e.setRunId(event.runId());
    e.setSeq(event.seq());
    e.setTraceType(event.type().wireName());
    e.setPayload(AgentJson.write(json, event.payload()));
    e.setCreatedAt(AgentTime.toLocal(event.createdAt()));
    mapper.insert(e);
    return event;
  }

  @Override
  public int maxSeq(long runId) {
    AgentTraceEventEntity last = mapper.selectOne(Wrappers.<AgentTraceEventEntity>lambdaQuery()
        .eq(AgentTraceEventEntity::getRunId, runId)
        .orderByDesc(AgentTraceEventEntity::getSeq)
        .last("LIMIT 1"));
    return last == null || last.getSeq() == null ? 0 : last.getSeq();
  }

  @Override
  public List<AgentTraceEvent> findByRunId(long runId) {
    return mapper.selectList(Wrappers.<AgentTraceEventEntity>lambdaQuery()
            .eq(AgentTraceEventEntity::getRunId, runId)
            .orderByAsc(AgentTraceEventEntity::getSeq))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public List<AgentTraceEvent> findByRunIdAfterSeq(long runId, int afterSeq) {
    return mapper.selectList(Wrappers.<AgentTraceEventEntity>lambdaQuery()
            .eq(AgentTraceEventEntity::getRunId, runId)
            .gt(AgentTraceEventEntity::getSeq, afterSeq)
            .orderByAsc(AgentTraceEventEntity::getSeq))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public void deleteByRunId(long runId) {
    mapper.delete(Wrappers.<AgentTraceEventEntity>lambdaQuery()
        .eq(AgentTraceEventEntity::getRunId, runId));
  }

  private AgentTraceEvent toDomain(AgentTraceEventEntity e) {
    Map<String, Object> payload = AgentJson.read(json, e.getPayload(),
        new TypeReference<Map<String, Object>>() {});
    return new AgentTraceEvent(e.getRunId(), e.getSeq(),
        AgentTraceType.fromWire(e.getTraceType()), payload, AgentTime.toOffset(e.getCreatedAt()));
  }
}
