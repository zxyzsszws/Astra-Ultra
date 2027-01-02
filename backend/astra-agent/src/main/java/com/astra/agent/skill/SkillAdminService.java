package com.astra.agent.skill;

import com.astra.agent.support.AgentAccess;
import com.astra.agent.tool.ToolName;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.UserDirectoryQuery;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Admin-only Skill management and runtime lookup. */
@Service
public class SkillAdminService {
  private final SkillRepository repository;
  private final AuditService audit;
  private final UserDirectoryQuery users;
  private final Clock clock;

  public SkillAdminService(SkillRepository repository, AuditService audit,
                           UserDirectoryQuery users, Clock clock) {
    this.repository = repository;
    this.audit = audit;
    this.users = users;
    this.clock = clock;
  }

  public List<SkillView> list(CurrentUser actor) {
    AgentAccess.requireAdmin(actor);
    return mapViews(actor, repository.findAll());
  }

  public SkillView create(CurrentUser actor, String name, String description,
                          String promptTemplate, List<String> allowedTools, Boolean enabled,
                          String requestId) {
    AgentAccess.requireAdmin(actor);
    OffsetDateTime now = OffsetDateTime.now(clock);
    Skill toInsert = new Skill(0, cleanName(name), cleanDescription(description),
        cleanPrompt(promptTemplate), parseTools(allowedTools), requireEnabled(enabled),
        actor.userId(), now, now);
    if (repository.findByName(toInsert.name()).isPresent()) {
      throw new BusinessException(ErrorCode.CONFLICT, "Skill 名称已存在");
    }
    Skill saved = repository.insert(toInsert);
    audit.append(actor, new AuditService.Entry(AuditAction.SKILL_CREATED, AuditTarget.SKILL,
        saved.id(), saved.name(), "创建 Skill：" + saved.name(), AuditService.Result.SUCCESS,
        requestId));
    return view(actor, saved);
  }

  public SkillView update(CurrentUser actor, long skillId, String name, String description,
                          String promptTemplate, List<String> allowedTools, Boolean enabled,
                          String requestId) {
    AgentAccess.requireAdmin(actor);
    Skill existing = repository.findById(skillId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Skill 不存在"));
    Skill updated = new Skill(skillId, cleanName(name), cleanDescription(description),
        cleanPrompt(promptTemplate), parseTools(allowedTools), requireEnabled(enabled),
        existing.createdBy(), existing.createdAt(), OffsetDateTime.now(clock));
    Optional<Skill> sameName = repository.findByName(updated.name());
    if (sameName.isPresent() && sameName.get().id() != skillId) {
      throw new BusinessException(ErrorCode.CONFLICT, "Skill 名称已存在");
    }
    repository.update(updated);
    audit.append(actor, new AuditService.Entry(AuditAction.SKILL_UPDATED, AuditTarget.SKILL,
        skillId, updated.name(), "更新 Skill：" + updated.name(), AuditService.Result.SUCCESS,
        requestId));
    return view(actor, updated);
  }

  public SkillView toggle(CurrentUser actor, long skillId, Boolean enabled, String requestId) {
    AgentAccess.requireAdmin(actor);
    Skill existing = repository.findById(skillId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Skill 不存在"));
    boolean value = requireEnabled(enabled);
    Skill updated = new Skill(existing.id(), existing.name(), existing.description(),
        existing.promptTemplate(), existing.allowedTools(), value, existing.createdBy(),
        existing.createdAt(), OffsetDateTime.now(clock));
    repository.update(updated);
    audit.append(actor, new AuditService.Entry(AuditAction.SKILL_TOGGLED, AuditTarget.SKILL,
        updated.id(), updated.name(), (value ? "启用" : "停用") + " Skill：" + updated.name(),
        AuditService.Result.SUCCESS, requestId));
    return view(actor, updated);
  }

  /** Runtime lookup: disabled or missing skills are unavailable. */
  public Skill requireUsable(long skillId) {
    Skill skill = repository.findById(skillId)
        .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill 不存在或不可用"));
    if (!skill.enabled()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill 已停用或不可用");
    }
    return skill;
  }

  public Optional<Skill> findUsable(long skillId) {
    return repository.findById(skillId).filter(Skill::enabled);
  }

  private List<SkillView> mapViews(CurrentUser actor, List<Skill> skills) {
    Set<Long> creatorIds = new LinkedHashSet<>();
    for (Skill s : skills) {
      if (s.createdBy() != null) creatorIds.add(s.createdBy());
    }
    Map<Long, UserDirectoryQuery.User> found = creatorIds.isEmpty() ? Map.of()
        : safeFindUsers(actor, creatorIds);
    List<SkillView> views = new ArrayList<>();
    for (Skill s : skills) {
      SkillView.UserBrief brief = null;
      if (s.createdBy() != null) {
        UserDirectoryQuery.User u = found.get(s.createdBy());
        brief = new SkillView.UserBrief(s.createdBy(), u == null ? "" : u.name());
      }
      views.add(toView(s, brief));
    }
    return views;
  }

  private SkillView view(CurrentUser actor, Skill skill) {
    return mapViews(actor, List.of(skill)).get(0);
  }

  private Map<Long, UserDirectoryQuery.User> safeFindUsers(CurrentUser actor, Set<Long> ids) {
    try {
      Map<Long, UserDirectoryQuery.User> result = users.findUsers(actor, ids);
      return result == null ? Map.of() : result;
    } catch (RuntimeException ex) {
      return Map.of();
    }
  }

  private static SkillView toView(Skill s, SkillView.UserBrief creator) {
    return new SkillView(s.id(), s.name(), s.description(), s.promptTemplate(), s.allowedTools(),
        s.enabled(), creator, s.createdAt(), s.updatedAt());
  }

  private static String cleanName(String value) {
    if (blank(value)) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill 名称不能为空");
    }
    String trimmed = value.trim();
    if (value.codePointCount(0, value.length()) > 80) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill 名称不能超过 80 字");
    }
    return trimmed;
  }

  private static String cleanDescription(String value) {
    String text = value == null ? "" : value.trim();
    if (value != null && value.codePointCount(0, value.length()) > 500) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill 说明不能超过 500 字");
    }
    return text;
  }

  private static String cleanPrompt(String value) {
    if (blank(value)) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "提示词模板不能为空");
    }
    if (value.codePointCount(0, value.length()) > 10000) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "提示词模板不能超过 10000 字");
    }
    return value;
  }

  private static boolean blank(String value) {
    return value == null || value.codePoints().allMatch(c ->
        Character.isWhitespace(c) || Character.isSpaceChar(c));
  }

  private static List<ToolName> parseTools(List<String> values) {
    if (values == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "allowedTools 不能为空");
    }
    LinkedHashSet<ToolName> tools = new LinkedHashSet<>();
    for (String raw : values) {
      ToolName tool = ToolName.find(raw)
          .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_ERROR, "包含未注册的 Tool"));
      if (!tools.add(tool)) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "allowedTools 不能重复");
      }
    }
    return List.copyOf(tools);
  }

  private static boolean requireEnabled(Boolean enabled) {
    if (enabled == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "enabled 不能为空");
    }
    return enabled;
  }
}
