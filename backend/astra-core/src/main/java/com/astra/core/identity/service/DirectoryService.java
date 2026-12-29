package com.astra.core.identity.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.core.chat.entity.ChatConversation;
import com.astra.core.chat.entity.ChatConversationMember;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatConversationMemberMapper;
import com.astra.core.identity.dto.IdentityViews.DepartmentView;
import com.astra.core.identity.dto.IdentityViews.GroupRef;
import com.astra.core.identity.dto.IdentityViews.UserPage;
import com.astra.core.identity.dto.IdentityViews.UserProfile;
import com.astra.core.identity.dto.IdentityViews.UserSummary;
import com.astra.core.identity.entity.IamDepartment;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamDepartmentMapper;
import com.astra.core.identity.mapper.IamUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * UserDirectoryQuery 生产实现 + 通讯录查询（部门/人员/资料卡/共同群聊）。
 * 业务通讯录不展示系统管理员（A-02）；停用账号保留展示（带状态）。
 */
@Service
public class DirectoryService implements UserDirectoryQuery {
  private final IamUserMapper users;
  private final IamDepartmentMapper departments;
  private final ChatConversationMapper conversations;
  private final ChatConversationMemberMapper members;
  private final IdentityAccessService access;
  private final UserViewAssembler assembler;

  public DirectoryService(IamUserMapper users, IamDepartmentMapper departments,
                          ChatConversationMapper conversations,
                          ChatConversationMemberMapper members, IdentityAccessService access,
                          UserViewAssembler assembler) {
    this.users = users;
    this.departments = departments;
    this.conversations = conversations;
    this.members = members;
    this.access = access;
    this.assembler = assembler;
  }

  @Override
  public Map<Long, User> findUsers(CurrentUser actor, Set<Long> userIds) {
    CurrentUser active = access.requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN || userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, UserSummary> summaries = assembler.summarize(userIds);
    Map<Long, User> result = new LinkedHashMap<>();
    for (UserSummary summary : summaries.values()) {
      if (!"ADMIN".equals(summary.role())) {
        result.put(summary.id(), new User(summary.id(), summary.name(), summary.departmentId(),
            summary.departmentName(), CurrentUser.Role.valueOf(summary.role()),
            CurrentUser.AccountStatus.valueOf(summary.status())));
      }
    }
    return result;
  }

  @Override
  public User requireActiveBusinessUser(CurrentUser actor, long userId) {
    access.requireBusinessUser(actor);
    IamUser target = users.selectById(userId);
    if (target == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
    }
    if (!"ACTIVE".equals(target.getStatus()) || "ADMIN".equals(target.getRole())) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "目标账号不是可指派的活跃业务用户");
    }
    Map<Long, String> departmentNames = assembler.departmentNames(List.of(target.getDepartmentId()));
    return new User(target.getId(), target.getName(), target.getDepartmentId(),
        departmentNames.getOrDefault(target.getDepartmentId(), ""), CurrentUser.Role.valueOf(target.getRole()),
        CurrentUser.AccountStatus.valueOf(target.getStatus()));
  }

  public List<DepartmentView> listDepartments() {
    List<IamDepartment> rows = departments.selectList(
        new LambdaQueryWrapper<IamDepartment>().orderByAsc(IamDepartment::getSortOrder));
    Map<Long, Long> counts = users.selectList(
            new LambdaQueryWrapper<IamUser>().select(IamUser::getDepartmentId).ne(IamUser::getRole, "ADMIN"))
        .stream().collect(Collectors.groupingBy(IamUser::getDepartmentId, Collectors.counting()));
    List<DepartmentView> result = new ArrayList<>();
    for (IamDepartment row : rows) {
      result.add(new DepartmentView(row.getId(), row.getName(), row.getSortOrder(),
          counts.getOrDefault(row.getId(), 0L)));
    }
    return result;
  }

  public UserPage searchUsers(String q, Long departmentId, int page, int pageSize) {
    LambdaQueryWrapper<IamUser> wrapper = new LambdaQueryWrapper<IamUser>()
        .ne(IamUser::getRole, "ADMIN");
    if (departmentId != null) {
      wrapper.eq(IamUser::getDepartmentId, departmentId);
    }
    String keyword = normalize(q);
    if (!keyword.isEmpty()) {
      List<Long> matchedDepartmentIds = departments.selectList(
              new LambdaQueryWrapper<IamDepartment>().like(IamDepartment::getName, keyword))
          .stream().map(IamDepartment::getId).toList();
      wrapper.and(inner -> {
        inner.like(IamUser::getName, keyword)
            .or().like(IamUser::getAccount, keyword)
            .or().like(IamUser::getPosition, keyword);
        if (!matchedDepartmentIds.isEmpty()) {
          inner.or().in(IamUser::getDepartmentId, matchedDepartmentIds);
        }
      });
    }
    wrapper.orderByAsc(IamUser::getDepartmentId).orderByAsc(IamUser::getId);
    Page<IamUser> result = users.selectPage(Page.of(page, pageSize), wrapper);
    List<UserSummary> items = assembler.ordered(
        result.getRecords().stream().map(IamUser::getId).toList());
    return new UserPage(items, page, pageSize, result.getTotal());
  }

  /** 通讯录资料卡：目标为管理员或不存在时 404；sharedGroups 为两方共同群聊。 */
  public UserProfile getProfile(CurrentUser actor, long targetUserId) {
    CurrentUser active = access.requireBusinessUser(actor);
    IamUser target = users.selectById(targetUserId);
    if (target == null || "ADMIN".equals(target.getRole())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
    }
    List<GroupRef> sharedGroups = sharedGroups(active.userId(), targetUserId);
    Map<Long, UserSummary> summaries = assembler.summarize(List.of(targetUserId));
    UserSummary summary = summaries.get(targetUserId);
    return new UserProfile(summary.id(), summary.account(), summary.name(), summary.departmentId(),
        summary.departmentName(), summary.position(), summary.role(), summary.status(),
        summary.leaderId(), summary.leaderName(), sharedGroups);
  }

  /** 自身资料（/api/auth/me）：管理员无共同群聊（业务会话不包含管理员）。 */
  public UserProfile getSelfProfile(CurrentUser actor) {
    CurrentUser active = access.requireActiveUser(actor);
    List<GroupRef> sharedGroups = active.role() == CurrentUser.Role.ADMIN
        ? List.of() : sharedGroups(active.userId(), active.userId());
    Map<Long, UserSummary> summaries = assembler.summarize(List.of(active.userId()));
    UserSummary summary = summaries.get(active.userId());
    return new UserProfile(summary.id(), summary.account(), summary.name(), summary.departmentId(),
        summary.departmentName(), summary.position(), summary.role(), summary.status(),
        summary.leaderId(), summary.leaderName(), sharedGroups);
  }

  private List<GroupRef> sharedGroups(long userId, long targetUserId) {
    Set<Long> mine = conversationIdsOf(userId, null);
    Set<Long> shared = new LinkedHashSet<>(conversationIdsOf(targetUserId, "GROUP"));
    shared.retainAll(mine);
    if (shared.isEmpty()) {
      return List.of();
    }
    List<ChatConversation> rows = conversations.selectBatchIds(shared).stream()
        .filter(row -> "GROUP".equals(row.getConversationType()))
        .sorted((a, b) -> Long.compare(a.getId(), b.getId()))
        .toList();
    List<GroupRef> result = new ArrayList<>();
    for (ChatConversation row : rows) {
      long memberCount = members.selectCount(
          new LambdaQueryWrapper<ChatConversationMember>()
              .eq(ChatConversationMember::getConversationId, row.getId()));
      result.add(new GroupRef(row.getId(), row.getCode(), row.getName(), (int) memberCount));
    }
    return result;
  }

  Set<Long> conversationIdsOf(long userId, String conversationType) {
    List<ChatConversationMember> rows = members.selectList(
        new LambdaQueryWrapper<ChatConversationMember>()
            .select(ChatConversationMember::getConversationId)
            .eq(ChatConversationMember::getUserId, userId));
    Set<Long> ids = rows.stream().map(ChatConversationMember::getConversationId)
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (ids.isEmpty() || conversationType == null) {
      return ids;
    }
    if (ids.size() > 1000) {
      List<Long> ordered = new ArrayList<>(ids);
      Set<Long> filtered = new LinkedHashSet<>();
      for (int from = 0; from < ordered.size(); from += 1000) {
        List<Long> batch = ordered.subList(from, Math.min(ordered.size(), from + 1000));
        for (ChatConversation row : conversations.selectBatchIds(batch)) {
          if (conversationType.equals(row.getConversationType())) {
            filtered.add(row.getId());
          }
        }
      }
      return filtered;
    }
    return conversations.selectBatchIds(ids).stream()
        .filter(row -> conversationType.equals(row.getConversationType()))
        .map(ChatConversation::getId).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static String normalize(String q) {
    return q == null ? "" : q.trim();
  }
}
