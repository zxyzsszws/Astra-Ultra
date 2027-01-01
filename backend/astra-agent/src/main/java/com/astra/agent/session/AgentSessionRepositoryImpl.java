package com.astra.agent.session;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class AgentSessionRepositoryImpl implements AgentSessionRepository {
  private final AgentSessionMapper mapper;
  private final ObjectMapper json;

  public AgentSessionRepositoryImpl(AgentSessionMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public void lockUserSessions(long userId) {
    mapper.lockUserSessions(userId);
  }

  @Override
  public AgentSession insert(AgentSession session) {
    AgentSessionEntity entity = toEntity(session);
    mapper.insert(entity);
    return withId(session, entity.getId());
  }

  @Override
  public void update(AgentSession session) {
    AgentSessionEntity entity = toEntity(session);
    entity.setId(session.id());
    mapper.updateById(entity);
  }

  @Override
  public Optional<AgentSession> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public List<AgentSession> findByUserId(long userId, int offset, int limit) {
    return mapper.selectList(Wrappers.<AgentSessionEntity>lambdaQuery()
            .eq(AgentSessionEntity::getUserId, userId)
            .orderByDesc(AgentSessionEntity::getUpdatedAt)
            .orderByDesc(AgentSessionEntity::getId)
            .last("LIMIT " + limit + " OFFSET " + offset))
        .stream().map(this::toDomain).toList();
  }

  @Override
  public long countByUserId(long userId) {
    Long count = mapper.selectCount(Wrappers.<AgentSessionEntity>lambdaQuery()
        .eq(AgentSessionEntity::getUserId, userId));
    return count == null ? 0 : count;
  }

  @Override
  public void deleteById(long id) {
    mapper.deleteById(id);
  }

  private AgentSessionEntity toEntity(AgentSession session) {
    AgentSessionEntity e = new AgentSessionEntity();
    e.setId(session.id() > 0 ? session.id() : null);
    e.setUserId(session.userId());
    e.setTitle(session.title());
    e.setContextRefs(AgentJson.write(json, session.contextRefs()));
    e.setCreatedAt(AgentTime.toLocal(session.createdAt()));
    e.setUpdatedAt(AgentTime.toLocal(session.updatedAt()));
    return e;
  }

  private AgentSession toDomain(AgentSessionEntity e) {
    List<AgentContextRef> refs = e.getContextRefs() == null ? List.of()
        : AgentJson.read(json, e.getContextRefs(), new TypeReference<List<AgentContextRef>>() {});
    return new AgentSession(e.getId(), e.getUserId(), e.getTitle(), refs,
        AgentTime.toOffset(e.getCreatedAt()), AgentTime.toOffset(e.getUpdatedAt()));
  }

  private static AgentSession withId(AgentSession s, long id) {
    return new AgentSession(id, s.userId(), s.title(), s.contextRefs(), s.createdAt(), s.updatedAt());
  }
}
