package com.astra.workbench.testsupport;

import com.astra.workbench.store.WorkbenchStore;
import com.astra.workbench.store.entity.WbEvent;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbPersonalTodo;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.store.entity.WbQuestionSourceMessage;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.store.entity.WbTaskSourceMessage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory WorkbenchStore seeded from the M0 fixture for production service tests. */
public final class InMemoryWorkbenchStore implements WorkbenchStore {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private final Map<Long, WbEvent> events = new LinkedHashMap<>();
    private final Map<Long, WbEventEvidence> evidence = new LinkedHashMap<>();
    private final Map<Long, WbQuestionThread> questions = new LinkedHashMap<>();
    private final Map<Long, WbQuestionSourceMessage> questionSources = new LinkedHashMap<>();
    private final Map<Long, WbQuestionReply> replies = new LinkedHashMap<>();
    private final Map<Long, WbTask> tasks = new LinkedHashMap<>();
    private final Map<Long, WbTaskSourceMessage> taskSources = new LinkedHashMap<>();
    private final Map<Long, WbPersonalTodo> todos = new LinkedHashMap<>();
    private long nextEvidenceId = 1;
    private long nextQuestionId = 1001;
    private long nextSourceId = 1;
    private long nextReplyId = 1;
    private long nextTaskId = 1;
    private long nextTaskSourceId = 1;
    private long nextTodoId = 1;
    private State staleReplayView;

    private InMemoryWorkbenchStore() {
    }

    public static InMemoryWorkbenchStore fromSeed(SeedFixture seed) {
        InMemoryWorkbenchStore store = new InMemoryWorkbenchStore();
        LocalDateTime base = LocalDateTime.parse("2026-11-03T09:00:00");
        for (SeedFixture.Event event : seed.events().values()) {
            WbEvent row = new WbEvent();
            row.setId(event.id());
            row.setCode(event.code());
            row.setTitle(event.title());
            row.setState("");
            row.setCreatedAt(base);
            row.setUpdatedAt(base);
            store.events.put(row.getId(), row);
            for (SeedFixture.Evidence item : event.evidence()) {
                WbEventEvidence ev = new WbEventEvidence();
                ev.setId(store.nextEvidenceId++);
                ev.setEventId(event.id());
                ev.setMessageId(item.messageId());
                ev.setSummary(item.summary());
                ev.setStage(item.stage());
                ev.setKind(item.kind());
                ev.setUseType(item.useType());
                ev.setSortOrder(item.sortOrder());
                ev.setCreatedAt(seedMessageTime(seed, item.messageId(), base));
                store.evidence.put(ev.getId(), ev);
            }
        }
        Map<Long, LocalDateTime> askedAtById = Map.of(
            20L, LocalDateTime.parse("2026-11-03T11:19:00"),
            23L, LocalDateTime.parse("2026-11-01T14:32:55"),
            24L, LocalDateTime.parse("2026-12-18T09:12:00"),
            901L, LocalDateTime.parse("2026-12-29T10:00:00"));
        for (SeedFixture.Question item : seed.questions().values()) {
            LocalDateTime askedAt = askedAtById.getOrDefault(item.id(), base);
            WbQuestionThread row = new WbQuestionThread();
            row.setId(item.id());
            row.setCode(item.code());
            row.setEventId(item.eventId());
            row.setTitle(item.title());
            row.setQuestionText(item.questionText());
            row.setAskedBy(item.askedBy());
            row.setAskedAt(askedAt);
            row.setAssigneeId(item.assigneeId());
            row.setStatus(item.status());
            row.setKind("咨询");
            row.setTopic("");
            row.setDepartmentId(seed.user(item.askedBy()) == null ? null
                : seed.user(item.askedBy()).departmentId());
            row.setVerifySummary("");
            row.setCreatedAt(askedAt);
            row.setUpdatedAt(askedAt);
            if (!item.sourceMessageIds().isEmpty()) {
                Long anchor = item.sourceMessageIds().get(0);
                row.setAnchorMessageId(anchor);
                if (seed.message(anchor) != null) {
                    row.setSourceConversationId(seed.message(anchor).conversationId());
                }
            }
            store.questions.put(row.getId(), row);
            int order = 0;
            for (Long messageId : item.sourceMessageIds()) {
                WbQuestionSourceMessage source = new WbQuestionSourceMessage();
                source.setId(store.nextSourceId++);
                source.setQuestionId(row.getId());
                source.setMessageId(messageId);
                source.setSortOrder(order++);
                source.setCreatedAt(askedAt);
                store.questionSources.put(source.getId(), source);
            }
        }
        store.nextQuestionId = seed.questions().keySet().stream()
            .mapToLong(Long::longValue).max().orElse(1000) + 1;
        for (SeedFixture.Reply reply : seed.replies().values()) {
            WbQuestionReply row = new WbQuestionReply();
            row.setId(store.nextReplyId++);
            row.setQuestionId(reply.questionId());
            row.setMessageId(reply.messageId());
            row.setRepliedBy(reply.repliedBy());
            row.setCreatedAt(base);
            store.replies.put(row.getId(), row);
        }
        for (SeedFixture.Task item : seed.tasks().values()) {
            WbTask row = new WbTask();
            row.setId(item.id());
            row.setCode(item.code());
            row.setEventId(item.eventId());
            row.setTaskText(item.text());
            row.setOwnerId(item.ownerId());
            row.setStatus(item.status());
            row.setDueText(item.dueText());
            row.setCreatedBy(item.createdBy());
            row.setCreatedAt(base);
            row.setUpdatedAt(base);
            store.tasks.put(row.getId(), row);
            store.nextTaskId = Math.max(store.nextTaskId, row.getId() + 1);
            int order = 0;
            for (Long messageId : item.sourceMessageIds()) {
                WbTaskSourceMessage source = new WbTaskSourceMessage();
                source.setId(store.nextTaskSourceId++);
                source.setTaskId(row.getId());
                source.setMessageId(messageId);
                source.setSortOrder(order++);
                source.setCreatedAt(base);
                store.taskSources.put(source.getId(), source);
            }
        }
        return store;
    }

    private static LocalDateTime seedMessageTime(SeedFixture seed, long messageId, LocalDateTime fallback) {
        if (seed.message(messageId) == null) {
            return fallback;
        }
        return LocalDateTime.ofInstant(seed.message(messageId).sentAt().toInstant(), SHANGHAI);
    }

    @Override
    public List<WbEvent> listEvents() {
        return copyList(events.values(), Comparator.comparingLong(WbEvent::getId));
    }

    @Override
    public Optional<WbEvent> findEvent(long id) {
        return Optional.ofNullable(events.get(id));
    }

    @Override
    public List<WbEventEvidence> listEvidence() {
        return copyList(evidence.values(), Comparator
            .comparingLong(WbEventEvidence::getEventId)
            .thenComparing(e -> e.getSortOrder() == null ? 0 : e.getSortOrder())
            .thenComparingLong(WbEventEvidence::getId));
    }

    @Override
    public List<WbQuestionThread> listQuestions() {
        Map<Long, WbQuestionThread> current = staleReplayView == null
            ? questions : staleReplayView.questions;
        return copyList(current.values(), Comparator
            .comparing(WbQuestionThread::getAskedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(WbQuestionThread::getId, Comparator.reverseOrder()));
    }

    @Override
    public Optional<WbQuestionThread> findQuestion(long id) {
        return Optional.ofNullable(questions.get(id));
    }

    @Override
    public WbQuestionThread insertQuestion(WbQuestionThread question) {
        if (question.getId() == null) {
            question.setId(nextQuestionId++);
        } else {
            nextQuestionId = Math.max(nextQuestionId, question.getId() + 1);
        }
        questions.put(question.getId(), question);
        return question;
    }

    @Override
    public void updateQuestionCode(long id, String code) {
        WbQuestionThread row = questions.get(id);
        if (row != null) {
            row.setCode(code);
        }
    }

    @Override
    public void updateQuestionStatus(long id, String status, LocalDateTime updatedAt) {
        WbQuestionThread row = questions.get(id);
        if (row == null) {
            return;
        }
        WbQuestionThread copy = copyQuestion(row);
        copy.setStatus(status);
        copy.setUpdatedAt(updatedAt);
        questions.put(id, copy);
    }

    @Override
    public List<WbQuestionSourceMessage> listQuestionSources() {
        return copyList(questionSources.values(), Comparator
            .comparingLong(WbQuestionSourceMessage::getQuestionId)
            .thenComparing(s -> s.getSortOrder() == null ? 0 : s.getSortOrder())
            .thenComparingLong(WbQuestionSourceMessage::getId));
    }

    @Override
    public void insertQuestionSources(List<WbQuestionSourceMessage> rows) {
        for (WbQuestionSourceMessage row : rows) {
            if (row.getId() == null) {
                row.setId(nextSourceId++);
            }
            questionSources.put(row.getId(), row);
        }
    }

    @Override
    public List<WbQuestionReply> listQuestionReplies() {
        Map<Long, WbQuestionReply> current = staleReplayView == null
            ? replies : staleReplayView.replies;
        return copyList(current.values(), Comparator
            .comparing(WbQuestionReply::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(WbQuestionReply::getId, Comparator.reverseOrder()));
    }

    @Override
    public Optional<WbQuestionReply> findQuestionReplyByMessage(long messageId) {
        Map<Long, WbQuestionReply> current = staleReplayView == null ? replies : staleReplayView.replies;
        return current.values().stream().filter(row -> row.getMessageId() == messageId).findFirst();
    }

    @Override
    public Optional<WbQuestionReply> findQuestionReplyByMessageForShare(long messageId) {
        return replies.values().stream().filter(row -> row.getMessageId() == messageId).findFirst();
    }

    @Override
    public void insertQuestionReply(WbQuestionReply reply) {
        if (reply.getId() == null) {
            reply.setId(nextReplyId++);
        }
        replies.put(reply.getId(), reply);
    }

    @Override
    public Optional<WbQuestionThread> findQuestionForShare(long questionId) {
        return Optional.ofNullable(questions.get(questionId));
    }

    @Override
    public List<WbTask> listTasks() {
        return copyList(tasks.values(), Comparator.comparingLong(WbTask::getId).reversed());
    }

    @Override
    public Optional<WbTask> findTask(long id) {
        return Optional.ofNullable(tasks.get(id));
    }

    @Override
    public WbTask insertTask(WbTask task) {
        if (task.getId() == null) {
            task.setId(nextTaskId++);
        } else {
            nextTaskId = Math.max(nextTaskId, task.getId() + 1);
        }
        tasks.put(task.getId(), task);
        return task;
    }

    @Override
    public void updateTaskCode(long id, String code) {
        WbTask row = tasks.get(id);
        if (row != null) {
            row.setCode(code);
        }
    }

    @Override
    public List<WbTaskSourceMessage> listTaskSources() {
        return copyList(taskSources.values(), Comparator
            .comparingLong(WbTaskSourceMessage::getTaskId)
            .thenComparing(s -> s.getSortOrder() == null ? 0 : s.getSortOrder())
            .thenComparingLong(WbTaskSourceMessage::getId));
    }

    @Override
    public void insertTaskSources(List<WbTaskSourceMessage> rows) {
        for (WbTaskSourceMessage row : rows) {
            if (row.getId() == null) {
                row.setId(nextTaskSourceId++);
            }
            taskSources.put(row.getId(), row);
        }
    }

    @Override
    public List<WbPersonalTodo> listPersonalTodosByUser(long userId) {
        return copyList(todos.values().stream().filter(todo -> todo.getUserId() == userId).toList(),
            Comparator.comparingLong(WbPersonalTodo::getId));
    }

    @Override
    public Optional<WbPersonalTodo> findPersonalTodo(long userId, long taskId) {
        return todos.values().stream()
            .filter(todo -> todo.getUserId() == userId && todo.getTaskId() == taskId).findFirst();
    }

    @Override
    public WbPersonalTodo insertPersonalTodo(WbPersonalTodo todo) {
        if (todo.getId() == null) {
            todo.setId(nextTodoId++);
        }
        todos.put(todo.getId(), todo);
        return todo;
    }

    @Override
    public void updatePersonalTodo(long id, String todoText, LocalDate dueDate, LocalDateTime updatedAt) {
        WbPersonalTodo row = todos.get(id);
        if (row == null) {
            return;
        }
        WbPersonalTodo copy = copyTodo(row);
        copy.setTodoText(todoText);
        copy.setDueDate(dueDate);
        copy.setUpdatedAt(updatedAt);
        todos.put(id, copy);
    }

    @Override
    public void deletePersonalTodo(long id) {
        todos.remove(id);
    }

    public void putEvent(WbEvent event) {
        if (event.getId() == null) {
            event.setId(events.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1);
        }
        events.put(event.getId(), event);
    }

    public void putEvidence(WbEventEvidence row) {
        if (row.getId() == null) {
            row.setId(nextEvidenceId++);
        }
        evidence.put(row.getId(), row);
    }

    public void putQuestion(WbQuestionThread row) {
        if (row.getId() == null) {
            row.setId(nextQuestionId++);
        }
        questions.put(row.getId(), row);
    }

    public void putQuestionSource(long questionId, long messageId, int sortOrder) {
        WbQuestionSourceMessage row = new WbQuestionSourceMessage();
        row.setId(nextSourceId++);
        row.setQuestionId(questionId);
        row.setMessageId(messageId);
        row.setSortOrder(sortOrder);
        row.setCreatedAt(LocalDateTime.parse("2026-12-29T10:00:00"));
        questionSources.put(row.getId(), row);
    }

    public void putQuestionReply(WbQuestionReply row) {
        if (row.getId() == null) {
            row.setId(nextReplyId++);
        }
        replies.put(row.getId(), row);
    }

    public void putTask(WbTask row) {
        if (row.getId() == null) {
            row.setId(nextTaskId++);
        }
        tasks.put(row.getId(), row);
    }

    public void putTaskSource(long taskId, long messageId, int sortOrder) {
        WbTaskSourceMessage row = new WbTaskSourceMessage();
        row.setId(nextTaskSourceId++);
        row.setTaskId(taskId);
        row.setMessageId(messageId);
        row.setSortOrder(sortOrder);
        row.setCreatedAt(LocalDateTime.parse("2026-12-29T10:00:00"));
        taskSources.put(row.getId(), row);
    }

    public void removeQuestion(long id) {
        questions.remove(id);
        questionSources.values().removeIf(row -> row.getQuestionId() == id);
    }

    public void removeTask(long id) {
        tasks.remove(id);
        taskSources.values().removeIf(row -> row.getTaskId() == id);
    }

    public State snapshot() {
        return new State(new LinkedHashMap<>(events), new LinkedHashMap<>(evidence),
            new LinkedHashMap<>(questions), new LinkedHashMap<>(questionSources),
            new LinkedHashMap<>(replies), new LinkedHashMap<>(tasks), new LinkedHashMap<>(taskSources),
            new LinkedHashMap<>(todos), nextEvidenceId, nextQuestionId, nextSourceId, nextReplyId,
            nextTaskId, nextTaskSourceId, nextTodoId);
    }

    /** Simulates the older REPEATABLE-READ snapshot on ordinary reads only; FOR SHARE stays current. */
    public void useStaleReplayView(State state) {
        staleReplayView = state;
    }

    public void clearStaleReplayView() {
        staleReplayView = null;
    }

    public void restore(State state) {
        events.clear();
        events.putAll(state.events);
        evidence.clear();
        evidence.putAll(state.evidence);
        questions.clear();
        questions.putAll(state.questions);
        questionSources.clear();
        questionSources.putAll(state.questionSources);
        replies.clear();
        replies.putAll(state.replies);
        tasks.clear();
        tasks.putAll(state.tasks);
        taskSources.clear();
        taskSources.putAll(state.taskSources);
        todos.clear();
        todos.putAll(state.todos);
        nextEvidenceId = state.nextEvidenceId;
        nextQuestionId = state.nextQuestionId;
        nextSourceId = state.nextSourceId;
        nextReplyId = state.nextReplyId;
        nextTaskId = state.nextTaskId;
        nextTaskSourceId = state.nextTaskSourceId;
        nextTodoId = state.nextTodoId;
    }

    public static final class State {
        final Map<Long, WbEvent> events;
        final Map<Long, WbEventEvidence> evidence;
        final Map<Long, WbQuestionThread> questions;
        final Map<Long, WbQuestionSourceMessage> questionSources;
        final Map<Long, WbQuestionReply> replies;
        final Map<Long, WbTask> tasks;
        final Map<Long, WbTaskSourceMessage> taskSources;
        final Map<Long, WbPersonalTodo> todos;
        final long nextEvidenceId;
        final long nextQuestionId;
        final long nextSourceId;
        final long nextReplyId;
        final long nextTaskId;
        final long nextTaskSourceId;
        final long nextTodoId;

        State(Map<Long, WbEvent> events, Map<Long, WbEventEvidence> evidence,
              Map<Long, WbQuestionThread> questions, Map<Long, WbQuestionSourceMessage> questionSources,
              Map<Long, WbQuestionReply> replies, Map<Long, WbTask> tasks,
              Map<Long, WbTaskSourceMessage> taskSources, Map<Long, WbPersonalTodo> todos,
              long nextEvidenceId, long nextQuestionId, long nextSourceId, long nextReplyId,
              long nextTaskId, long nextTaskSourceId, long nextTodoId) {
            this.events = events;
            this.evidence = evidence;
            this.questions = questions;
            this.questionSources = questionSources;
            this.replies = replies;
            this.tasks = tasks;
            this.taskSources = taskSources;
            this.todos = todos;
            this.nextEvidenceId = nextEvidenceId;
            this.nextQuestionId = nextQuestionId;
            this.nextSourceId = nextSourceId;
            this.nextReplyId = nextReplyId;
            this.nextTaskId = nextTaskId;
            this.nextTaskSourceId = nextTaskSourceId;
            this.nextTodoId = nextTodoId;
        }
    }

    private static <T> List<T> copyList(java.util.Collection<T> values, Comparator<T> comparator) {
        List<T> list = new ArrayList<>(values);
        list.sort(comparator);
        return List.copyOf(list);
    }

    private static WbQuestionThread copyQuestion(WbQuestionThread row) {
        WbQuestionThread copy = new WbQuestionThread();
        copy.setId(row.getId());
        copy.setCode(row.getCode());
        copy.setEventId(row.getEventId());
        copy.setTitle(row.getTitle());
        copy.setQuestionText(row.getQuestionText());
        copy.setAskedBy(row.getAskedBy());
        copy.setAskedAt(row.getAskedAt());
        copy.setSourceConversationId(row.getSourceConversationId());
        copy.setAnchorMessageId(row.getAnchorMessageId());
        copy.setAssigneeId(row.getAssigneeId());
        copy.setStatus(row.getStatus());
        copy.setKind(row.getKind());
        copy.setTopic(row.getTopic());
        copy.setDepartmentId(row.getDepartmentId());
        copy.setResolvedAt(row.getResolvedAt());
        copy.setVerifySummary(row.getVerifySummary());
        copy.setCreatedAt(row.getCreatedAt());
        copy.setUpdatedAt(row.getUpdatedAt());
        return copy;
    }

    private static WbPersonalTodo copyTodo(WbPersonalTodo row) {
        WbPersonalTodo copy = new WbPersonalTodo();
        copy.setId(row.getId());
        copy.setUserId(row.getUserId());
        copy.setTaskId(row.getTaskId());
        copy.setTodoText(row.getTodoText());
        copy.setDueDate(row.getDueDate());
        copy.setCreatedAt(row.getCreatedAt());
        copy.setUpdatedAt(row.getUpdatedAt());
        return copy;
    }
}
