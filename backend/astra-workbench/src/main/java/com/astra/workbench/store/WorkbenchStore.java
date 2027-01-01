package com.astra.workbench.store;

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
import java.util.List;
import java.util.Optional;

/** Persistence port for wb_* tables only. No other module tables are read or written through it. */
public interface WorkbenchStore {
    List<WbEvent> listEvents();

    Optional<WbEvent> findEvent(long id);

    List<WbEventEvidence> listEvidence();

    List<WbQuestionThread> listQuestions();

    Optional<WbQuestionThread> findQuestion(long id);

    WbQuestionThread insertQuestion(WbQuestionThread question);

    void updateQuestionCode(long id, String code);

    void updateQuestionStatus(long id, String status, LocalDateTime updatedAt);

    List<WbQuestionSourceMessage> listQuestionSources();

    void insertQuestionSources(List<WbQuestionSourceMessage> rows);

    List<WbQuestionReply> listQuestionReplies();

    Optional<WbQuestionReply> findQuestionReplyByMessage(long messageId);

    /** Current read used only after a deduplicated send, once the winner has released its lock. */
    Optional<WbQuestionReply> findQuestionReplyByMessageForShare(long messageId);

    void insertQuestionReply(WbQuestionReply reply);

    /** Current read for replay status; callers still apply the normal visibility check. */
    Optional<WbQuestionThread> findQuestionForShare(long questionId);

    List<WbTask> listTasks();

    Optional<WbTask> findTask(long id);

    WbTask insertTask(WbTask task);

    void updateTaskCode(long id, String code);

    List<WbTaskSourceMessage> listTaskSources();

    void insertTaskSources(List<WbTaskSourceMessage> rows);

    List<WbPersonalTodo> listPersonalTodosByUser(long userId);

    Optional<WbPersonalTodo> findPersonalTodo(long userId, long taskId);

    WbPersonalTodo insertPersonalTodo(WbPersonalTodo todo);

    void updatePersonalTodo(long id, String todoText, LocalDate dueDate, LocalDateTime updatedAt);

    void deletePersonalTodo(long id);
}
