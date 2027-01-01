package com.astra.agent.skill;

import java.util.List;
import java.util.Optional;

public interface SkillRepository {
  Skill insert(Skill skill);

  void update(Skill skill);

  Optional<Skill> findById(long id);

  Optional<Skill> findByName(String name);

  List<Skill> findAll();
}
