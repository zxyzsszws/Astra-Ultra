package com.astra.core.identity.service;

import com.astra.core.identity.dto.IdentityViews.UserSummary;
import com.astra.core.identity.entity.IamDepartment;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamDepartmentMapper;
import com.astra.core.identity.mapper.IamUserMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 批量装配 UserSummary（部门名、主管名一次查出）。 */
@Component
public class UserViewAssembler {
  private final IamUserMapper users;
  private final IamDepartmentMapper departments;

  public UserViewAssembler(IamUserMapper users, IamDepartmentMapper departments) {
    this.users = users;
    this.departments = departments;
  }

  public Map<Long, UserSummary> summarize(Collection<Long> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    List<IamUser> rows = users.selectBatchIds(userIds);
    if (rows.isEmpty()) {
      return Map.of();
    }
    Collection<Long> departmentIds = rows.stream().map(IamUser::getDepartmentId).toList();
    Collection<Long> leaderIds = rows.stream().map(IamUser::getLeaderId).filter(id -> id != null).toList();
    Map<Long, String> departmentNames = departmentNames(departmentIds);
    Map<Long, String> leaderNames = new LinkedHashMap<>();
    if (!leaderIds.isEmpty()) {
      for (IamUser leader : users.selectBatchIds(leaderIds)) {
        leaderNames.put(leader.getId(), leader.getName());
      }
    }
    return rows.stream().collect(Collectors.toMap(IamUser::getId,
        row -> new UserSummary(row.getId(), row.getAccount(), row.getName(), row.getDepartmentId(),
            departmentNames.getOrDefault(row.getDepartmentId(), ""), row.getPosition(), row.getRole(),
            row.getStatus(), row.getLeaderId(), row.getLeaderId() == null ? null
                : leaderNames.get(row.getLeaderId())),
        (a, b) -> a, LinkedHashMap::new));
  }

  public Map<Long, String> departmentNames(Collection<Long> departmentIds) {
    if (departmentIds == null || departmentIds.isEmpty()) {
      return Map.of();
    }
    return departments.selectBatchIds(departmentIds).stream()
        .collect(Collectors.toMap(IamDepartment::getId, IamDepartment::getName, (a, b) -> a));
  }

  public List<UserSummary> ordered(Collection<Long> orderedUserIds) {
    Map<Long, UserSummary> map = summarize(orderedUserIds);
    List<UserSummary> result = new ArrayList<>();
    for (Long id : orderedUserIds) {
      UserSummary summary = map.get(id);
      if (summary != null) {
        result.add(summary);
      }
    }
    return result;
  }

  public Function<Long, String> departmentNameLookup() {
    Map<Long, String> cache = new LinkedHashMap<>();
    return id -> cache.computeIfAbsent(id,
        key -> departments.selectById(key) == null ? "" : departments.selectById(key).getName());
  }
}
