package com.astra.agent.skill;

import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentTime;
import com.astra.agent.tool.ToolName;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class SkillRepositoryImpl implements SkillRepository {
  private final SkillMapper mapper;
  private final ObjectMapper json;

  public SkillRepositoryImpl(SkillMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
    this.json = json;
  }

  @Override
  public Skill insert(Skill skill) {
    SkillEntity e = toEntity(skill);
    e.setId(null);
    mapper.insert(e);
    return withId(skill, e.getId());
  }

  @Override
  public void update(Skill skill) {
    SkillEntity e = toEntity(skill);
    e.setId(skill.id());
    mapper.updateById(e);
  }

  @Override
  public Optional<Skill> findById(long id) {
    return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
  }

  @Override
  public Optional<Skill> findByName(String name) {
    return Optional.ofNullable(mapper.selectOne(Wrappers.<SkillEntity>lambdaQuery()
        .eq(SkillEntity::getName, name))).map(this::toDomain);
  }

  @Override
  public List<Skill> findAll() {
    return mapper.selectList(Wrappers.<SkillEntity>lambdaQuery().orderByAsc(SkillEntity::getId))
        .stream().map(this::toDomain).toList();
  }

  private SkillEntity toEntity(Skill s) {
    SkillEntity e = new SkillEntity();
    e.setName(s.name());
    e.setDescription(s.description());
    e.setPromptTemplate(s.promptTemplate());
    e.setAllowedTools(AgentJson.write(json,
        s.allowedTools().stream().map(ToolName::wireName).toList()));
    e.setEnabled(s.enabled());
    e.setCreatedBy(s.createdBy());
    e.setCreatedAt(AgentTime.toLocal(s.createdAt()));
    e.setUpdatedAt(AgentTime.toLocal(s.updatedAt()));
    return e;
  }

  private Skill toDomain(SkillEntity e) {
    List<String> raw = AgentJson.read(json, e.getAllowedTools(), new TypeReference<List<String>>() {});
    List<ToolName> tools = raw == null ? List.of()
        : raw.stream().map(ToolName::fromWire).toList();
    return new Skill(e.getId(), e.getName(), e.getDescription(), e.getPromptTemplate(), tools,
        Boolean.TRUE.equals(e.getEnabled()), e.getCreatedBy(), AgentTime.toOffset(e.getCreatedAt()),
        AgentTime.toOffset(e.getUpdatedAt()));
  }

  private static Skill withId(Skill s, long id) {
    return new Skill(id, s.name(), s.description(), s.promptTemplate(), s.allowedTools(),
        s.enabled(), s.createdBy(), s.createdAt(), s.updatedAt());
  }
}
