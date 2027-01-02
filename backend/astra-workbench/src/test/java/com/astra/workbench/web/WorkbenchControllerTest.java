package com.astra.workbench.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.astra.common.api.ApiError;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.CurrentUserProvider;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.reply.WorkbenchReplyService;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.todo.PersonalTodoService;
import com.astra.workbench.testsupport.InMemoryConversationQuery;
import com.astra.workbench.testsupport.InMemoryCurrentUserProvider;
import com.astra.workbench.testsupport.InMemoryMessageCommand;
import com.astra.workbench.testsupport.InMemoryMessageQuery;
import com.astra.workbench.testsupport.InMemoryUserDirectoryQuery;
import com.astra.workbench.testsupport.InMemoryWorkbenchStore;
import com.astra.workbench.testsupport.RecordingAuditService;
import com.astra.workbench.testsupport.SeedFixture;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Standalone MockMvc contract tests for the six workbench endpoints and JSON field names. */
class WorkbenchControllerTest {
    private SeedFixture seed;
    private InMemoryWorkbenchStore store;
    private WorkbenchReadModel readModel;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = mockMvcFor(8);
    }

    private MockMvc mockMvcFor(long userId) {
        seed = SeedFixture.seedSample();
        store = InMemoryWorkbenchStore.fromSeed(seed);
        InMemoryMessageQuery messages = new InMemoryMessageQuery(seed);
        InMemoryConversationQuery conversations = new InMemoryConversationQuery(seed);
        InMemoryUserDirectoryQuery directory = new InMemoryUserDirectoryQuery(seed);
        RecordingAuditService audit = new RecordingAuditService();
        InMemoryMessageCommand command = new InMemoryMessageCommand(seed);
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"), WorkbenchSupport.SHANGHAI);
        readModel = new WorkbenchReadModel(store, messages, conversations, directory);
        WorkbenchReplyService replyService = new WorkbenchReplyService(store, readModel, messages,
            conversations, command, audit, clock);
        PersonalTodoService todoService = new PersonalTodoService(store, readModel, audit, clock);
        CurrentUserProvider currentUsers = new InMemoryCurrentUserProvider(seed, seed.user(userId));
        WorkbenchController controller = new WorkbenchController(readModel, replyService, todoService,
            currentUsers);
        JsonMapper mapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();
        return MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new TestAdvice())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
            .build();
    }

    @Test
    void listEventsDetailAndConversationQuestionsExposeOpenApiFields() throws Exception {
        mvc.perform(get("/api/workbench/events")
                .param("filter", "all").param("page", "1").param("pageSize", "20")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.requestId").value("req_mvc"))
            .andExpect(jsonPath("$.data.total").value(3))
            .andExpect(jsonPath("$.data.counts.all").value(3))
            .andExpect(jsonPath("$.data.counts.mine").value(3))
            .andExpect(jsonPath("$.data.counts.other").value(0))
            .andExpect(jsonPath("$.data.counts.pending").value(2))
            .andExpect(jsonPath("$.data.items", hasSize(3)))
            .andExpect(jsonPath("$.data.items[0].itemType").value("question"))
            .andExpect(jsonPath("$.data.items[1].itemType").value("event"))
            .andExpect(jsonPath("$.data.items[1].itemId").value(2))
            .andExpect(jsonPath("$.data.items[1].code").value("YS-1102"))
            .andExpect(jsonPath("$.data.items[1].pendingTags[0]").value("等我答"))
            .andExpect(jsonPath("$.data.items[1].evidenceTime")
                .value("2026-11-03T11:28:00+08:00"));

        mvc.perform(get("/api/workbench/items/event/2").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.itemType").value("event"))
            .andExpect(jsonPath("$.data.itemId").value(2))
            .andExpect(jsonPath("$.data.eventId").value(2))
            .andExpect(jsonPath("$.data.code").value("YS-1102"))
            .andExpect(jsonPath("$.data.progress.summary")
                .value("监控侧确认接续后正常，三条专线均通过复测。"))
            .andExpect(jsonPath("$.data.progress.messageIds", hasSize(2)))
            .andExpect(jsonPath("$.data.questions[0].code").value("Q-101"))
            .andExpect(jsonPath("$.data.questions[0].sourceMessageIds", hasSize(2)))
            .andExpect(jsonPath("$.data.tasks[0].code").value("TASK-001"))
            .andExpect(jsonPath("$.data.evidence", hasSize(3)))
            .andExpect(jsonPath("$.data.sources", hasSize(4)));

        mvc.perform(get("/api/workbench/items/question/24").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.itemType").value("question"))
            .andExpect(jsonPath("$.data.eventId").value(nullValue()))
            .andExpect(jsonPath("$.data.code").value("Q-105"))
            .andExpect(jsonPath("$.data.tasks", hasSize(0)))
            .andExpect(jsonPath("$.data.evidence", hasSize(0)));

        mvc.perform(get("/api/workbench/conversations/4/questions")
                .param("page", "1").param("pageSize", "20").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(2))
            .andExpect(jsonPath("$.data.items[0].id").value(24))
            .andExpect(jsonPath("$.data.items[1].id").value(20))
            .andExpect(jsonPath("$.data.items[1].eventId").value(2));

        mvc.perform(get("/api/workbench/items/bad/2").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void invisibleParentAndLegacyReplyKeepOnlyContractNullableFields() throws Exception {
        mvc.perform(get("/api/workbench/items/question/901"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.updatedAt").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.eventId").value(nullValue()))
            .andExpect(jsonPath("$.data.questions[0].eventCode").value(nullValue()));
        mvc.perform(post("/api/workbench/replies").contentType("application/json")
                .content("{\"targetConversationId\":4,\"content\":\"兼容旧请求\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.message.replyTo").value(nullValue()))
            .andExpect(jsonPath("$.data.question").doesNotHaveJsonPath());
    }

    @Test
    void replyAndPersonalTodoEndpointsUseContractPathsAndIdempotency() throws Exception {
        addTask(3L, "TASK-003", 8L, "ASSIGNED", 803L);
        String body = "{\"targetConversationId\":4,\"questionId\":20,"
            + "\"content\":\"Mvc 工作台回复\",\"replyToMessageId\":803,\"citedMessageIds\":[803]}";
        mvc.perform(post("/api/workbench/replies")
                .header("X-Idempotency-Key", "mvc-key")
                .contentType("application/json").content(body)
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.deduplicated").value(false))
            .andExpect(jsonPath("$.data.message.id").value(10001))
            .andExpect(jsonPath("$.data.message.conversationId").value(4))
            .andExpect(jsonPath("$.data.message.replyTo.messageId").value(803))
            .andExpect(jsonPath("$.data.question.id").value(20))
            .andExpect(jsonPath("$.data.question.status").value("REPLIED"));

        mvc.perform(post("/api/workbench/replies")
                .header("X-Idempotency-Key", "mvc-key")
                .contentType("application/json").content(body)
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.deduplicated").value(true))
            .andExpect(jsonPath("$.data.message.id").value(10001));

        mvc.perform(post("/api/workbench/replies")
                .contentType("application/json")
                .content("{\"targetConversationId\":4,\"questionId\":23,\"content\":\"隐藏问题\"}")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mvc.perform(post("/api/workbench/replies")
                .contentType("application/json")
                .content("{\"targetConversationId\":4,\"content\":\"\"}")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(put("/api/workbench/tasks/3/personal-todo")
                .contentType("application/json")
                .content("{\"text\":\"Mvc 待办\",\"dueDate\":\"2026-12-31\"}")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.taskId").value(3))
            .andExpect(jsonPath("$.data.text").value("Mvc 待办"))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-31"));

        mvc.perform(delete("/api/workbench/tasks/3/personal-todo")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data").value(nullValue()));

        mvc.perform(delete("/api/workbench/tasks/3/personal-todo")
                .requestAttr("requestId", "req_mvc"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void blankConversationNameIsOmittedOnlyFromOptionalSourceMetadata() throws Exception {
        mockMvcFor(2).perform(get("/api/workbench/items/event/2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.sources[?(@.id == 809)].conversationName").isEmpty())
            .andExpect(jsonPath("$.data.sources[?(@.id == 809)].sentAt", hasSize(1)))
            .andExpect(jsonPath("$.data.sources[?(@.id == 809)].senderName", hasSize(1)))
            .andExpect(jsonPath("$.data.evidence[?(@.messageId == 809)].conversationName", hasSize(1)));
    }

    @Test
    void iter3QuickFiltersCandidatesAndEventOverviewsExposeContractFields() throws Exception {
        addTask(3L, "TASK-003", 8L, "ASSIGNED", 803L);
        addTask(4L, "TASK-004", 8L, "COMPLETED", 803L);

        mvc.perform(get("/api/workbench/events")
                .param("filter", "all").param("quickFilter", "awaitingReply")
                .param("page", "1").param("pageSize", "20").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(2))
            .andExpect(jsonPath("$.data.counts.all").value(2))
            .andExpect(jsonPath("$.data.counts.pending").value(2))
            .andExpect(jsonPath("$.data.items[1].itemId").value(2))
            .andExpect(jsonPath("$.data.items[1].matchedQuestionIds[0]").value(20))
            .andExpect(jsonPath("$.data.items[1].matchedTaskIds[0]").value(3));

        mvc.perform(get("/api/workbench/events")
                .param("filter", "all").param("quickFilter", "myTasks")
                .param("page", "1").param("pageSize", "20").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].itemId").value(2))
            .andExpect(jsonPath("$.data.items[0].matchedTaskIds", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].matchedTaskIds[0]").value(3));

        mvc.perform(get("/api/workbench/events")
                .param("quickFilter", "awaitingReply", "myTasks"))
            .andExpect(status().isBadRequest());

        mvc.perform(get("/api/workbench/events")
                .param("quickFilter", "bad").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/workbench/candidates")
                .param("page", "1").param("pageSize", "20").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/workbench/events/overviews")
                .param("eventIds", "901,2").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data", hasSize(1)))
            .andExpect(jsonPath("$.data[0].eventId").value(2))
            .andExpect(jsonPath("$.data[0].conversationName").value("网络故障应急处置群"))
            .andExpect(jsonPath("$.data[0].questionCount").value(1))
            .andExpect(jsonPath("$.data[0].replyCount").value(0))
            .andExpect(jsonPath("$.data[0].taskCount").value(3))
            .andExpect(jsonPath("$.data[0].completedTaskCount").value(2))
            .andExpect(jsonPath("$.data[0].awaitingReply", hasSize(1)))
            .andExpect(jsonPath("$.data[0].awaitingReply[0].id").value(20))
            .andExpect(jsonPath("$.data[0].updatedAt").isNotEmpty());

        mvc.perform(get("/api/workbench/events/overviews")
                .param("eventIds", "2,2").requestAttr("requestId", "req_mvc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @ParameterizedTest
    @CsvSource({
        "EVENT, YS-1102, 2, 高新区产业园三条专线中断,",
        "QUESTION, Q-101, 20, 三条专线复测是否完成, 2",
        "QUESTION, Q-105, 24, 监控日报与明细条数不一致,",
        "QUESTION, Q-901, 901, 构造样例：父事件不可见的问题单,"
    })
    void candidateResponsesOmitAbsentFieldsAndKeepVisibleParent(String type, String code, int id,
                                                                String label, Integer eventId) throws Exception {
        ResultActions response = mvc.perform(get("/api/workbench/candidates")
                .param("type", type).param("q", code).param("page", "1").param("pageSize", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.pageSize").value(1))
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].type").value(type))
            .andExpect(jsonPath("$.data.items[0].id").value(id))
            .andExpect(jsonPath("$.data.items[0].code").value(code))
            .andExpect(jsonPath("$.data.items[0].label").value(label))
            .andExpect(jsonPath("$.data.items[0].conversationId").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].conversationName").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].senderName").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].sentAt").doesNotHaveJsonPath());
        if (eventId == null) {
            response.andExpect(jsonPath("$.data.items[0].eventId").doesNotHaveJsonPath());
        } else {
            response.andExpect(jsonPath("$.data.items[0].eventId").value(eventId));
        }
    }

    @Test
    void candidateEmptyPageKeepsTotal() throws Exception {
        mvc.perform(get("/api/workbench/candidates")
                .param("type", "QUESTION").param("q", "Q-101").param("page", "2").param("pageSize", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(0)))
            .andExpect(jsonPath("$.data.page").value(2))
            .andExpect(jsonPath("$.data.pageSize").value(1))
            .andExpect(jsonPath("$.data.total").value(1));
    }

    @ParameterizedTest
    @CsvSource({"EVENT, YS-901", "QUESTION, Q-104"})
    void candidateSearchDoesNotExposeNonMemberItems(String type, String code) throws Exception {
        mvc.perform(get("/api/workbench/candidates").param("type", type).param("q", code))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(0)))
            .andExpect(jsonPath("$.data.total").value(0));
    }

    @ParameterizedTest
    @CsvSource({"21, EVENT", "19, QUESTION"})
    void candidateSearchRejectsAdminAndDisabledAccounts(long actorId, String type) throws Exception {
        mockMvcFor(actorId).perform(get("/api/workbench/candidates").param("type", type))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private void addTask(long id, String code, long ownerId, String status, long sourceMessageId) {
        WbTask task = new WbTask();
        task.setId(id);
        task.setCode(code);
        task.setEventId(2L);
        task.setTaskText("核对复测进度");
        task.setOwnerId(ownerId);
        task.setStatus(status);
        task.setDueText("");
        task.setCreatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        task.setUpdatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        store.putTask(task);
        store.putTaskSource(id, sourceMessageId, 0);
    }

    @RestControllerAdvice
    static class TestAdvice {
        @ExceptionHandler(BusinessException.class)
        ResponseEntity<ApiError> business(BusinessException ex, HttpServletRequest request) {
            return ResponseEntity.status(ex.code().httpStatus()).body(new ApiError(ex.code(),
                ex.getMessage(), (String) request.getAttribute("requestId")));
        }

        @ExceptionHandler(MethodArgumentNotValidException.class)
        ResponseEntity<ApiError> validation(HttpServletRequest request) {
            return ResponseEntity.badRequest().body(new ApiError(ErrorCode.VALIDATION_ERROR,
                "参数格式或取值有误", (String) request.getAttribute("requestId")));
        }
    }
}
