package com.astra.workbench.reply;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.WorkbenchStore;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Workbench reply orchestration: core message + wb_question_reply + status + audit in one transaction. */
@Service
public class WorkbenchReplyService {
    private final WorkbenchStore store;
    private final WorkbenchReadModel readModel;
    private final MessageQuery messageQuery;
    private final ConversationQuery conversationQuery;
    private final MessageCommand messageCommand;
    private final AuditService auditService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public WorkbenchReplyService(WorkbenchStore store, WorkbenchReadModel readModel,
                                 MessageQuery messageQuery, ConversationQuery conversationQuery,
                                 MessageCommand messageCommand, AuditService auditService) {
        this(store, readModel, messageQuery, conversationQuery, messageCommand, auditService,
            Clock.system(WorkbenchSupport.SHANGHAI));
    }

    public WorkbenchReplyService(WorkbenchStore store, WorkbenchReadModel readModel,
                                 MessageQuery messageQuery, ConversationQuery conversationQuery,
                                 MessageCommand messageCommand, AuditService auditService, Clock clock) {
        this.store = store;
        this.readModel = readModel;
        this.messageQuery = messageQuery;
        this.conversationQuery = conversationQuery;
        this.messageCommand = messageCommand;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(rollbackFor = Exception.class)
    public WorkbenchDtos.ReplyResultDto reply(CurrentUser actor, WorkbenchDtos.ReplyRequest request,
                                              String idempotencyKey, String requestId) {
        WorkbenchSupport.requireBusinessActor(actor);
        if (request == null || request.targetConversationId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "目标会话不能为空");
        }
        if (request.content() == null || request.content().isBlank()
            || request.content().length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "消息正文不能为空且不超过 2000 字");
        }
        String clientKey = normalizeClientKey(idempotencyKey);
        conversationQuery.requireWritable(actor, request.targetConversationId());

        WbQuestionThread questionRow = null;
        WorkbenchDtos.QuestionRefDto questionRef = null;
        if (request.questionId() != null) {
            questionRow = readModel.requireVisibleQuestion(actor, request.questionId());
            questionRef = readModel.requireQuestionRef(actor, request.questionId());
        }

        List<Long> cited = distinctIds(request.citedMessageIds());
        validateCitedMessages(actor, request.targetConversationId(), cited);
        if (request.replyToMessageId() != null) {
            Map<Long, MessageQuery.Message> replyTarget =
                messageQuery.findVisible(actor, Set.of(request.replyToMessageId()));
            MessageQuery.Message target = replyTarget.get(request.replyToMessageId());
            if (target == null || target.conversationId() != request.targetConversationId()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "引用消息不存在或不在目标会话");
            }
        }

        String intent = "wb:" + (request.questionId() == null ? 0 : request.questionId()) + ":"
            + cited.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
        MessageCommand.Result result = messageCommand.send(actor, new MessageCommand.Send(
            request.targetConversationId(), request.content(), request.replyToMessageId(), Set.of(),
            clientKey, intent));
        long messageId = result.message().id();
        // A replay may have started before the winner committed, so an ordinary SELECT would use
        // this transaction's older snapshot. Core releases its conversation lock only after the
        // winner's whole outer transaction commits; read the binding currently committed.
        Optional<WbQuestionReply> existing = result.deduplicated()
            ? store.findQuestionReplyByMessageForShare(messageId)
            : store.findQuestionReplyByMessage(messageId);

        if (result.deduplicated()) {
            WorkbenchDtos.QuestionRefDto actualQuestion = null;
            if (request.questionId() == null) {
                if (existing.isPresent()) {
                    throw new BusinessException(ErrorCode.CONFLICT, "已有消息绑定了问题，不能改绑或解绑");
                }
            } else {
                if (existing.isEmpty()
                    || !Objects.equals(existing.get().getQuestionId(), request.questionId())) {
                    throw new BusinessException(ErrorCode.CONFLICT, "重复请求的问题关联不一致");
                }
                actualQuestion = readModel.requireQuestionRefForReplay(
                    actor, existing.get().getQuestionId());
            }
            return new WorkbenchDtos.ReplyResultDto(readModel.toMessageDto(actor, result.message()),
                true, actualQuestion);
        }

        if (existing.isPresent()) {
            throw new BusinessException(ErrorCode.CONFLICT, "消息已绑定其他问题");
        }
        LocalDateTime now = WorkbenchSupport.now(clock);
        if (questionRow != null) {
            WbQuestionReply reply = new WbQuestionReply();
            reply.setQuestionId(questionRow.getId());
            reply.setMessageId(messageId);
            reply.setRepliedBy(actor.userId());
            reply.setCreatedAt(now);
            store.insertQuestionReply(reply);
            store.updateQuestionStatus(questionRow.getId(), "REPLIED", now);
            questionRef = new WorkbenchDtos.QuestionRefDto(questionRef.id(), questionRef.code(),
                questionRef.title(), "REPLIED", questionRef.eventId());
        }
        String summary = "工作台回复消息 " + result.message().code()
            + (questionRow == null ? "" : "，关联问题 " + questionRow.getCode());
        String auditRequestId = requestId == null || requestId.isBlank()
            ? WorkbenchSupport.requestId() : requestId;
        auditService.append(actor, new AuditService.Entry(AuditAction.WORKBENCH_REPLY_SENT,
            AuditTarget.MESSAGE, messageId, result.message().code(), summary,
            AuditService.Result.SUCCESS, auditRequestId));
        return new WorkbenchDtos.ReplyResultDto(readModel.toMessageDto(actor, result.message()), false,
            questionRef);
    }

    private String normalizeClientKey(String key) {
        if (key == null) {
            return null;
        }
        if (key.isBlank() || key.length() > 128) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "X-Idempotency-Key 长度必须为 1 到 128");
        }
        return key;
    }

    private List<Long> distinctIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<Long> distinct = new LinkedHashSet<>(ids);
        if (distinct.contains(null)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "引用消息 ID 不能为空");
        }
        return new ArrayList<>(distinct);
    }

    private void validateCitedMessages(CurrentUser actor, long targetConversationId, List<Long> cited) {
        if (cited.isEmpty()) {
            return;
        }
        Map<Long, MessageQuery.Message> visible = messageQuery.findVisible(actor,
            new LinkedHashSet<>(cited));
        if (visible.size() != cited.size()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "引用证据不存在或不可见");
        }
        for (Long id : cited) {
            MessageQuery.Message message = visible.get(id);
            if (message == null || message.conversationId() != targetConversationId) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "引用证据不属于目标会话或不可见");
            }
        }
        Set<Long> citedSet = Set.copyOf(cited);
        for (WbEventEvidence evidence : store.listEvidence()) {
            if (citedSet.contains(evidence.getMessageId()) && "CONTEXT_ONLY".equals(evidence.getUseType())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "只读背景证据不可引用");
            }
        }
    }
}
