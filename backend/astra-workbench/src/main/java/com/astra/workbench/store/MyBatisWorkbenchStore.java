package com.astra.workbench.store;

import com.astra.workbench.store.entity.WbEvent;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbPersonalTodo;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.store.entity.WbQuestionSourceMessage;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.store.entity.WbTaskSourceMessage;
import com.astra.workbench.store.mapper.WbEventEvidenceMapper;
import com.astra.workbench.store.mapper.WbEventMapper;
import com.astra.workbench.store.mapper.WbPersonalTodoMapper;
import com.astra.workbench.store.mapper.WbQuestionReplyMapper;
import com.astra.workbench.store.mapper.WbQuestionSourceMessageMapper;
import com.astra.workbench.store.mapper.WbQuestionThreadMapper;
import com.astra.workbench.store.mapper.WbTaskMapper;
import com.astra.workbench.store.mapper.WbTaskSourceMessageMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class MyBatisWorkbenchStore implements WorkbenchStore {
    private final WbEventMapper eventMapper;
    private final WbEventEvidenceMapper evidenceMapper;
    private final WbQuestionThreadMapper questionMapper;
    private final WbQuestionSourceMessageMapper questionSourceMapper;
    private final WbQuestionReplyMapper questionReplyMapper;
    private final WbTaskMapper taskMapper;
    private final WbTaskSourceMessageMapper taskSourceMapper;
    private final WbPersonalTodoMapper personalTodoMapper;

    public MyBatisWorkbenchStore(WbEventMapper eventMapper, WbEventEvidenceMapper evidenceMapper,
                                 WbQuestionThreadMapper questionMapper,
                                 WbQuestionSourceMessageMapper questionSourceMapper,
                                 WbQuestionReplyMapper questionReplyMapper, WbTaskMapper taskMapper,
                                 WbTaskSourceMessageMapper taskSourceMapper,
                                 WbPersonalTodoMapper personalTodoMapper) {
        this.eventMapper = eventMapper;
        this.evidenceMapper = evidenceMapper;
        this.questionMapper = questionMapper;
        this.questionSourceMapper = questionSourceMapper;
        this.questionReplyMapper = questionReplyMapper;
        this.taskMapper = taskMapper;
        this.taskSourceMapper = taskSourceMapper;
        this.personalTodoMapper = personalTodoMapper;
    }

    @Override
    public List<WbEvent> listEvents() {
        return eventMapper.selectList(new LambdaQueryWrapper<WbEvent>().orderByAsc(WbEvent::getId));
    }

    @Override
    public Optional<WbEvent> findEvent(long id) {
        return Optional.ofNullable(eventMapper.selectById(id));
    }

    @Override
    public List<WbEventEvidence> listEvidence() {
        return evidenceMapper.selectList(new LambdaQueryWrapper<WbEventEvidence>()
            .orderByAsc(WbEventEvidence::getEventId).orderByAsc(WbEventEvidence::getSortOrder)
            .orderByAsc(WbEventEvidence::getId));
    }

    @Override
    public List<WbQuestionThread> listQuestions() {
        return questionMapper.selectList(new LambdaQueryWrapper<WbQuestionThread>()
            .orderByDesc(WbQuestionThread::getAskedAt).orderByDesc(WbQuestionThread::getId));
    }

    @Override
    public Optional<WbQuestionThread> findQuestion(long id) {
        return Optional.ofNullable(questionMapper.selectById(id));
    }

    @Override
    public WbQuestionThread insertQuestion(WbQuestionThread question) {
        questionMapper.insert(question);
        return question;
    }

    @Override
    public void updateQuestionCode(long id, String code) {
        questionMapper.update(null, new LambdaUpdateWrapper<WbQuestionThread>()
            .eq(WbQuestionThread::getId, id)
            .set(WbQuestionThread::getCode, code));
    }

    @Override
    public void updateQuestionStatus(long id, String status, LocalDateTime updatedAt) {
        questionMapper.update(null, new LambdaUpdateWrapper<WbQuestionThread>()
            .eq(WbQuestionThread::getId, id)
            .set(WbQuestionThread::getStatus, status)
            .set(WbQuestionThread::getUpdatedAt, updatedAt));
    }

    @Override
    public List<WbQuestionSourceMessage> listQuestionSources() {
        return questionSourceMapper.selectList(new LambdaQueryWrapper<WbQuestionSourceMessage>()
            .orderByAsc(WbQuestionSourceMessage::getQuestionId)
            .orderByAsc(WbQuestionSourceMessage::getSortOrder)
            .orderByAsc(WbQuestionSourceMessage::getId));
    }

    @Override
    public void insertQuestionSources(List<WbQuestionSourceMessage> rows) {
        for (WbQuestionSourceMessage row : rows) {
            questionSourceMapper.insert(row);
        }
    }

    @Override
    public List<WbQuestionReply> listQuestionReplies() {
        return questionReplyMapper.selectList(new LambdaQueryWrapper<WbQuestionReply>()
            .orderByDesc(WbQuestionReply::getCreatedAt).orderByDesc(WbQuestionReply::getId));
    }

    @Override
    public Optional<WbQuestionReply> findQuestionReplyByMessage(long messageId) {
        return Optional.ofNullable(questionReplyMapper.selectOne(new LambdaQueryWrapper<WbQuestionReply>()
            .eq(WbQuestionReply::getMessageId, messageId)));
    }

    @Override
    public Optional<WbQuestionReply> findQuestionReplyByMessageForShare(long messageId) {
        return Optional.ofNullable(questionReplyMapper.selectByMessageIdForShare(messageId));
    }

    @Override
    public void insertQuestionReply(WbQuestionReply reply) {
        questionReplyMapper.insert(reply);
    }

    @Override
    public Optional<WbQuestionThread> findQuestionForShare(long questionId) {
        return Optional.ofNullable(questionMapper.selectByIdForShare(questionId));
    }

    @Override
    public List<WbTask> listTasks() {
        return taskMapper.selectList(new LambdaQueryWrapper<WbTask>().orderByDesc(WbTask::getId));
    }

    @Override
    public Optional<WbTask> findTask(long id) {
        return Optional.ofNullable(taskMapper.selectById(id));
    }

    @Override
    public WbTask insertTask(WbTask task) {
        taskMapper.insert(task);
        return task;
    }

    @Override
    public void updateTaskCode(long id, String code) {
        taskMapper.update(null, new LambdaUpdateWrapper<WbTask>()
            .eq(WbTask::getId, id)
            .set(WbTask::getCode, code));
    }

    @Override
    public List<WbTaskSourceMessage> listTaskSources() {
        return taskSourceMapper.selectList(new LambdaQueryWrapper<WbTaskSourceMessage>()
            .orderByAsc(WbTaskSourceMessage::getTaskId).orderByAsc(WbTaskSourceMessage::getSortOrder)
            .orderByAsc(WbTaskSourceMessage::getId));
    }

    @Override
    public void insertTaskSources(List<WbTaskSourceMessage> rows) {
        for (WbTaskSourceMessage row : rows) {
            taskSourceMapper.insert(row);
        }
    }

    @Override
    public List<WbPersonalTodo> listPersonalTodosByUser(long userId) {
        return personalTodoMapper.selectList(new LambdaQueryWrapper<WbPersonalTodo>()
            .eq(WbPersonalTodo::getUserId, userId).orderByAsc(WbPersonalTodo::getId));
    }

    @Override
    public Optional<WbPersonalTodo> findPersonalTodo(long userId, long taskId) {
        return Optional.ofNullable(personalTodoMapper.selectOne(new LambdaQueryWrapper<WbPersonalTodo>()
            .eq(WbPersonalTodo::getUserId, userId).eq(WbPersonalTodo::getTaskId, taskId)));
    }

    @Override
    public WbPersonalTodo insertPersonalTodo(WbPersonalTodo todo) {
        personalTodoMapper.insert(todo);
        return todo;
    }

    @Override
    public void updatePersonalTodo(long id, String todoText, LocalDate dueDate, LocalDateTime updatedAt) {
        personalTodoMapper.update(null, new LambdaUpdateWrapper<WbPersonalTodo>()
            .eq(WbPersonalTodo::getId, id)
            .set(WbPersonalTodo::getTodoText, todoText)
            .set(WbPersonalTodo::getDueDate, dueDate)
            .set(WbPersonalTodo::getUpdatedAt, updatedAt));
    }

    @Override
    public void deletePersonalTodo(long id) {
        personalTodoMapper.deleteById(id);
    }
}
