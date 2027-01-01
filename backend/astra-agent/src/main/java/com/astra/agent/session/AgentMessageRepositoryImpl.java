package com.astra.agent.session;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class AgentMessageRepositoryImpl implements AgentMessageRepository {
  private final AgentMessageMapper mapper;
  private final ObjectMapper json;

  public AgentMessageRepositoryImpl(AgentMessageMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public AgentMessage insert(AgentMessage message) {
    AgentMessageEntity e = new AgentMessageEntity();
    e.setSessionId(message.sessionId());
    e.setMessageRole(message.role().name());
    e.setMessageContent(message.content());
    e.setContextRefs(AgentJson.write(json, message.contextRefs()));
    e.setCreatedAt(AgentTime.toLocal(message.createdAt()));
    mapper.insert(e);
    return new AgentMessage(e.getId(), message.sessionId(), message.role(), message.content(),
        message.runId(), message.contextRefs(), message.createdAt());
  }

  @Override
  public Optional<AgentMessage> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public List<AgentMessage> findRecent(long sessionId, Long beforeMessageId, int limit) {
    LambdaQueryWrapper<AgentMessageEntity> query = Wrappers.<AgentMessageEntity>lambdaQuery()
        .eq(AgentMessageEntity::getSessionId, sessionId);
    if (beforeMessageId != null) {
      query.lt(AgentMessageEntity::getId, beforeMessageId);
    }
    query.orderByDesc(AgentMessageEntity::getId).last("LIMIT " + limit);
    return mapper.selectList(query).stream().map(this::toDomain).toList();
  }

  @Override
  public List<AgentMessage> findBySessionId(long sessionId) {
    return mapper.selectList(Wrappers.<AgentMessageEntity>lambdaQuery()
            .eq(AgentMessageEntity::getSessionId, sessionId)
            .orderByAsc(AgentMessageEntity::getId))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public void deleteById(long id) {
    mapper.deleteById(id);
  }

  @Override
  public void deleteBySessionId(long sessionId) {
    mapper.delete(Wrappers.<AgentMessageEntity>lambdaQuery()
        .eq(AgentMessageEntity::getSessionId, sessionId));
  }

  private AgentMessage toDomain(AgentMessageEntity e) {
    List<AgentContextRef> refs = e.getContextRefs() == null ? List.of()
        : AgentJson.read(json, e.getContextRefs(), new TypeReference<List<AgentContextRef>>() {});
    return new AgentMessage(e.getId(), e.getSessionId(), MessageRole.valueOf(e.getMessageRole()),
        e.getMessageContent(), null, refs, AgentTime.toOffset(e.getCreatedAt()));
  }
}
