package com.astra.workbench.testsupport;

import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * In-memory fixture built from database/02_seed_sample.sql for M0 samples.
 *
 * <p>Anchors: U008 (张涛), conversation 4, message 803, event 2 (YS-1102), question 20 (Q-101).
 * Constructed cases: hidden evidence (messages 189/532/809/819/1768 in conversations U008 cannot read),
 * independent questions 23/24, and constructed question 901 whose parent event 901 is invisible to U008.
 * Only the seed rows needed by the samples are included; this is not a database or production bean.</p>
 */
public final class SeedFixture {
    public record Evidence(long messageId, String summary, String stage, String kind, String useType,
                           int sortOrder) {}

    public record Event(long id, String code, String title, List<Evidence> evidence) {}

    public record Question(long id, String code, Long eventId, String title, String questionText,
                           long askedBy, Long assigneeId, String status, List<Long> sourceMessageIds) {}

    public record Task(long id, String code, long eventId, String text, Long ownerId, String status,
                       String dueText, Long createdBy, List<Long> sourceMessageIds) {}

    public record Reply(long questionId, long messageId, long repliedBy) {}

    private static final Map<Long, String> DEPARTMENT_NAMES = Map.of(
        1L, "云网运营部",
        2L, "网络监控中心",
        3L, "传输维护中心",
        4L, "信息化部",
        5L, "政企客户部",
        6L, "平台运维");

    private final Map<Long, CurrentUser> users = new LinkedHashMap<>();
    private final Map<Long, ConversationQuery.Conversation> conversations = new LinkedHashMap<>();
    private final Map<Long, Set<Long>> members = new LinkedHashMap<>();
    private final Map<Long, MessageQuery.Message> messages = new LinkedHashMap<>();
    private final Map<Long, Event> events = new LinkedHashMap<>();
    private final Map<Long, Question> questions = new LinkedHashMap<>();
    private final Map<Long, Task> tasks = new LinkedHashMap<>();
    private final Map<Long, Reply> replies = new LinkedHashMap<>();
    private long nextMessageId = 10001;
    private long nextQuestionId = 1001;
    private long nextTaskId = 1001;
    private long nextReplyId = 1;

    private SeedFixture() {
    }

    public static SeedFixture seedSample() {
        SeedFixture fixture = new SeedFixture();
        fixture.loadUsers();
        fixture.loadConversations();
        fixture.loadMessages();
        fixture.loadEvents();
        fixture.loadQuestions();
        fixture.loadTasks();
        return fixture;
    }

    private void loadUsers() {
        addUser(1, "U001", "张伟", 1, CurrentUser.Role.MANAGER, CurrentUser.AccountStatus.ACTIVE);
        addUser(2, "U002", "李敏", 1, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(3, "U003", "陈浩", 1, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(4, "U004", "王静", 1, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(5, "U005", "王磊", 2, CurrentUser.Role.MANAGER, CurrentUser.AccountStatus.ACTIVE);
        addUser(6, "U006", "陈晨", 2, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(7, "U007", "刘洋", 2, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(8, "U008", "张涛", 2, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(9, "U009", "赵强", 3, CurrentUser.Role.MANAGER, CurrentUser.AccountStatus.ACTIVE);
        addUser(10, "U010", "周明", 3, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(11, "U011", "黄博", 3, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(12, "U012", "徐杰", 3, CurrentUser.Role.OPS, CurrentUser.AccountStatus.ACTIVE);
        addUser(13, "U013", "孙悦", 4, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(14, "U014", "李阳", 4, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(15, "U015", "王芳", 4, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(16, "U016", "刘刚", 4, CurrentUser.Role.MANAGER, CurrentUser.AccountStatus.ACTIVE);
        addUser(17, "U017", "赵敏", 5, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(18, "U018", "杨帆", 5, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.ACTIVE);
        addUser(19, "U019", "吴斌", 5, CurrentUser.Role.FRONTLINE, CurrentUser.AccountStatus.DISABLED);
        addUser(20, "U020", "陈强", 5, CurrentUser.Role.MANAGER, CurrentUser.AccountStatus.ACTIVE);
        addUser(21, "SA01", "系统管理员", 6, CurrentUser.Role.ADMIN, CurrentUser.AccountStatus.ACTIVE);
    }

    private void addUser(long id, String account, String name, long departmentId,
                         CurrentUser.Role role, CurrentUser.AccountStatus status) {
        users.put(id, new CurrentUser(id, role, account, name, departmentId, status));
    }

    private void loadConversations() {
        addConversation(1, "C001", "网络故障应急处置群", Set.of(1L, 2L, 5L, 6L, 7L, 8L, 9L, 11L, 12L, 16L, 17L, 20L));
        addConversation(4, "C004", "传输维护协同群", Set.of(2L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 17L, 18L));
        addConversation(6, "C006", "政企客户服务保障群", Set.of(1L, 2L, 5L, 7L, 9L, 10L, 11L, 16L, 17L, 18L, 19L, 20L));
        addConversation(16, "C016", "", Set.of(2L, 17L));
    }

    private void addConversation(long id, String code, String name, Set<Long> memberIds) {
        conversations.put(id, new ConversationQuery.Conversation(id, code, name));
        members.put(id, Collections.unmodifiableSet(new LinkedHashSet<>(memberIds)));
    }

    private void loadMessages() {
        addMessage(189, "MA000189", 6, 7,
            "客户服务，客户联系人那边谁方便联系，想再问一下沟通顺序", "2026-11-01T14:32:55+08:00", null);
        addMessage(532, "MA000532", 6, 17,
            "产业园回访这边，工单 YS-1102。园区三家企业共四次来电，提出恢复后逐一通知",
            "2026-11-03T09:10:00+08:00", null);
        addMessage(534, "MA000534", 1, 17,
            "高新区政企专线中断（YS-1102）\n产业园三家企业无法访问总部，报障四次",
            "2026-11-03T09:12:00+08:00", null);
        addMessage(586, "MA000586", 4, 9,
            "高新现场这边，工单 YS-1102。黄博前往产业园，核实三条专线共同段",
            "2026-11-03T09:33:00+08:00", null);
        addMessage(629, "MA000629", 1, 9,
            "高新专线补充一下，三家共用的接入线路中断，黄博负责现场",
            "2026-11-03T09:50:00+08:00", 534L);
        addMessage(660, "MA000660", 4, 11,
            "高新现场，接续盒进水，共同段受损，需要重新接续",
            "2026-11-03T10:08:00+08:00", 586L);
        addMessage(803, "MA000803", 4, 11,
            "高新现场，接续完成，交监控侧验证",
            "2026-11-03T11:19:00+08:00", 660L);
        addMessage(809, "MA000809", 16, 17,
            "高新专线那块，客户的会议室和其他地方的“远程办公断开”的情况能按同一个时点看吗",
            "2026-11-03T11:25:16+08:00", null);
        addMessage(814, "MA000814", 1, 5,
            "高新专线这边同步一下，接续后监控正常，三条专线均通过复测",
            "2026-11-03T11:28:00+08:00", 629L);
        addMessage(819, "MA000819", 6, 2,
            "产业园回访这边，三条线路复测通过，请客户经理分头回访",
            "2026-11-03T11:35:00+08:00", 532L);
        addMessage(1768, "MA001768", 6, 17,
            "产业园回访，第三家已确认，三份回访记录齐全",
            "2026-11-05T13:50:00+08:00", 1455L);
    }

    private void addMessage(long id, String code, long conversationId, long senderId,
                            String content, String sentAt, Long replyToMessageId) {
        CurrentUser sender = users.get(senderId);
        messages.put(id, new MessageQuery.Message(id, code, conversationId, senderId,
            sender == null ? "用户" + senderId : sender.name(), content,
            OffsetDateTime.parse(sentAt), replyToMessageId, Set.of()));
    }

    private void loadEvents() {
        events.put(2L, new Event(2, "YS-1102", "高新区产业园三条专线中断", List.of(
            new Evidence(532, "三家企业共四次来电，要求恢复后逐家通知。", "报障", "业务上下文", "NORMAL", 0),
            new Evidence(660, "现场发现接续盒进水、共同段受损，需要重新接续。", "抢修中", "业务上下文", "NORMAL", 5),
            new Evidence(803, "现场接续完成，交监控侧验证，仍待复测。", "待复测", "进展或结果", "NORMAL", 12),
            new Evidence(809, "", "问句", "问句", "NORMAL", 13),
            new Evidence(814, "监控侧确认接续后正常，三条专线均通过复测。", "复测通过", "进展或结果", "NORMAL", 15),
            new Evidence(819, "三条线路复测通过，已安排客户经理逐家回访。", "回访中", "进展或结果", "NORMAL", 16))));
        // Constructed: only evidence is in conversation 6, which U008 cannot read.
        events.put(901L, new Event(901, "YS-901", "构造样例：仅隐藏会话有证据的事件", List.of(
            new Evidence(819, "仅隐藏会话可见的证据。", "构造", "构造", "NORMAL", 0))));
    }

    private void loadQuestions() {
        questions.put(20L, new Question(20, "Q-101", 2L, "三条专线复测是否完成", "客户在等，三条都复测了吗？",
            11, 8L, "OPEN", List.of(803L, 814L, 819L)));
        questions.put(23L, new Question(23, "Q-104", null, "客户联系人谁方便联系",
            "客户服务，客户联系人那边谁方便联系，想再问一下沟通顺序", 7, null, "UNCLAIMED", List.of(189L)));
        questions.put(24L, new Question(24, "Q-105", null, "监控日报与明细条数不一致",
            "监控日报汇总和明细差了十几条，是不是刷新时点不同？", 11, 8L, "REPLIED", List.of(803L)));
        // Constructed: visible to its creator/assignee U008, while parent event 901 is not visible to U008.
        questions.put(901L, new Question(901, "Q-901", 901L, "构造样例：父事件不可见的问题单",
            "构造样例：来源为空，仅创建人或被指派者可见。", 11, 8L, "OPEN", List.of()));
    }

    private void loadTasks() {
        tasks.put(1L, new Task(1, "TASK-001", 2, "核实三条专线共同段", 11L, "COMPLETED", "", null,
            List.of(586L, 660L)));
        tasks.put(2L, new Task(2, "TASK-002", 2, "分头回访三家企业", null, "COMPLETED", "", null,
            List.of(819L, 1768L)));
    }

    public Map<Long, CurrentUser> users() {
        return Collections.unmodifiableMap(users);
    }

    public CurrentUser user(long id) {
        return users.get(id);
    }

    public String departmentName(long departmentId) {
        return DEPARTMENT_NAMES.get(departmentId);
    }

    public Map<Long, ConversationQuery.Conversation> conversations() {
        return Collections.unmodifiableMap(conversations);
    }

    public ConversationQuery.Conversation conversation(long id) {
        return conversations.get(id);
    }

    public Set<Long> conversationMembers(long conversationId) {
        return members.getOrDefault(conversationId, Set.of());
    }

    public boolean isMember(long conversationId, long userId) {
        return conversationMembers(conversationId).contains(userId);
    }

    public void removeConversationMember(long conversationId, long userId) {
        Set<Long> current = members.get(conversationId);
        if (current == null) {
            return;
        }
        Set<Long> next = new LinkedHashSet<>(current);
        next.remove(userId);
        members.put(conversationId, Collections.unmodifiableSet(next));
    }

    public Map<Long, MessageQuery.Message> messages() {
        return Collections.unmodifiableMap(messages);
    }

    public MessageQuery.Message message(long id) {
        return messages.get(id);
    }

    public void putMessage(MessageQuery.Message message) {
        messages.put(message.id(), message);
    }

    public Map<Long, Event> events() {
        return Collections.unmodifiableMap(events);
    }

    public Event event(long id) {
        return events.get(id);
    }

    public Map<Long, Question> questions() {
        return Collections.unmodifiableMap(questions);
    }

    public Question question(long id) {
        return questions.get(id);
    }

    public void putQuestion(Question question) {
        questions.put(question.id(), question);
    }

    public void removeQuestion(long id) {
        questions.remove(id);
    }

    public Map<Long, Task> tasks() {
        return Collections.unmodifiableMap(tasks);
    }

    public Task task(long id) {
        return tasks.get(id);
    }

    public void putTask(Task task) {
        tasks.put(task.id(), task);
    }

    public void removeTask(long id) {
        tasks.remove(id);
    }

    public Map<Long, Reply> replies() {
        return Collections.unmodifiableMap(replies);
    }

    public Reply bindReply(long questionId, long messageId, long repliedBy) {
        Reply reply = new Reply(questionId, messageId, repliedBy);
        replies.put(nextReplyId++, reply);
        return reply;
    }

    public long newMessageId() {
        return nextMessageId++;
    }

    public long newQuestionId() {
        return nextQuestionId++;
    }

    public long newTaskId() {
        return nextTaskId++;
    }

    public FixtureState snapshot() {
        return new FixtureState(new LinkedHashMap<>(messages), new LinkedHashMap<>(replies));
    }

    public void restore(FixtureState state) {
        messages.clear();
        messages.putAll(state.messages);
        replies.clear();
        replies.putAll(state.replies);
    }

    public record FixtureState(Map<Long, MessageQuery.Message> messages, Map<Long, Reply> replies) {}
}
