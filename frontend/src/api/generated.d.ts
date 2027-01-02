export interface paths {
    "/api/auth/login": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * 账号密码登录
         * @description 密码校验通过且确认账号停用时返回 401 AUTH_ACCOUNT_DISABLED。 账号不存在或密码错误统一返回 401 UNAUTHORIZED。
         */
        post: operations["login"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/auth/me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 获取当前登录用户信息
         * @description 令牌有效且确认账号停用时返回 401 AUTH_ACCOUNT_DISABLED。 缺少或无效令牌返回 401 UNAUTHORIZED，过期令牌返回 401 TOKEN_EXPIRED。
         */
        get: operations["getCurrentUser"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/auth/logout": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** 退出登录（客户端清除令牌；服务端记录审计） */
        post: operations["logout"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/directory/departments": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 部门列表（含成员数） */
        get: operations["listDepartments"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/directory/users": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 人员列表/搜索 */
        get: operations["listDirectoryUsers"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/directory/users/{userId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 人员资料卡 */
        get: operations["getUserProfile"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/directory/groups": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 当前用户可读群聊列表 */
        get: operations["listGroups"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/conversations": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 我的会话列表（含筛选/搜索；会话候选按名称或编号查找） */
        get: operations["listConversations"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/conversations/direct": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** 获取或创建与指定用户的单聊 */
        post: operations["openDirectConversation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/conversations/{conversationId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 会话信息（成员、可见消息数） */
        get: operations["getConversation"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/conversations/{conversationId}/messages": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 会话消息（游标分页） */
        get: operations["listMessages"];
        put?: never;
        /**
         * 发送消息（普通聊天；支持引用、@；幂等）
         * @description core 的普通聊天消息接口，不接收 questionId、不访问工作台问题表、不改变问题状态。 若要发送绑定问题单的答复并推进问题状态为 REPLIED，请调用 POST /api/workbench/replies （由 workbench 编排 core 发消息 + 写入问题答复 + 更新问题状态）。
         */
        post: operations["sendMessage"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/messages/candidates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 按消息编号或正文搜索可见消息，可限定所属会话
         * @description 未提供关键词时按发送时间及 ID 倒序列出最近可见消息。权限过滤先于计数、摘要和分页。
         */
        get: operations["listMessageCandidates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/messages/{messageId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 获取可见消息及其上下文（来源消息查看） */
        get: operations["getMessageContext"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/chat/stream": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 聊天事件 SSE 推送（message.created 等）
         * @description text/event-stream。事件类型：message.created（payload: {conversationId, messageId, senderId, sentAt}）、 conversation.updated（可选）；心跳为注释帧。客户端重连后可调用 REST 拉取增量兜底； service 使用 REST 发送消息，不通过 SSE 上行。已认证的系统管理员在建立 SSE 流前收到 403。
         */
        get: operations["streamChat"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/conversations/{conversationId}/questions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 会话信息弹层的相关事项
         * @description 先校验会话成员身份，再按可见来源或答复消息关联问题，去重后按问题 id 降序。不得返回不可见问题或其他会话的答复 id。
         */
        get: operations["listConversationQuestions"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/candidates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 按事件编号、标题、进展或问题编号、文本搜索候选
         * @description 问题逐条返回，覆盖事件内的问题；父事件不可见时省略 eventId。
         */
        get: operations["listWorkbenchCandidates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/events/overviews": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 批量读取当前可见的事件概览卡
         * @description 按输入顺序返回可见项。不存在与无权访问均省略；不以旧卡片补齐。所有计数均在权限裁剪后计算。
         */
        get: operations["listEventOverviews"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/events": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 工作台事件列表（分类/搜索/分页） */
        get: operations["listWorkbenchEvents"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/items/{itemType}/{itemId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 工作台事件/独立问题详情 */
        get: operations["getWorkbenchItem"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/replies": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * 工作台回复（真实发送消息；绑定问题即置为已回复；幂等）
         * @description 详情就地答复必须带当前问题 questionId；省略仅保留旧调用兼容。重复提交返回已有消息和实际绑定的问题。相同消息去重命中但问题或其他参数不一致时返回 409，禁止补绑。
         */
        post: operations["replyInWorkbench"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/workbench/tasks/{taskId}/personal-todo": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** 加入/编辑个人待办（仅任务负责人本人且任务未完成） */
        put: operations["upsertPersonalTodo"];
        post?: never;
        /** 取消个人待办 */
        delete: operations["deletePersonalTodo"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/sessions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 我的 Agent 会话历史 */
        get: operations["listAgentSessions"];
        put?: never;
        /** 新建 Agent 会话 */
        post: operations["createAgentSession"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/sessions/{sessionId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 获取 Agent 会话详情（消息历史） */
        get: operations["getAgentSession"];
        put?: never;
        post?: never;
        /** 删除自己的 Agent 会话历史 */
        delete: operations["deleteAgentSession"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/sessions/{sessionId}/runs": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * 创建一次 Agent 运行（异步执行；随后订阅 SSE）
         * @description 同一用户跨窗口、跨会话最多一个运行中或待审批的 Run；冲突返回 409 AGENT_RUN_ACTIVE。
         */
        post: operations["createAgentRun"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/runs/active": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 恢复本人唯一活跃运行，含待审批；没有时 data 为 null */
        get: operations["getActiveAgentRun"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/runs/{runId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 查询运行状态与执行过程（断线重连/回看兜底） */
        get: operations["getAgentRun"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/runs/{runId}/stream": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 订阅 Agent 运行 SSE 流（支持 afterSeq 回放）
         * @description text/event-stream。每个事件格式：id=<seq>、event=<trace_type>、 data=<AgentTraceEvent JSON>。trace_type 包括 run_started、status、text_delta、 text、tool_call、tool_result、approval_required、approval_decided、error、run_finished。 连接断开后前端带 afterSeq=最后连续处理的 seq 重连；已结束的运行重放后关闭。 事件卡仅取成功终态 payload.answerItems 选集，实时、重连与详情按当前权限裁剪。
         */
        get: operations["streamAgentRun"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/runs/{runId}/cancel": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** 取消运行（含审批等待中的运行） */
        post: operations["cancelAgentRun"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/approvals/{approvalId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 仅本人获取未过期的待审批表单；读取时复核权限，响应禁止缓存 */
        get: operations["getPendingApproval"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/approvals/{approvalId}/confirm": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * 用户确认执行写入 Tool（仅 Run 所属用户；幂等）
         * @description 有请求体时按持久化工具类型校验完整最终参数。无请求体仅确认完整原提案。校验失败保持待审批，不延长有效期；不同参数重复提交返回 409。
         */
        post: operations["confirmApproval"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/agent/approvals/{approvalId}/reject": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** 用户取消写入 Tool 执行（不写业务数据；幂等） */
        post: operations["rejectApproval"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/users": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * 账号列表与统计（仅系统管理员）
         * @description 部门、角色、状态及关键词取交集后分页。total 为命中数，stats 和 departmentOptions 均不受筛选或分页影响。
         */
        get: operations["listAdminUsers"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/users/{userId}/status": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** 启用/停用账号 */
        patch: operations["changeAccountStatus"];
        trace?: never;
    };
    "/api/admin/users/{userId}/role": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** 修改账号角色（不能移除最后一个系统管理员） */
        patch: operations["changeAccountRole"];
        trace?: never;
    };
    "/api/admin/skills": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Skill 列表 */
        get: operations["listSkills"];
        put?: never;
        /** 新建 Skill */
        post: operations["createSkill"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/skills/{skillId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** 编辑 Skill */
        put: operations["updateSkill"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/skills/{skillId}/enabled": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** 启用/停用 Skill */
        patch: operations["toggleSkill"];
        trace?: never;
    };
    "/api/admin/model-config": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 获取模型配置（API Key 脱敏） */
        get: operations["getModelConfig"];
        /** 更新模型配置（apiKey 省略表示不修改） */
        put: operations["updateModelConfig"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/model-config/test": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** 测试模型连通性（可传临时参数，不返回 Key） */
        post: operations["testModelConfig"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/admin/audit-logs": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** 审计日志列表（只读，筛选/分页） */
        get: operations["listAuditLogs"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        /** @enum {string} */
        ErrorCode: "BAD_REQUEST" | "VALIDATION_ERROR" | "UNAUTHORIZED" | "TOKEN_EXPIRED" | "AUTH_ACCOUNT_DISABLED" | "FORBIDDEN" | "NOT_FOUND" | "CONFLICT" | "APPROVAL_ALREADY_DECIDED" | "AGENT_RUN_ACTIVE" | "RATE_LIMITED" | "AGENT_BUSY" | "INTERNAL_ERROR" | "LLM_UPSTREAM_ERROR";
        /** @enum {string} */
        AuditAction: "AUTH_LOGIN" | "AUTH_LOGIN_FAILED" | "AUTH_LOGOUT" | "ACCESS_DENIED" | "ACCOUNT_ENABLED" | "ACCOUNT_DISABLED" | "ACCOUNT_ROLE_CHANGED" | "DIRECT_CREATED" | "MESSAGE_SENT" | "WORKBENCH_REPLY_SENT" | "QUESTION_CREATED" | "QUESTION_REPLIED" | "QUESTION_RESOLVED" | "TASK_CREATED" | "PERSONAL_TODO_UPSERTED" | "PERSONAL_TODO_DELETED" | "SKILL_CREATED" | "SKILL_UPDATED" | "SKILL_TOGGLED" | "MODEL_CONFIG_UPDATED" | "MODEL_CONFIG_TESTED" | "AGENT_SESSION_CREATED" | "AGENT_SESSION_DELETED" | "AGENT_RUN_STARTED" | "AGENT_RUN_FINISHED" | "AGENT_RUN_CANCELLED" | "AGENT_TOOL_APPROVED" | "AGENT_TOOL_REJECTED" | "AGENT_TOOL_EXECUTED" | "DATA_IMPORT";
        /** @enum {string|null} */
        AuditTarget: "USER" | "CONVERSATION" | "MESSAGE" | "EVENT" | "QUESTION" | "TASK" | "PERSONAL_TODO" | "SKILL" | "MODEL_CONFIG" | "AGENT_SESSION" | "AGENT_RUN" | "AGENT_TOOL_CALL" | null;
        ApiResponseBase: {
            /** @enum {string} */
            code: "OK";
            /** @example 成功 */
            message: string;
            /** @example req_01J... */
            requestId: string;
        };
        EmptyResponse: components["schemas"]["ApiResponseBase"] & {
            /** @enum {object|null} */
            data: never | null;
        };
        ApiError: {
            code: components["schemas"]["ErrorCode"];
            /** @example 无权限执行该操作 */
            message: string;
            requestId: string;
            details?: {
                [key: string]: unknown;
            }[];
        };
        /** @enum {string} */
        Role: "FRONTLINE" | "OPS" | "MANAGER" | "ADMIN";
        /** @enum {string} */
        AccountStatus: "ACTIVE" | "DISABLED";
        /** @enum {string} */
        ConversationType: "DIRECT" | "GROUP";
        /** @enum {string} */
        QuestionStatus: "UNCLAIMED" | "OPEN" | "REPLIED" | "CONFIRMED" | "RESOLVED" | "REOPENED" | "PARTIAL";
        /** @enum {string} */
        TaskStatus: "UNCONFIRMED" | "ASSIGNED" | "COMPLETED";
        /** @enum {string} */
        EvidenceUseType: "NORMAL" | "CONTEXT_ONLY";
        /** @enum {string} */
        AgentRunStatus: "RUNNING" | "WAITING_APPROVAL" | "SUCCEEDED" | "FAILED" | "CANCELLED" | "TIMEOUT";
        /** @enum {string} */
        ToolCallStatus: "PROPOSED" | "PENDING_APPROVAL" | "APPROVED" | "REJECTED" | "EXECUTING" | "SUCCEEDED" | "FAILED" | "CANCELLED";
        /** @enum {string} */
        ApprovalDecision: "APPROVED" | "REJECTED";
        /** @enum {string} */
        MessageRole: "USER" | "ASSISTANT";
        /** @enum {string} */
        AgentContextRefType: "EVENT" | "QUESTION" | "CONVERSATION" | "MESSAGE";
        /** @enum {string} */
        ToolName: "query_workbench" | "analyze_event" | "summarize_conversation" | "draft_reply" | "create_question" | "create_task";
        LoginRequest: {
            account: string;
            /** Format: password */
            password: string;
        };
        LoginResult: {
            token: string;
            /** Format: date-time */
            expiresAt: string;
            user: components["schemas"]["UserProfile"];
        };
        UserBrief: {
            /** Format: int64 */
            id: number;
            name: string;
        };
        UserSummary: {
            /** Format: int64 */
            id: number;
            account: string;
            name: string;
            /** Format: int64 */
            departmentId: number;
            departmentName: string;
            position: string;
            role: components["schemas"]["Role"];
            status: components["schemas"]["AccountStatus"];
            /** Format: int64 */
            leaderId?: number | null;
            leaderName?: string | null;
        };
        UserProfile: components["schemas"]["UserSummary"] & {
            /** @description 当前用户和目标用户共同可见的群聊，无交集或管理员返回空数组 */
            sharedGroups: components["schemas"]["GroupRef"][];
        };
        Department: {
            /** Format: int64 */
            id: number;
            name: string;
            sortOrder: number;
            memberCount: number;
        };
        GroupRef: {
            /** Format: int64 */
            id: number;
            code: string;
            name: string;
            memberCount?: number;
        };
        UserPage: {
            items: components["schemas"]["UserSummary"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        MessageBrief: {
            /** Format: int64 */
            id: number;
            code: string;
            /** Format: int64 */
            senderId: number;
            senderName: string;
            contentPreview: string;
            /** Format: date-time */
            sentAt: string;
        };
        /** @description P0 不提供未读计数，空会话 lastMessage 为 null */
        ConversationSummary: {
            /** Format: int64 */
            id: number;
            code: string;
            type: components["schemas"]["ConversationType"];
            name: string;
            memberCount: number;
            lastMessage: components["schemas"]["MessageBrief"] | (never | null);
            /** @description 当前用户在该会话近 30 条可见消息内是否被 @ */
            hasMention: boolean;
            /** @description Iter 3 返回当前用户是否可向本会话发送；缺省不得推定可写，发送时仍须复核 */
            canSend?: boolean;
        };
        ConversationDetail: {
            /** Format: int64 */
            id: number;
            code: string;
            type: components["schemas"]["ConversationType"];
            name: string;
            members: components["schemas"]["UserSummary"][];
            visibleMessageCount: number;
            /** @description Iter 3 返回当前可写性，供默认回复目标及切换提示使用 */
            canSend?: boolean;
        };
        ConversationPage: {
            items: components["schemas"]["ConversationSummary"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        DirectConversationRequest: {
            /**
             * Format: int64
             * @description 对方用户 id（不能是自己/停用账号）
             */
            userId: number;
        };
        Message: {
            /** Format: int64 */
            id: number;
            code: string;
            /** Format: int64 */
            conversationId: number;
            /** Format: int64 */
            senderId: number;
            senderName: string;
            senderPosition?: string;
            content: string;
            /** Format: date-time */
            sentAt: string;
            replyTo?: {
                /** Format: int64 */
                messageId?: number;
                senderName?: string;
                contentPreview?: string;
            } | null;
            mentions?: components["schemas"]["UserBrief"][];
        };
        MessagePage: {
            items: components["schemas"]["Message"][];
            /** @description afterId 模式表示还有更新消息，其余模式表示还有更早消息 */
            hasMore: boolean;
            /**
             * Format: int64
             * @description 增量页末条 id，空页为 null
             */
            nextAfterId?: number | null;
            /** Format: int64 */
            nextBeforeId?: number | null;
        };
        MessageContext: {
            conversation: components["schemas"]["ConversationSummary"];
            anchor: components["schemas"]["Message"];
            before: components["schemas"]["Message"][];
            after: components["schemas"]["Message"][];
        };
        /** @description 普通聊天消息请求；不包含 questionId。绑定问题的答复请使用 POST /api/workbench/replies。 */
        SendMessageRequest: {
            content: string;
            /** Format: int64 */
            replyToMessageId?: number | null;
            mentionedUserIds?: number[];
        };
        SendMessageResult: {
            /** @description 本次复用已有消息 */
            deduplicated: boolean;
            message: components["schemas"]["Message"];
        };
        ConversationQuestionPage: {
            items: (components["schemas"]["QuestionRef"] & {
                replyMessageIds: number[];
            })[];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        /** @description 独立问题或父事件不可见时 eventId 为 null */
        QuestionRef: {
            /** Format: int64 */
            id: number;
            code: string;
            title: string;
            status: components["schemas"]["QuestionStatus"];
            /** Format: int64 */
            eventId: number | null;
        };
        CandidateResponse: components["schemas"]["ApiResponseBase"] & {
            data: {
                page: number;
                pageSize: number;
                /** Format: int64 */
                total: number;
                items: {
                    /** @enum {string} */
                    type: "EVENT" | "QUESTION" | "MESSAGE";
                    /** Format: int64 */
                    id: number;
                    code: string;
                    label: string;
                    /** Format: int64 */
                    eventId?: number;
                    /** Format: int64 */
                    conversationId?: number;
                    conversationName?: string;
                    senderName?: string;
                    /** Format: date-time */
                    sentAt?: string;
                }[];
            };
        };
        EventOverview: {
            /** Format: int64 */
            eventId: number;
            code: string;
            title: string;
            /** @description 可见主来源会话，无法确定则省略 */
            conversationName?: string;
            ownerName: string;
            progressSummary: string;
            nextStep: string;
            /** Format: date-time */
            updatedAt: string;
            questionCount: number;
            replyCount: number;
            taskCount: number;
            completedTaskCount: number;
            /** @description 当前本人待回应的问题，顺序与详情一致 */
            awaitingReply: {
                /** Format: int64 */
                id: number;
                title: string;
            }[];
        };
        /** @enum {string} */
        WorkbenchItemType: "event" | "question";
        /** @description 可见性、q 及 quickFilter 过滤后、分类和分页前按列表行计数。all = mine + other，pending 是全部匹配行中 pending=true 的行数。 */
        WorkbenchCounts: {
            mine: number;
            other: number;
            all: number;
            pending: number;
        };
        WorkbenchEventSummary: {
            itemType: components["schemas"]["WorkbenchItemType"];
            /** Format: int64 */
            itemId: number;
            code: string;
            title: string;
            pending: boolean;
            /**
             * @example [
             *       "等我答",
             *       "我要做"
             *     ]
             */
            pendingTags: string[];
            progressSummary: string;
            nextStep: string;
            ownerName: string;
            /** Format: date-time */
            evidenceTime: string | null;
            /** @description 与我相关（问题提问/处理人=我或任务负责人=我） */
            related: boolean;
            /** @description awaitingReply 时必返全部匹配且可见的问题 ID，按详情顺序；独立问题返回自身 ID */
            matchedQuestionIds?: number[];
            /** @description myTasks 时必返全部匹配且可见的未完成任务 ID，按详情顺序 */
            matchedTaskIds?: number[];
        };
        WorkbenchEventPage: {
            counts: components["schemas"]["WorkbenchCounts"];
            items: components["schemas"]["WorkbenchEventSummary"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        EventEvidence: {
            /** Format: int64 */
            id: number;
            /** Format: int64 */
            messageId: number;
            messageCode: string;
            conversationName: string;
            /** Format: int64 */
            conversationId: number;
            /** Format: int64 */
            senderId: number;
            senderName: string;
            /** Format: date-time */
            sentAt: string;
            summary: string;
            stage: string;
            kind: string;
            useType: components["schemas"]["EvidenceUseType"];
        };
        QuestionReply: {
            /** Format: int64 */
            id: number;
            /** Format: int64 */
            messageId: number;
            repliedBy: components["schemas"]["UserBrief"];
            content: string;
            /** Format: date-time */
            createdAt: string;
        };
        Question: {
            /** Format: int64 */
            id: number;
            code: string;
            /** Format: int64 */
            eventId: number | null;
            eventCode: string | null;
            title: string;
            questionText: string;
            askedBy: components["schemas"]["UserBrief"];
            /** Format: date-time */
            askedAt: string;
            assignee?: components["schemas"]["UserBrief"] | (never | null);
            status: components["schemas"]["QuestionStatus"];
            kind: string;
            topic: string;
            sourceMessageIds: number[];
            /** @description 全部可见答复，按 createdAt、id 升序；隐藏答复不返回摘要或计数 */
            replies: components["schemas"]["QuestionReply"][];
            /** Format: date-time */
            resolvedAt?: string | null;
            verifySummary?: string | null;
        };
        PersonalTodo: {
            /** Format: int64 */
            id: number;
            /** Format: int64 */
            userId: number;
            /** Format: int64 */
            taskId: number;
            text: string;
            /** Format: date */
            dueDate?: string | null;
            /** Format: date-time */
            createdAt: string;
            /** Format: date-time */
            updatedAt: string;
        };
        Task: {
            /** Format: int64 */
            id: number;
            code: string;
            /** Format: int64 */
            eventId: number;
            text: string;
            owner?: components["schemas"]["UserBrief"] | (never | null);
            status: components["schemas"]["TaskStatus"];
            dueText: string;
            /** Format: date-time */
            completedAt?: string | null;
            sourceMessageIds: number[];
            /** @description 当前用户对该任务的个人待办 */
            personalTodo?: components["schemas"]["PersonalTodo"] | (never | null);
        };
        /** @description 可见关联消息，不保证为提问原话。来源元数据仅取可见事实，无法取得时省略。 */
        SourceMessageRef: {
            /** Format: int64 */
            id: number;
            code: string;
            /** Format: int64 */
            conversationId: number;
            /** Format: date-time */
            sentAt?: string;
            conversationName?: string;
            senderName?: string;
        };
        WorkbenchProgress: {
            summary: string;
            /** Format: date-time */
            evidenceTime: string | null;
            messageIds: number[];
        };
        /** @description event 返回可见聚合，eventId 等于 itemId。question 仅返回该问题，独立问题或父事件不可见时 eventId/eventCode 为空。此时及其他 question 详情的 tasks 和 evidence 均为空数组，来源见 questions[0].sourceMessageIds。 */
        WorkbenchDetail: {
            itemType: components["schemas"]["WorkbenchItemType"];
            /** Format: int64 */
            itemId: number;
            /** Format: int64 */
            eventId: number | null;
            code: string;
            title: string;
            state?: string;
            /**
             * Format: date-time
             * @description 事件取最近可见更新时间，与 EventOverview 一致。独立问题无值则省略，不返回 null
             */
            updatedAt?: string;
            pendingTags: string[];
            /** @description 进展、问题、答复、任务及证据引用的全部可见消息，按 id 去重，供来源选择与原文定位 */
            sources: components["schemas"]["SourceMessageRef"][];
            progress: components["schemas"]["WorkbenchProgress"];
            nextStep: string;
            ownerName: string;
            related: boolean;
            /** @description 返回全部可见项，按 askedAt 降序，同值按 id 降序 */
            questions: components["schemas"]["Question"][];
            /** @description 返回全部可见项，按 id 降序，同值按 id 降序 */
            tasks: components["schemas"]["Task"][];
            /** @description 返回全部可见项，按 sentAt 降序，同值按 id 降序 */
            evidence: components["schemas"]["EventEvidence"][];
        };
        WorkbenchReplyRequest: {
            /**
             * Format: int64
             * @description 已有可写会话（原群或私聊），不自动建会商群
             */
            targetConversationId: number;
            /** Format: int64 */
            questionId?: number | null;
            content: string;
            /** Format: int64 */
            replyToMessageId?: number | null;
            /** @description 引用证据消息；必须属于目标会话且当前用户可见 */
            citedMessageIds?: number[];
        };
        WorkbenchReplyResult: {
            /** @description 本次复用已有消息 */
            deduplicated: boolean;
            message: components["schemas"]["Message"];
            question?: components["schemas"]["QuestionRef"];
        };
        PersonalTodoUpsertRequest: {
            text: string;
            /** Format: date */
            dueDate?: string | null;
        };
        AgentContextRef: {
            type: components["schemas"]["AgentContextRefType"];
            /** Format: int64 */
            id: number;
        };
        AgentSession: {
            /** Format: int64 */
            id: number;
            title: string;
            contextRefs?: components["schemas"]["AgentContextRef"][];
            /** Format: date-time */
            createdAt: string;
            /** Format: date-time */
            updatedAt: string;
        };
        AgentMessage: {
            /** Format: int64 */
            id: number;
            /** Format: int64 */
            sessionId: number;
            role: components["schemas"]["MessageRole"];
            content: string;
            /** Format: int64 */
            runId?: number | null;
            contextRefs?: components["schemas"]["AgentContextRef"][];
            /** Format: date-time */
            createdAt: string;
        };
        AgentRunSummary: {
            /** Format: int64 */
            id: number;
            /** Format: int64 */
            sessionId: number;
            status: components["schemas"]["AgentRunStatus"];
            /** Format: int64 */
            skillId?: number | null;
            /** Format: date-time */
            startedAt: string;
            /** Format: date-time */
            endedAt?: string | null;
            errorCode?: string | null;
            errorMessage?: string | null;
        };
        /** @description TASK 必须携带可见父事件 eventId，QUESTION 无可见父事件时省略 eventId */
        ToolReference: {
            /** Format: int64 */
            eventId?: number;
            /** @enum {string} */
            type: "EVENT" | "QUESTION" | "TASK" | "CONVERSATION" | "MESSAGE";
            /** Format: int64 */
            id: number;
            code: string;
        };
        /** @description 参数仅展示脱敏摘要，无审批时 approvalId/expiresAt 为 null。仅 PENDING_APPROVAL 且未过期可操作。 */
        AgentToolCall: {
            /** Format: int64 */
            id: number;
            toolName: components["schemas"]["ToolName"];
            status: components["schemas"]["ToolCallStatus"];
            readOnly: boolean;
            argumentsSummary: string;
            resultSummary: string;
            /** @description 已批准时提供修改过的字段名，argumentsSummary 展示最终脱敏摘要 */
            changedFields?: string[];
            /** Format: int64 */
            approvalId: number | null;
            /** Format: date-time */
            expiresAt: string | null;
            /** Format: date-time */
            startedAt: string | null;
            /** Format: date-time */
            endedAt: string | null;
        };
        MessageCreatedPayload: {
            /** Format: int64 */
            conversationId: number;
            /** Format: int64 */
            messageId: number;
            /** Format: int64 */
            senderId: number;
            /** Format: date-time */
            sentAt: string;
        };
        MessageCreatedEvent: {
            /** @enum {string} */
            type: "message.created";
            payload: components["schemas"]["MessageCreatedPayload"];
        };
        ConversationUpdatedPayload: {
            /** Format: int64 */
            conversationId: number;
            /** Format: date-time */
            lastMessageAt: string;
        };
        ConversationUpdatedEvent: {
            /** @enum {string} */
            type: "conversation.updated";
            payload: components["schemas"]["ConversationUpdatedPayload"];
        };
        ChatEvent: components["schemas"]["MessageCreatedEvent"] | components["schemas"]["ConversationUpdatedEvent"];
        RunStartedPayload: {
            /** Format: int64 */
            runId: number;
            /** Format: int64 */
            sessionId: number;
        };
        RunStartedEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "run_started";
            payload: components["schemas"]["RunStartedPayload"];
        };
        StatusPayload: {
            status: string;
            message?: string;
            progress?: components["schemas"]["SummaryProgress"];
        };
        SummaryProgress: {
            /** Format: int64 */
            toolCallId: number;
            /** @enum {string} */
            phase: "READ" | "MAP" | "REDUCE" | "FINAL";
            readCount: number;
            /** @description 全文已成功分批处理的去重消息数 */
            processedCount: number;
            /** @description 已知准确总数后提供 */
            totalCount?: number;
            completedBatches?: number;
            totalBatches?: number;
        };
        StatusEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "status";
            payload: components["schemas"]["StatusPayload"];
        };
        TextDeltaPayload: {
            delta: string;
        };
        TextDeltaEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "text_delta";
            payload: components["schemas"]["TextDeltaPayload"];
        };
        TextPayload: {
            text: string;
            /** Format: int64 */
            messageId?: number;
        };
        TextEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "text";
            payload: components["schemas"]["TextPayload"];
        };
        ToolCallPayload: {
            /** Format: int64 */
            toolCallId: number;
            toolName: components["schemas"]["ToolName"];
            readOnly: boolean;
            argumentsSummary: string;
        };
        ToolCallEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "tool_call";
            payload: components["schemas"]["ToolCallPayload"];
        };
        ToolResultPayload: {
            /** Format: int64 */
            toolCallId: number;
            toolName: components["schemas"]["ToolName"];
            status: components["schemas"]["ToolCallStatus"];
            resultSummary: string;
            /** @description 工具引用。成功结果可作为本轮候选，不直接决定事件卡集合 */
            refs?: components["schemas"]["ToolReference"][];
            coverage?: components["schemas"]["SummaryCoverage"];
        };
        SummaryCoverage: {
            /** @enum {string} */
            scope: "DATE_RANGE" | "SELECTED" | "ALL";
            /** Format: date-time */
            fromInclusive?: string;
            /** Format: date-time */
            toExclusive?: string;
            /** @enum {string} */
            state: "COMPLETE" | "PARTIAL" | "EMPTY";
            readCount: number;
            processedCount: number;
            /** @description 完整或空范围时必返，未知总量不得猜测 */
            totalCount?: number;
            /** @description 部分覆盖时给出安全原因 */
            reason?: string;
        };
        ToolResultEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "tool_result";
            payload: components["schemas"]["ToolResultPayload"];
        };
        ApprovalRequiredPayload: {
            /** Format: int64 */
            approvalId: number;
            /** Format: int64 */
            toolCallId: number;
            /** @enum {string} */
            toolName: "create_question" | "create_task";
            summary: string;
            /** Format: date-time */
            expiresAt: string;
        };
        ApprovalRequiredEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "approval_required";
            payload: components["schemas"]["ApprovalRequiredPayload"];
        };
        ApprovalDecidedPayload: {
            /** Format: int64 */
            approvalId: number;
            decision: components["schemas"]["ApprovalDecision"];
            toolStatus: components["schemas"]["ToolCallStatus"];
        };
        ApprovalDecidedEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "approval_decided";
            payload: components["schemas"]["ApprovalDecidedPayload"];
        };
        ErrorPayload: {
            code: components["schemas"]["ErrorCode"];
            message: string;
            retryable: boolean;
        };
        ErrorEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "error";
            payload: components["schemas"]["ErrorPayload"];
        };
        AnswerSource: {
            ref: components["schemas"]["ToolReference"];
            /** @description 服务端从授权记录生成的纯文本，如会话、发言人及时间或事件标题。不可用作导航参数。 */
            label: string;
        };
        AnswerItem: {
            /** @description ToolReference 的 EVENT 子集，id 是当前可见事件主键。 */
            event: {
                /** @enum {string} */
                type: "EVENT";
                /** Format: int64 */
                id: number;
                code: string;
            };
            /** @description 支持本事件结论的可见来源，按 type 与 id 首次出现去重。仅依据事件事实时可引用该事件自身。 */
            sources: components["schemas"]["AnswerSource"][];
        };
        RunFinishedPayload: {
            /** @enum {string} */
            status: "SUCCEEDED" | "FAILED" | "CANCELLED" | "TIMEOUT";
            /** Format: int64 */
            messageId?: number;
            errorCode?: components["schemas"]["ErrorCode"];
            /**
             * @description 仅成功的结构化事件回答提供。按最终回答顺序、event.id 唯一。空数组表示经核验无选卡；缺省不得从工具引用推导卡片或断言无匹配。不可为 null。
             * @example [
             *       {
             *         "event": {
             *           "type": "EVENT",
             *           "id": 3,
             *           "code": "YS-1102"
             *         },
             *         "sources": [
             *           {
             *             "ref": {
             *               "type": "MESSAGE",
             *               "id": 803,
             *               "code": "MA-803"
             *             },
             *             "label": "设备保障群 · 许澄 · 14:33"
             *           }
             *         ]
             *       },
             *       {
             *         "event": {
             *           "type": "EVENT",
             *           "id": 6,
             *           "code": "YS-1106"
             *         },
             *         "sources": [
             *           {
             *             "ref": {
             *               "type": "EVENT",
             *               "id": 6,
             *               "code": "YS-1106"
             *             },
             *             "label": "夜班交接记录核对"
             *           }
             *         ]
             *       }
             *     ]
             */
            answerItems?: components["schemas"]["AnswerItem"][];
        };
        RunFinishedEvent: {
            /** Format: int64 */
            runId: number;
            seq: number;
            /** Format: date-time */
            createdAt: string;
            /** @enum {string} */
            type: "run_finished";
            payload: components["schemas"]["RunFinishedPayload"];
        };
        AgentTraceEvent: components["schemas"]["RunStartedEvent"] | components["schemas"]["StatusEvent"] | components["schemas"]["TextDeltaEvent"] | components["schemas"]["TextEvent"] | components["schemas"]["ToolCallEvent"] | components["schemas"]["ToolResultEvent"] | components["schemas"]["ApprovalRequiredEvent"] | components["schemas"]["ApprovalDecidedEvent"] | components["schemas"]["ErrorEvent"] | components["schemas"]["RunFinishedEvent"];
        AgentRunDetail: {
            run: components["schemas"]["AgentRunSummary"];
            traceEvents: components["schemas"]["AgentTraceEvent"][];
            toolCalls: components["schemas"]["AgentToolCall"][];
        };
        AgentSessionDetail: {
            session: components["schemas"]["AgentSession"];
            /**
             * Format: int64
             * @description 还有更早消息时为本页首条 id，否则为 null
             */
            nextBeforeMessageId: number | null;
            /** @description 取最近 50 条，按 id 升序展示 */
            messages: components["schemas"]["AgentMessage"][];
            /** @description 本页消息关联的运行，按 id 升序去重，首页另含活跃运行 */
            runs: components["schemas"]["AgentRunSummary"][];
        };
        AgentSessionPage: {
            items: components["schemas"]["AgentSession"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        CreateAgentSessionRequest: {
            title?: string;
            contextRefs?: components["schemas"]["AgentContextRef"][];
        };
        CreateAgentRunRequest: {
            /** @description 正文中的编号不授予对象访问权 */
            content: string;
            /** @description 省略继承、空数组清除、非空全量替换。新版总是显式传入；按 type 和 id 去重并重新鉴权。 */
            contextRefs?: components["schemas"]["AgentContextRef"][];
            /**
             * Format: int64
             * @description 省略或 null 走通用六工具；指定时仅限该启用 Skill 的白名单
             */
            skillId?: number | null;
        };
        RunCreated: {
            /** Format: int64 */
            runId: number;
            /** Format: int64 */
            userMessageId: number;
            /** Format: int64 */
            sessionId: number;
        };
        ApprovalSources: number[];
        PendingApproval: {
            /** Format: int64 */
            approvalId: number;
            /** Format: int64 */
            toolCallId: number;
            /** @enum {string} */
            toolName: "create_question" | "create_task";
            /** Format: date-time */
            expiresAt: string;
            missingFields: ("title" | "questionText" | "text" | "eventId" | "sourceMessageIds")[];
            /** @description 按工具仅返回已知且有权查看的对应字段；缺失的必填值由本人补齐 */
            proposed: {
                /** Format: int64 */
                eventId?: number | null;
                title?: string;
                questionText?: string;
                /** Format: int64 */
                assigneeId?: number | null;
                text?: string;
                /** Format: int64 */
                ownerId?: number | null;
                /** Format: date */
                dueText?: string | null;
                sourceMessageIds?: components["schemas"]["ApprovalSources"];
            };
        };
        ConfirmApprovalRequest: {
            /** @description 按审批单原工具匹配唯一分支；禁止传递操作类型或执行身份 */
            arguments: components["schemas"]["ApprovedQuestion"] | components["schemas"]["ApprovedTask"];
        };
        ApprovedQuestion: {
            title: string;
            questionText: string;
            /** Format: int64 */
            eventId?: number | null;
            /** Format: int64 */
            assigneeId?: number | null;
            sourceMessageIds: components["schemas"]["ApprovalSources"];
        };
        ApprovedTask: {
            /** Format: int64 */
            eventId: number;
            text: string;
            /** Format: int64 */
            ownerId?: number | null;
            /** Format: date */
            dueText?: string | null;
            sourceMessageIds: components["schemas"]["ApprovalSources"];
        };
        ApprovalResult: {
            /** Format: int64 */
            approvalId: number;
            /** Format: int64 */
            toolCallId: number;
            decision: components["schemas"]["ApprovalDecision"];
            toolStatus: components["schemas"]["ToolCallStatus"];
            /** Format: date-time */
            decidedAt: string;
            /** Format: date-time */
            expiresAt: string;
            message?: string;
            changedFields?: string[];
        };
        RejectApprovalRequest: {
            note?: string;
        };
        Skill: {
            /** Format: int64 */
            id: number;
            name: string;
            description: string;
            promptTemplate: string;
            allowedTools: components["schemas"]["ToolName"][];
            enabled: boolean;
            createdBy?: components["schemas"]["UserBrief"] | (never | null);
            /** Format: date-time */
            createdAt: string;
            /** Format: date-time */
            updatedAt: string;
        };
        SkillUpsertRequest: {
            name: string;
            description?: string;
            promptTemplate: string;
            /** @description 显式空白名单表示不允许调用任何工具；不得回退到通用工具集。 */
            allowedTools: components["schemas"]["ToolName"][];
            enabled: boolean;
        };
        SkillEnabledRequest: {
            enabled: boolean;
        };
        ModelConfigView: {
            /** @example https://api.deepseek.com/v1 */
            baseUrl: string;
            /** @example deepseek-v4-pro */
            model: string;
            /** @example sk-****abcd */
            apiKeyMasked: string;
            hasApiKey: boolean;
            /**
             * Format: double
             * @example 0.3
             */
            temperature: number;
            /** @example 2048 */
            maxTokens: number;
            /** @example 55 */
            timeoutSeconds: number;
            /** Format: date-time */
            updatedAt: string;
            updatedByName?: string | null;
        };
        ModelConfigUpdateRequest: {
            /**
             * Format: uri
             * @example https://api.deepseek.com/v1
             */
            baseUrl: string;
            model: string;
            /**
             * Format: password
             * @description 省略或 null 表示保持原 Key 不变
             */
            apiKey?: string | null;
            /** Format: double */
            temperature: number;
            maxTokens: number;
            timeoutSeconds: number;
        };
        ModelConfigTestRequest: {
            /** Format: uri */
            baseUrl?: string;
            model?: string;
            /**
             * Format: password
             * @description 不传则使用服务端已保存的 Key
             */
            apiKey?: string;
            timeoutSeconds?: number;
        };
        ModelConfigTestResult: {
            success: boolean;
            message: string;
            latencyMs?: number | null;
        };
        AdminUser: components["schemas"]["UserSummary"] & {
            builtin: boolean;
        };
        AdminUserStats: {
            total: number;
            active: number;
            disabled: number;
            /**
             * @example {
             *       "FRONTLINE": 10,
             *       "OPS": 8,
             *       "MANAGER": 2,
             *       "ADMIN": 1
             *     }
             */
            roleCounts: {
                [key: string]: number;
            };
        };
        AdminUserList: {
            stats: components["schemas"]["AdminUserStats"];
            /** @description 新服务端始终返回全部账号（含停用）所属部门，按 id 去重、升序。兼容旧服务端省略；缺省时禁用部门筛选。 */
            departmentOptions?: {
                /** Format: int64 */
                id: number;
                name: string;
            }[];
            items: components["schemas"]["AdminUser"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
        AdminUserStatusRequest: {
            status: components["schemas"]["AccountStatus"];
        };
        AdminUserRoleRequest: {
            role: components["schemas"]["Role"];
        };
        AuditLogItem: {
            /** Format: int64 */
            id: number;
            /** Format: date-time */
            occurredAt: string;
            /** Format: int64 */
            actorId?: number | null;
            actorName?: string | null;
            actionType: components["schemas"]["AuditAction"];
            targetType?: components["schemas"]["AuditTarget"];
            /**
             * Format: int64
             * @description 目标内部主键 id（多态引用，不建外键；无目标时为空）
             */
            targetId?: number | null;
            /** @description 目标业务编号/名称（如 U011、Q-101、MA000001、TASK-001、SK-1、default） */
            targetCode?: string | null;
            summary: string;
            /** @enum {string} */
            result: "SUCCESS" | "FAILED" | "DENIED";
            requestId?: string | null;
            detail?: {
                [key: string]: unknown;
            } | null;
        };
        AuditLogPage: {
            items: components["schemas"]["AuditLogItem"][];
            page: number;
            pageSize: number;
            /** Format: int64 */
            total: number;
        };
    };
    responses: {
        /** @description 参数校验失败 */
        BadRequest: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 认证失败（未登录、凭据或令牌无效、令牌过期、已核实身份的停用账号） */
        Unauthorized: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 无权限（非成员、角色不足、管理员隔离等） */
        Forbidden: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 资源不存在或对当前用户不可见 */
        NotFound: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 业务冲突（重复审批、状态不允许等） */
        Conflict: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 请求过频或并发超限 */
        TooManyRequests: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
        /** @description 服务内部错误 */
        ServerError: {
            headers: {
                [name: string]: unknown;
            };
            content: {
                "application/json": components["schemas"]["ApiError"];
            };
        };
    };
    parameters: {
        /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
        q: string;
        page: number;
        pageSize: number;
        /** @description 客户端可选幂等键；服务端同时按 BR-13 计算去重（发送人+目标会话+引用+正文+时间窗） */
        IdempotencyKey: string;
        userId: number;
        conversationId: number;
        messageId: number;
        taskId: number;
        agentSessionId: number;
        runId: number;
        approvalId: number;
        skillId: number;
    };
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type $defs = Record<string, never>;
export interface operations {
    login: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["LoginRequest"];
            };
        };
        responses: {
            /** @description 登录成功 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["LoginResult"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["ServerError"];
        };
    };
    getCurrentUser: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 当前用户 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["UserProfile"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
        };
    };
    logout: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 已退出 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EmptyResponse"];
                };
            };
            401: components["responses"]["Unauthorized"];
        };
    };
    listDepartments: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 部门列表 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["Department"][];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
        };
    };
    listDirectoryUsers: {
        parameters: {
            query?: {
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                departmentId?: number;
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 人员分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["UserPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    getUserProfile: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                userId: components["parameters"]["userId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 资料 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["UserProfile"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            404: components["responses"]["NotFound"];
        };
    };
    listGroups: {
        parameters: {
            query?: {
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 群聊分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ConversationPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
        };
    };
    listConversations: {
        parameters: {
            query?: {
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                filter?: "all" | "group" | "dm" | "at";
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 会话分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ConversationPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    openDirectConversation: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["DirectConversationRequest"];
            };
        };
        responses: {
            /** @description 单聊会话 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ConversationDetail"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    getConversation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                conversationId: components["parameters"]["conversationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 会话详情 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ConversationDetail"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    listMessages: {
        parameters: {
            query?: {
                /** @description 返回此消息 id 之前（更早）的消息 */
                beforeId?: number;
                /** @description 与 beforeId 互斥，按 id 升序取大于此值的首批消息，按 nextAfterId 续拉 */
                afterId?: number;
                limit?: number;
            };
            header?: never;
            path: {
                conversationId: components["parameters"]["conversationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 消息分页（items 按时间升序） */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["MessagePage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    sendMessage: {
        parameters: {
            query?: never;
            header?: {
                /** @description 客户端可选幂等键；服务端同时按 BR-13 计算去重（发送人+目标会话+引用+正文+时间窗） */
                "X-Idempotency-Key"?: components["parameters"]["IdempotencyKey"];
            };
            path: {
                conversationId: components["parameters"]["conversationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SendMessageRequest"];
            };
        };
        responses: {
            /** @description 发送成功（幂等命中返回已有消息） */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["SendMessageResult"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    listMessageCandidates: {
        parameters: {
            query?: {
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                conversationId?: number;
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 消息候选分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CandidateResponse"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    getMessageContext: {
        parameters: {
            query?: {
                before?: number;
                after?: number;
            };
            header?: never;
            path: {
                messageId: components["parameters"]["messageId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 消息上下文 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["MessageContext"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    streamChat: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description SSE 流 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "text/event-stream": string;
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    listConversationQuestions: {
        parameters: {
            query?: {
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path: {
                conversationId: components["parameters"]["conversationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 可见相关问题 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ConversationQuestionPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    listWorkbenchCandidates: {
        parameters: {
            query: {
                type: "EVENT" | "QUESTION";
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 工作台候选分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CandidateResponse"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    listEventOverviews: {
        parameters: {
            query: {
                eventIds: number[];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 最新事件概览 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["EventOverview"][];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    listWorkbenchEvents: {
        parameters: {
            query?: {
                filter?: "mine" | "other" | "all";
                /** @description 与分类及关键词取交集。待我回复或我的未完成任务；省略则不限制。 */
                quickFilter?: "awaitingReply" | "myTasks";
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 工作台列表分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["WorkbenchEventPage"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    getWorkbenchItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                itemType: components["schemas"]["WorkbenchItemType"];
                itemId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 工作台详情（仅返回当前用户可见证据/问题/任务） */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["WorkbenchDetail"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    replyInWorkbench: {
        parameters: {
            query?: never;
            header?: {
                /** @description 客户端可选幂等键；服务端同时按 BR-13 计算去重（发送人+目标会话+引用+正文+时间窗） */
                "X-Idempotency-Key"?: components["parameters"]["IdempotencyKey"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["WorkbenchReplyRequest"];
            };
        };
        responses: {
            /** @description 答复结果 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["WorkbenchReplyResult"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    upsertPersonalTodo: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                taskId: components["parameters"]["taskId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["PersonalTodoUpsertRequest"];
            };
        };
        responses: {
            /** @description 个人待办 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["PersonalTodo"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    deletePersonalTodo: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                taskId: components["parameters"]["taskId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 已取消 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EmptyResponse"];
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    listAgentSessions: {
        parameters: {
            query?: {
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 会话分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentSessionPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    createAgentSession: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateAgentSessionRequest"];
            };
        };
        responses: {
            /** @description 新会话 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentSession"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    getAgentSession: {
        parameters: {
            query?: {
                /** @description 不含该 id，缺省从最新页开始 */
                beforeMessageId?: number;
            };
            header?: never;
            path: {
                sessionId: components["parameters"]["agentSessionId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 会话详情 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentSessionDetail"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    deleteAgentSession: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                sessionId: components["parameters"]["agentSessionId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 已删除 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EmptyResponse"];
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    createAgentRun: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                sessionId: components["parameters"]["agentSessionId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateAgentRunRequest"];
            };
        };
        responses: {
            /** @description 已创建运行 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["RunCreated"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            429: components["responses"]["TooManyRequests"];
        };
    };
    getActiveAgentRun: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 当前活跃运行及所属会话 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentRunSummary"] | (never | null);
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    getAgentRun: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                runId: components["parameters"]["runId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 运行详情与轨迹事件 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentRunDetail"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    streamAgentRun: {
        parameters: {
            query?: {
                afterSeq?: number;
            };
            header?: never;
            path: {
                runId: components["parameters"]["runId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description SSE 流 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "text/event-stream": string;
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    cancelAgentRun: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                runId: components["parameters"]["runId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 已请求取消/运行状态 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AgentRunSummary"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    getPendingApproval: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                approvalId: components["parameters"]["approvalId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 可编辑提案，缺少的必填参数由用户补齐 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["PendingApproval"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    confirmApproval: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                approvalId: components["parameters"]["approvalId"];
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["ConfirmApprovalRequest"];
            };
        };
        responses: {
            /** @description 审批结果 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ApprovalResult"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    rejectApproval: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                approvalId: components["parameters"]["approvalId"];
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["RejectApprovalRequest"];
            };
        };
        responses: {
            /** @description 审批结果 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ApprovalResult"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    listAdminUsers: {
        parameters: {
            query?: {
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                /** @description 精确匹配账号所属部门；省略表示全部，合法但无匹配返回空页。 */
                departmentId?: number;
                role?: components["schemas"]["Role"];
                status?: components["schemas"]["AccountStatus"];
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 账号列表与统计 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AdminUserList"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    changeAccountStatus: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                userId: components["parameters"]["userId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AdminUserStatusRequest"];
            };
        };
        responses: {
            /** @description 更新后的账号 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AdminUser"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    changeAccountRole: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                userId: components["parameters"]["userId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AdminUserRoleRequest"];
            };
        };
        responses: {
            /** @description 更新后的账号 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AdminUser"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    listSkills: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description Skill 列表 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["Skill"][];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    createSkill: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SkillUpsertRequest"];
            };
        };
        responses: {
            /** @description 新建的 Skill */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["Skill"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            409: components["responses"]["Conflict"];
        };
    };
    updateSkill: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                skillId: components["parameters"]["skillId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SkillUpsertRequest"];
            };
        };
        responses: {
            /** @description 更新后的 Skill */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["Skill"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
        };
    };
    toggleSkill: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                skillId: components["parameters"]["skillId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SkillEnabledRequest"];
            };
        };
        responses: {
            /** @description 更新后的 Skill */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["Skill"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
        };
    };
    getModelConfig: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 模型配置 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ModelConfigView"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    updateModelConfig: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ModelConfigUpdateRequest"];
            };
        };
        responses: {
            /** @description 更新后的模型配置 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ModelConfigView"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    testModelConfig: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["ModelConfigTestRequest"];
            };
        };
        responses: {
            /** @description 测试结果 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["ModelConfigTestResult"];
                    };
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
    listAuditLogs: {
        parameters: {
            query?: {
                from?: string;
                to?: string;
                actorId?: number;
                actionType?: components["schemas"]["AuditAction"];
                /** @description 人员查姓名/部门/岗位/角色/账号，群聊和会话查名称/编号/最近可见消息摘要，工作台查事件编号/标题/进展/问题编号与文本/任务编号与文本/相关人姓名/可见消息编号与摘要，审计查动作/摘要/请求号/目标。 */
                q?: components["parameters"]["q"];
                page?: components["parameters"]["page"];
                pageSize?: components["parameters"]["pageSize"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description 审计日志分页 */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiResponseBase"] & {
                        data: components["schemas"]["AuditLogPage"];
                    };
                };
            };
            401: components["responses"]["Unauthorized"];
            403: components["responses"]["Forbidden"];
        };
    };
}
