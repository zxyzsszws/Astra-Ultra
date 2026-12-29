package com.astra.workbench.task;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.WorkbenchStore;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.store.entity.WbTaskSourceMessage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Production TaskCommandService.create; Agent write tools call this after approval. */
@Service
public class TaskCommandServiceImpl implements TaskCommandService {
    private static final AtomicLong TEMP_CODE_SEQUENCE = new AtomicLong();

    private final WorkbenchStore store;
    private final WorkbenchReadModel readModel;
    private final MessageQuery messageQuery;
    private final UserDirectoryQuery userDirectory;
    private final AuditService auditService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public TaskCommandServiceImpl(WorkbenchStore store, WorkbenchReadModel readModel,
                                  MessageQuery messageQuery, UserDirectoryQuery userDirectory,
                                  AuditService auditService) {
        this(store, readModel, messageQuery, userDirectory, auditService,
            Clock.system(WorkbenchSupport.SHANGHAI));
    }

    public TaskCommandServiceImpl(WorkbenchStore store, WorkbenchReadModel readModel,
                                  MessageQuery messageQuery, UserDirectoryQuery userDirectory,
                                  AuditService auditService, Clock clock) {
        this.store = store;
        this.readModel = readModel;
        this.messageQuery = messageQuery;
        this.userDirectory = userDirectory;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkbenchQueryService.Task create(CurrentUser actor, Create command) {
        WorkbenchSupport.requireBusinessActor(actor);
        if (command == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请求不能为空");
        }
        if (command.text() == null || command.text().isBlank() || command.text().length() > 500) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "任务说明不能为空且不超过 500 字");
        }
        if (command.dueText() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "无期限时 dueText 必须传空串");
        }
        if (command.dueText().length() > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "期限文本不能超过 100 字");
        }
        readModel.requireVisibleEvent(actor, command.eventId());
        List<Long> sources = distinctSources(command.sourceMessageIds());
        Map<Long, MessageQuery.Message> visibleMessages = messageQuery.findVisible(actor,
            new LinkedHashSet<>(sources));
        if (sources.size() != visibleMessages.size() || !visibleMessages.keySet().containsAll(sources)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "来源消息不存在或不可见");
        }
        if (command.ownerId() != null) {
            userDirectory.requireActiveBusinessUser(actor, command.ownerId());
        }

        LocalDateTime now = WorkbenchSupport.now(clock);
        WbTask row = new WbTask();
        row.setCode(temporaryCode());
        row.setEventId(command.eventId());
        row.setTaskText(command.text());
        row.setOwnerId(command.ownerId());
        row.setStatus(command.ownerId() != null ? "ASSIGNED" : "UNCONFIRMED");
        row.setDueText(command.dueText());
        row.setCreatedBy(actor.userId());
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        store.insertTask(row);
        String code = "TASK-N" + row.getId();
        row.setCode(code);
        store.updateTaskCode(row.getId(), code);
        List<WbTaskSourceMessage> sourceRows = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            WbTaskSourceMessage source = new WbTaskSourceMessage();
            source.setTaskId(row.getId());
            source.setMessageId(sources.get(i));
            source.setSortOrder(i);
            source.setCreatedAt(now);
            sourceRows.add(source);
        }
        store.insertTaskSources(sourceRows);
        auditService.append(actor, new AuditService.Entry(AuditAction.TASK_CREATED,
            AuditTarget.TASK, row.getId(), row.getCode(), "创建任务 " + row.getCode(),
            AuditService.Result.SUCCESS, WorkbenchSupport.requestId()));
        return new WorkbenchQueryService.Task(row.getId(), row.getCode(), row.getTaskText(),
            row.getOwnerId(), row.getStatus(), row.getDueText(), sources);
    }

    private List<Long> distinctSources(List<Long> input) {
        if (input == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "来源消息列表不能为空");
        }
        Set<Long> distinct = new LinkedHashSet<>(input);
        if (distinct.contains(null)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "来源消息 ID 不能为空");
        }
        return new ArrayList<>(distinct);
    }

    /** Unique placeholder during insert; final code is derived from the auto-increment PK. */
    private String temporaryCode() {
        return "TASK-TMP-" + Long.toHexString(System.nanoTime())
            + Long.toString(TEMP_CODE_SEQUENCE.getAndIncrement(), 36);
    }
}
