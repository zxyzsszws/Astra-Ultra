package com.astra.workbench.question;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.WorkbenchStore;
import com.astra.workbench.store.entity.WbQuestionSourceMessage;
import com.astra.workbench.store.entity.WbQuestionThread;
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

/** Production QuestionCommandService.create; Agent write tools call this after approval. */
@Service
public class QuestionCommandServiceImpl implements QuestionCommandService {
    private static final AtomicLong TEMP_CODE_SEQUENCE = new AtomicLong();

    private final WorkbenchStore store;
    private final WorkbenchReadModel readModel;
    private final MessageQuery messageQuery;
    private final UserDirectoryQuery userDirectory;
    private final AuditService auditService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public QuestionCommandServiceImpl(WorkbenchStore store, WorkbenchReadModel readModel,
                                      MessageQuery messageQuery, UserDirectoryQuery userDirectory,
                                      AuditService auditService) {
        this(store, readModel, messageQuery, userDirectory, auditService,
            Clock.system(WorkbenchSupport.SHANGHAI));
    }

    public QuestionCommandServiceImpl(WorkbenchStore store, WorkbenchReadModel readModel,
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
    public WorkbenchQueryService.Question create(CurrentUser actor, Create command) {
        WorkbenchSupport.requireBusinessActor(actor);
        if (command == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请求不能为空");
        }
        if (command.title() == null || command.title().isBlank() || command.title().length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "问题标题不能为空且不超过 200 字");
        }
        if (command.questionText() == null || command.questionText().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "问题正文不能为空");
        }
        if (command.eventId() != null) {
            readModel.requireVisibleEvent(actor, command.eventId());
        }
        List<Long> sources = distinctSources(command.sourceMessageIds());
        Map<Long, MessageQuery.Message> visibleMessages = messageQuery.findVisible(actor,
            new LinkedHashSet<>(sources));
        if (sources.size() != visibleMessages.size() || !visibleMessages.keySet().containsAll(sources)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "来源消息不存在或不可见");
        }
        if (command.assigneeId() != null) {
            userDirectory.requireActiveBusinessUser(actor, command.assigneeId());
        }

        LocalDateTime now = WorkbenchSupport.now(clock);
        Long sourceConversationId = null;
        Long anchorMessageId = null;
        if (!sources.isEmpty()) {
            anchorMessageId = sources.get(0);
            MessageQuery.Message anchor = visibleMessages.get(anchorMessageId);
            sourceConversationId = anchor == null ? null : anchor.conversationId();
        }
        WbQuestionThread row = new WbQuestionThread();
        row.setCode(temporaryCode());
        row.setEventId(command.eventId());
        row.setTitle(command.title());
        row.setQuestionText(command.questionText());
        row.setAskedBy(actor.userId());
        row.setAskedAt(now);
        row.setSourceConversationId(sourceConversationId);
        row.setAnchorMessageId(anchorMessageId);
        row.setAssigneeId(command.assigneeId());
        row.setStatus(command.assigneeId() != null ? "OPEN" : "UNCLAIMED");
        row.setKind("咨询");
        row.setTopic("");
        row.setDepartmentId(actor.departmentId());
        row.setVerifySummary("");
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        store.insertQuestion(row);
        String code = "Q-N" + row.getId();
        row.setCode(code);
        store.updateQuestionCode(row.getId(), code);
        List<WbQuestionSourceMessage> sourceRows = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            WbQuestionSourceMessage source = new WbQuestionSourceMessage();
            source.setQuestionId(row.getId());
            source.setMessageId(sources.get(i));
            source.setSortOrder(i);
            source.setCreatedAt(now);
            sourceRows.add(source);
        }
        store.insertQuestionSources(sourceRows);
        auditService.append(actor, new AuditService.Entry(AuditAction.QUESTION_CREATED,
            AuditTarget.QUESTION, row.getId(), row.getCode(), "创建问题 " + row.getCode(),
            AuditService.Result.SUCCESS, WorkbenchSupport.requestId()));
        return new WorkbenchQueryService.Question(row.getId(), row.getCode(), row.getTitle(),
            row.getQuestionText(), row.getEventId(), row.getAssigneeId(), row.getStatus(), sources);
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
        return "Q-TMP-" + Long.toHexString(System.nanoTime())
            + Long.toString(TEMP_CODE_SEQUENCE.getAndIncrement(), 36);
    }
}
