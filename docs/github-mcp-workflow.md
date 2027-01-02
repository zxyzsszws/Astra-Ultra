# Astra GitHub MCP 与分支协作工作流 v1.0

| 项目 | 内容 |
|---|---|
| 版本 | v1.0 |
| 日期 | 2026-12-28 |
| 适用范围 | 所有通过 GitHub MCP 或本地 Git 参与 Astra 仓库协作的 agent / 开发者 |
| 仓库 | `zxyzsszws/Astra-Ultra`，默认分支 `main` |
| 关联文档 | `AGENTS.md`、`docs/development-constraints.md`、`docs/acceptance-gates.md` |

> 本文件定义「谁可以做什么、怎么通过 GitHub MCP 协作」。技术/编码/测试/验收门禁仍以 `docs/development-constraints.md` 与 `docs/acceptance-gates.md` 为准；两者冲突时先停下更新文档并询问用户。

---

公共契约、验收负责人自有 PR 复核和四线接入步骤见 [并行开发指南](parallel-development.md)。

## 1. 核心原则

1. **`main` 是唯一集成分支，只能通过 PR 合入**；功能模块 agent 不直接修改 `main`，也不修改其他模块的代码。
2. **验收/合并负责人（Maintainer）管理 `main`**：主动处理提交（PR）、评审、合并、关闭/驳回不适合的 PR，评估变更请求，维护 main 的健康与门禁。
3. **越界或新需求通过 Issue 提出变更请求，不先写代码**：功能模块发现必须新增/修改的需求或需要动其他模块时，通过 GitHub MCP 在仓库创建变更请求 Issue；由验收负责人评估：不必要则说明理由并关闭，必要则纳入下一轮迭代（或紧急处理），更新需求/设计/契约后再安排实现。
4. **没有配置 MCP 或鉴权失败时先问用户**：agent 需要操作 GitHub 但当前无 MCP/无权限/401/403 时，先向用户说明需要的配置与最小权限，由用户配置或提供安全的凭据；**禁止把 API Key 写入仓库、文档、Issue/PR、日志或 git remote URL**。
5. **工具不能替代流程与门禁**：MCP 可以建分支、写文件、建 PR/Issue、合并 PR，但必须先满足本文件角色规则和 `docs/acceptance-gates.md` 门禁；不要用 MCP 绕过测试或权限控制。

---

## 2. MCP 配置与 API Key 规则

### 2.1 配置方式（需用户完成）

- MCP Server 地址：`https://api.githubcopilot.com/mcp/`（由用户在 agent/OpenCode 配置中设置，代表本 agent 的 GitHub 身份）。
- 凭据：用户自己的 GitHub **Fine-grained Personal Access Token**，只授权本仓库 `zxyzsszws/Astra-Ultra`。
- **agent 需要 GitHub 操作但当前会话没有 MCP/工具不可用/鉴权失败时**：
  1. 明确告诉用户失败的操作、现象（如 401/403、无 github 工具）；
  2. 请用户在其 MCP 配置中为当前 agent 配置 GitHub MCP 与 token（不要把 token 贴到仓库/PR/Issue/聊天记录里）；
  3. 用户配置完成后再重试；未配置前不得改用其他绕过方式写入仓库（只读分析可以继续）。

### 2.2 最小权限建议

| 角色 | 需要权限 | 说明 |
|---|---|---|
| 功能模块 agent（core/workbench/agent/frontend） | Contents: Read and write；Pull requests: Read and write；Issues: Read and write；（建议）Actions: Read | 只能在自己的分支写代码、开/更新 PR、提变更请求 Issue、看 CI 结果 |
| 验收/合并负责人（Maintainer） | Contents: Read and write；Pull requests: Read and write（含评审/合并）；Issues: Read and write；Actions: Read and write | 评审/合并 PR、关闭/驳回 PR、评估并关闭 Issue、管理标签/里程碑、查看/触发/重跑工作流、处理 main 合并冲突 |
| 只读分析/文档助手 | Contents: Read（写文档则需 Read/write）；Issues: Read and write；Pull requests: Read | 按实际任务最小化授权 |

- 推送 `.github/workflows/` 变更时还需要 Workflows 写权限。修改分支保护需要 Administration 写权限，日常模块开发无需该权限。
- **禁止**把 token 写入 `.env` 提交、`AGENTS.md`、`docs/`、Issue/PR 正文、提交信息或命令输出；不要在对话中复述完整 token。
- 本地 `git` 若配置 GitHub remote，不要把 token 写进 URL；用凭据管理器或 SSH。本仓库已有 `github` remote 指向 `Astra-Ultra`；另有 `origin`（非 GitHub 镜像），除非用户明确指定，不要推到 `origin`。

### 2.3 接入自检（agent 执行写操作前）

若 Github MCP 工具可用，建议先做以下只读/低风险检查：

1. `get_me`：确认登录身份正确（例如 `zxyzsszws`）。
2. `list_branches` / `list_commits` / `get_file_contents`：确认能读到 `Astra-Ultra` 的 `main` 与当前最新提交。
3. 需要验证写权限时：使用临时分支（如 `chore/mcp-verify-YYYYMMDD`）做小文件 + 草稿 PR，验证后关闭 PR/清理分支；不要用 `main` 做写权限测试，也不要把临时文件合并到 main。
4. Actions：若当前 MCP 工具集未暴露 Actions 工具或仓库尚无 workflow，需明确告知用户「Actions 权限暂无法通过当前 MCP 验证」，可后续在配置好 Actions 工具或存在 workflow 后用 CI 日志/触发结果验证；不要伪造 CI 结果。

### 2.4 分支保护

- `main` 只允许通过 PR 合并，人工批准数为 0，不要求代码所有者或最后推送之外的账号批准。禁止直接推送、强推和删除，管理员同样受保护规则约束。
- 合并前同步最新 `main`，确保 `backend`、`frontend`、`compose` 全部通过，所有讨论已解决。按 [验收门禁 §6.2](acceptance-gates.md) 核对阻断项。
- 单一共享 token 无法从 GitHub 层面区分模块；模块分支隔离目前由“文档规则 + PR 审查 + main 分支保护”保证。后续如需硬限制，可为每个模块配置独立 GitHub 账号/token 或使用仓库 ruleset/CI 路径检查。

### 2.5 已创建的模块开发分支与当前账号配置（2026-12-28 确认）

**长期模块分支**（已完成创建；开始任务前同步最新 `main`）：

| 负责角色/模块 | 唯一开发分支 | 说明 |
|---|---|---|
| 前端 | `dev/frontend` | 前端 agent 只在此分支开发/提交 |
| 后端基础聊天/账号/审计（astra-core） | `dev/core` | core agent 只在此分支开发/提交 |
| 后端工作台（astra-workbench） | `dev/workbench` | workbench agent 只在此分支开发/提交 |
| 后端 Agent（astra-agent） | `dev/agent` | agent agent 只在此分支开发/提交 |
| 验收/合并负责人 | 管理 `main`（合并 PR） | 自己产生的 `astra-app`/CI/文档等非合并改动使用 `chore/acceptance-<简述>` 分支并走 PR；用户明确要求时可直接维护 main |

- 功能模块 agent **只能**在当前负责模块对应的 `dev/<module>` 分支开发、提交、推送；禁止直接写 `main` 或其他 `dev/*` 分支；完成后从 `dev/<module>` 向 `main` 提 PR/合并请求；**模块 agent 不得自行合并 PR**。
- **允许经同意的短期任务分支** `feat/<module>-<简述>` / `fix/<module>-<简述>`：必须从本人 `dev/<module>` 切出，只能由本人合回 `dev/<module>`（不得直接向 `main` 或其他分支提 PR）；最终仍以 `dev/<module> → main` PR 交付。
- 模块分支是长期分支：每次开始新任务前先同步最新 `main` 到 `dev/<module>`（推荐 merge `main` 避免强制推送；如确需 rebase 只能对本人负责的模块分支操作并避免覆盖他人提交）；验收合并 PR 后模块 owner 再同步 main。
- 当前**暂无模块负责人独立 GitHub 账号映射**，统一使用共享账号 `zxyzsszws` 操作 MCP：
  - 因此 `assignees`/`@用户名` 暂时不能把任务自动路由到不同模块的人/agent；**不依赖 @ 自动唤醒本地 agent**；
  - 任务分派先使用 Issue 模板 + 标题/标签（`iteration-task`、`iteration:n`、`module:<module>`、`priority:*`）；验收负责人创建后需在交付说明/评论中告知用户，由用户转发给对应模块 agent，或模块 agent 每轮开始主动查询带自己 `module:*` 标签的未关闭 Issue；
  - 后续有独立 GitHub 账号后再用 `assignees`/`@handle` 精准通知。
- **不考虑使用 GitHub Copilot coding agent**：不调用 `assign_copilot_to_issue`/`create_pull_request_with_copilot` 等 Copilot 代理能力；任务由用户/模块 agent 按上述流程领取。

---

## 3. 角色与职责

| 角色 | 可以做 | 不可以做 |
|---|---|---|
| **用户（Owner）** | 配置 MCP/API Key；决定需求与优先级；最终裁决争议；管理仓库权限/分支保护；授权例外 | — |
| **验收/合并负责人（Maintainer / acceptance）** | 主动检查 open PR/Issue/迭代任务；评审代码与证据；运行/核对 CI 与门禁；合并/关闭 PR；解决合并冲突（必要时与作者协作）；评估变更请求并关闭/排期；创建/更新第 N 轮迭代任务 Issue 并通知用户/模块负责人；管理 main、标签/里程碑、发布与分支清理 | 直接写入功能代码到 main；忽略门禁/测试强推；替功能模块实现越界大功能（如确需紧急修复应走 PR 并记录） |
| **功能模块 agent**（core/workbench/agent/frontend） | 只在自己模块的 `dev/<module>` 分支内按需求开发/提交；从 `dev/<module>` 提 PR 到 main；提变更请求 Issue；响应评审意见；补测试/文档 | 直接改 main 或其他模块分支；改其他模块/原型文件；未确认模块就开始开发；未获批准就实现越界/新需求；合并自己的 PR；把密钥写入仓库 |
| **CI / Actions** | 自动构建、测试、检查；作为合并证据 | 被绕过或被伪造结果 |

> 角色确认仍遵守 `AGENTS.md` §0：不清楚自己负责哪个模块时禁止先开发，先向用户询问。

---

## 4. 标准协作流程

### 4.1 功能模块提交变更（正常流程）

1. **确认角色/模块与范围**（AGENTS §0）：只处理自己负责模块内的已批准任务/需求编号；确认对应的 `dev/<module>` 分支（见 §2.5）。
2. **切到自己的模块分支并同步**：`dev/frontend` / `dev/core` / `dev/workbench` / `dev/agent`；开始任务前先将最新 `main` 合并进自己的 `dev/<module>`（解决冲突后再开发）。**禁止在任何其他分支（尤其 `main`）上写代码或提交**；如分支不存在/自己无法判断模块，先问用户或验收负责人。
   - 默认直接在 `dev/<module>` 上提交；如任务较大，经验收负责人同意可从自己的 `dev/<module>` 切出短期分支（`feat/<module>-<简述>` 或 `fix/<module>-<简述>`），完成后只能合回 `dev/<module>`（不直接向 `main` 提 PR），最终由 `dev/<module> → main` PR 交付。
3. 修改范围仅限负责模块 + 必要文档；遵守 `development-constraints.md`；同步更新契约/迁移/设计文档。
4. 本地/CI 运行门禁检查（后端 `mvn -B verify`、前端 `lint/typecheck/test:unit/build`、相关 E2E/契约等），记录真实结果。
5. 将提交推送到 `github` remote 的 `dev/<module>` 分支（或通过 GitHub MCP 写该分支文件）；创建/更新 **PR：`dev/<module>` → `main`**：
   - 先检查 PR 模板（`.github/PULL_REQUEST_TEMPLATE.md`，本仓库已提供）；
   - 标题清晰，正文按模板填写：摘要、关联 `FR/BR/UC`/Issue、来源分支 `dev/<module>`、变更内容/模块、测试与证据、文档/契约/迁移、风险/回滚、截图（前端）；
   - WIP 可先建 Draft PR；完成后标记 ready 并告知验收负责人/用户。
6. 响应评审：在 `dev/<module>` 继续修改/补测试/更新文档（PR 会自动更新）；不自行合并；PR 合并由验收负责人执行。
7. 验收负责人合并到 `main` 后，模块 owner 把最新 `main` 同步回 `dev/<module>`，再开始下一个任务。

### 4.2 越界/新需求变更请求（Change Request，必须遵守）

任何功能模块遇到以下情况，**不要直接改代码/先斩后奏**，先按本流程提请求：

- 需要修改其他模块或公共模块（`astra-common`/`astra-app`）的代码/接口/表；
- 发现当前需求之外的新功能、需求缺口或交互变更；
- 需要变更 `docs/openapi.yaml`、数据库表/迁移、设计 token/页面规范且超出本次任务范围；
- 现有验收/约束导致任务无法完成，需要例外。

流程：

1. 功能模块 agent 先**只读检索**是否已有相同/相似 open Issue（`list_issues`/`search_issues`），避免重复。
2. 通过 GitHub MCP `issue_write(method=create)` 创建 Issue（或由用户手动创建），标题以 `[CR]` 开头、加标签 `change-request`（如仓库尚未创建标签，标题前缀仍需保留并告知验收负责人/用户）：
   - 内容按 `.github/ISSUE_TEMPLATE/change_request.md` 模板；
   - 只描述问题、必要性、影响与建议，不附带未经批准的越界代码；不发 PR。
3. 验收/合并负责人收到/主动检查到 `[CR]` Issue 后评估（见 §4.4）：
   - **不必要/不成立**：评论说明理由 → 关闭 Issue（`state_reason=not_planned`）；不进入迭代。
   - **必要但下一轮**：保留 open，标记 `next-iteration`/里程碑，纳入迭代计划，并按下文 §4.5 创建第 N 轮迭代任务 Issue；功能模块在未获排期前不得实现。
   - **必要且紧急/当前迭代**：先更新需求/领域/接口/数据库/UI 设计文档与契约（评审通过），再按 §4.5 拆成当前轮迭代任务 Issue 给对应模块；之后模块 agent 在 `dev/<module>` 正常 PR 流程实现；PR 描述引用该 Issue（`Closes #N` 或 `Refs #N`）。
   - **重复/信息不足**：补充或作为重复关闭，并说明关联 Issue。
4. 功能模块在获得接受排期并完成文档/契约更新前，不得开始实现该变更；不得通过直接发 PR 绕过变更请求流程。

### 4.3 验收/合并负责人的主动回合（每次被调用/每轮开始时）

验收/合并负责人不是被动等通知，在有 GitHub MCP/工具时应主动执行：

1. **盘点**：获取 open PR 列表（确认是否来自 `dev/frontend|core|workbench|agent`）、open/closed Issue（含 `[CR]`、`[ITER n]` 迭代任务）、分支与（如工具可用）workflow/check 状态；确认是否有新提交、冲突、失败。
2. **核对每个 PR 的门禁**：
   - 角色/模块归属是否正确（来源分支必须是 `dev/<module>`；验收负责人自身非合并改动允许 `chore/acceptance-*`；短期 `feat/fix/<module>-*` 必须先合回 `dev/<module>`，不得直接向 `main` 提 PR；是否只改自己模块；是否碰了 `prototype/`、密钥或未批准文件；是否误从 `main`/其他分支提交）；
   - 范围是否符合需求/变更请求与当前迭代；关联 `FR/BR/UC`、Issue 是否齐全；
   - 是否遵守 `docs/development-constraints.md`（模块依赖、无跨模块 Mapper、无未批准依赖、API 契约/迁移/设计文档是否同步）；
   - 测试/门禁证据是否真实、足够（必要时查看 code/PR 文件或让作者补；不要只看描述）；
   - 对用户可见变更核验[原型一致性门禁](acceptance-gates.md#visual-gate)：逐状态查批准记录、同尺寸对照和实页交互；在 PR 分别记录视觉、功能结论。缺稿、待复核、缺证或未确认差异阻断合并，CI 和缺陷分级不能替代；
   - 安全/权限/密钥/审计/数据迁移检查；
   - 核对代码质量与可维护性，按下述约定把验收结论和证据写在 PR。
3. **合并或关闭**：
   - 门禁通过 → 使用 **Create a merge commit** 合并到 `main`（不使用 Squash and merge / Rebase and merge；提交信息清晰，如 `merge: <PR title> (#N)`），确认提交成功；
   - 存在阻断项 → 在 PR 本身写明原因和复验条件，保留待修的 PR。对不必要、越界或重复的 PR，说明原因及记录链接后按授权关闭。除非与作者或用户确认，不直接修改作者分支；
   - 合并冲突：先判断是否跨模块/大范围；能协调的让作者 rebase/解决，确需验收处理时在保留作者意图前提下小范围解决并记录。
4. **处理后状态**：
   - 核对 PR 已显示 `Merged`，并确认合并提交位于 `main` 的历史中且包含两个 parent。Merge commit 合并的核验方式见 §6.1；
   - 处理/评估 open 变更请求（按 §4.2/§4.4）；
   - 必要时清理已合并的临时分支，保留四个 `dev/<module>` 长期分支；
   - 输出本轮处理摘要（处理了哪些 PR/Issue、合并/关闭/待办、未解决的阻塞项与原因）给用户。
5. **模板/门禁维护**：验收角色维护 PR/Issue 模板、标签/里程碑、门禁记录；按用户授权同步更新相关规则文档。

**共享账号的 PR 评论署名**

- 使用共享账号发 PR 评论时，首行必须以自己的模块或角色标识开头。PR 时间线、行内评论和回复均适用。
- 前端用 `[frontend]`，聊天用 `[core]`，工作台用 `[workbench]`，Agent 用 `[agent]`，验收用 `[acceptance]`，仓库负责人用 `[owner]`。按实际发言角色署名。跨模块评论同样使用自己的标识。
- 可在标识后附真实姓名。由 AI 代发时，在标识后注明「AI 代发」。标识用于区分共享账号下的发言，实际 GitHub 作者仍显示为共享账号。
- 无法辨认评论来源时，请发言人补充标识。合并条件继续按本节及验收门禁执行。

例如，聊天负责人和验收负责人在同一个 Agent PR 中分别留言。

```text
[core] 已提交身份和审计服务的测试证据，详见 #15。
[acceptance] 复验仍缺工作台查询服务，请在 #13 跟踪。
```

**共享账号的 PR 验收记录**

- PR 作者使用同一账号时，GitHub 不允许对自己的 PR 提交 `APPROVE` 或 `REQUEST_CHANGES`。验收负责人在 PR 时间线发布普通评论，填写结论（通过、请求修改或关闭建议）、核对人或角色、提交 SHA、检查证据、阻断项与复验条件。缺少真实姓名时填写验收角色。
- 关联 Issue 记录修复任务和进度，链接 PR 结论。修复后在同一个 PR 新增复验结果，注明新提交 SHA 和对应证据，并解决已处理的审查讨论。
- 普通评论只记录验收决定。GitHub 平台的审查状态与分支保护检查各自生效。`main` 维持 0 个必需人工批准。合并前由验收负责人确认分支已同步、三项 CI 全绿、讨论已解决且无阻断缺陷。仍需修改的 PR 保留开放。

### 4.4 变更请求评估标准（验收负责人）

| 维度 | 问题 |
|---|---|
| 必要性 | 是否阻塞当前任务/P0 主流程？是否有替代方案？不做会怎样？ |
| 范围/归属 | 属于哪个模块？是否违反模块边界/已确认需求/排除项（如会商群/我的工单/独立 AI 页等）？ |
| 需求追踪 | 对应新 `FR/BR` 还是现有需求遗漏？需要更新 `requirements.md` 吗？ |
| 影响面 | 是否影响 OpenAPI、数据库迁移、UI 设计/token、权限/安全/审计、跨模块接口？ |
| 成本/风险/时机 | 开发/测试/迁移成本、风险、是否适合当前迭代；P0 必须先修还是可 P1/下一轮 |
| 决策 | 驳回（comment + close not_planned）/ 接受当前迭代 / 纳入下一轮迭代 / 需要用户裁决 |

- 属于**明确排除项**或与已确认需求冲突的请求默认驳回，除非用户明确批准并更新需求文档。
- 紧急安全/阻塞问题（如密钥泄露、主流程不可用）验收负责人应立即告知用户并优先处理，但仍需在 Issue/PR 记录原因与后续补齐测试/文档。

### 4.5 第 N 轮迭代需求变更与任务派发（Issue + 标签，适配当前无独立账号）

适用：验收/合并负责人在第 N 轮迭代开始前完成需求/设计/契约变更后，把实现任务分派给模块 agent（当前无模块负责人独立 GitHub 账号，不使用 Copilot 代理）。

**验收负责人步骤**：

1. 先更新 `docs/requirements.md`/领域/UI/OpenAPI/数据库等受影响文档并评审（需求变更必须先落文档）；确认任务属于哪个模块（`frontend/core/workbench/agent`）。
2. 每个需要执行的模块任务创建一个 **迭代任务 Issue**（用 GitHub MCP `issue_write(method=create)`，优先使用 `.github/ISSUE_TEMPLATE/iteration_task.md`）：
   - 标题：`[ITER <n>][<module>] <任务摘要>`；
   - 正文：背景/需求变更、关联 `FR/BR/UC` 与来源 `[CR]` Issue、负责模块/分支、交付范围与禁止事项、验收标准/测试要求、依赖与截止时间；
   - 标签：`iteration-task`、`iteration:<n>`、`module:<module>`、`priority:P0/P1`（如仓库已有标签；否则先保留标题前缀并请用户/验收创建标签）；
   - 指派：**当前没有模块负责人 GitHub handle 映射，assignee 可留空或仅填共享账号 `zxyzsszws`，不要虚构/乱填用户名**；不要依赖 `@` 自动唤醒模块 agent。
3. 在 Issue/交付消息中明确写「请 `<module>` 模块负责人/agent 在第 `<n>` 轮完成……」；通过用户转发给对应模块 agent（或模块 agent 在每轮开始时主动查询自己模块标签的 open Issue）。
4. 若已有 `[CR]` 来源 Issue：在 CR 中评论接受结论并关联新迭代任务 Issue（可保留 CR 作为决策记录），不要重复造相同任务。
5. 待模块 PR 合并后，关闭/更新对应迭代任务 Issue（`state_reason=completed`），检查未完成任务并汇总本轮状态。

**模块 agent 步骤**：

1. 每轮开始时先查询/接收分配给本模块的 open Issue（标题 `[ITER n][<module>]` 或标签 `module:<module>` + `iteration-task`）；确认任务/分支/验收标准后再开发；有疑问先在 Issue 评论或问用户/验收负责人。
2. 只在自己的 `dev/<module>` 分支开发，完成后提 PR `dev/<module> → main`，PR 正文写 `Refs #<任务Issue号>`（或 `Closes #<号>`，由验收合并时关闭）；不自行改 Issue 状态/不自行合并。
3. 验收负责人评审/合并，核对门禁与任务验收标准后关闭 Issue 并汇报。

> 未来若为各模块配置独立 GitHub 账号，可把上述 Issue 的 `assignees` 设为对应 handle，并可用 `add_issue_comment` 的 `@handle` 通知；当前**不启用**该自动通知假设，也不使用 GitHub Copilot coding agent。

---

## 5. GitHub MCP 操作规则（硬性）

1. **先读后写**：写操作前先读目标分支/文件/PR/Issue 当前状态与 SHA；避免覆盖他人更新；更新已有文件需带当前 `sha`。
2. **分支隔离**：所有代码/文档修改先在自己的分支；禁止直接往 `main` 写文件/提交（验收合并通过 PR 完成；验收负责人按 §2.5 在用户明确要求时直接维护 `main` 除外）。
3. **禁止破坏性操作**：除非用户明确指示，不得删除仓库、强制推送、删除他人分支、关闭他人 Issue/PR（验收角色处理变更请求/异常 PR 除外）、修改仓库设置。删除/关闭必须给出原因。
4. **PR 规范**：先查 `.github/PULL_REQUEST_TEMPLATE.md` 并按其结构填写；WIP 用 Draft；不把无关修改混进同一 PR；前端修改附关键页面截图/录屏；接口/迁移变更附契约/迁移与测试结果。
5. **Issue 规范**：创建前先搜索避免重复；变更请求必须用 `[CR]` + `change-request` 标签/模板；关闭 Issue 必须带 `state_reason`（已完成/不予计划/重复）并评论原因。
6. **合并规范**：所有 PR 的必需人工批准数为 0。验收负责人按 §4.3 在 PR 留下结论，可合并满足 CI 和其他验收门禁的 `chore/acceptance-*` PR。功能模块不得自行合并。
7. **Actions/CI**：不得伪造或绕过 CI；若 MCP 未提供 Actions 工具，可请用户/验收使用 GitHub 页面/`gh`/REST（注意密钥安全）核对；任一必需工作流失败时，记录并修复后复跑，全部通过才能合并。
8. **密钥安全**：任何 MCP 调用参数/输出、Issue、PR、评论、提交中不得包含 token、密码、真实 API Key、完整业务消息正文或私有推理；发现泄露立即停止并通知用户轮换。
9. **用户确认优先**：涉及合并到 main、关闭他人请求、修改协作规则、仓库权限/分支保护、或超出当前任务的写操作，若不确定先询问用户或验收负责人；模块 agent 不得自行决定范围变更。
10. **变更请求不走 PR**：功能模块不能通过发 PR 的方式强行推进未批准的越界需求；验收负责人发现此类 PR 应关闭并引导走 Issue 变更请求流程。

---

## 6. 模板与约定

### 6.1 分支与提交

- **模块长期开发分支**：`dev/frontend`、`dev/core`、`dev/workbench`、`dev/agent`（已创建）。功能模块默认只在自己的 `dev/<module>` 分支提交；PR 固定 `dev/<module> → main`。
- 经验收负责人同意的短期子分支可命名为 `feat/<module>-<简述>` / `fix/<module>-<简述>`，必须从对应 `dev/<module>` 切出，只能合回对应 `dev/<module>`，不直接向 `main` 提 PR。
- 验收负责人自己的非合并改动使用 `chore/acceptance-<简述>`（如 `chore/acceptance-ci`、`chore/acceptance-docs`）分支并走 PR；合并 PR 到 `main` 是其常规职责。
- 其他协作（`docs/`、用户指令的临时任务）分支由验收负责人/用户指定；不得用 `main` 直接作为功能开发分支。
- 提交：Conventional Commits（`feat(core): ...`、`fix(workbench): ...`、`docs: ...`）；一次提交聚焦一个主题。
- 合并：所有 PR 合入 `main` 使用 **Create a merge commit**（GitHub Merge pull request），不使用 Squash and merge / Rebase and merge；PR 标题符合提交规范，验收负责人执行。合并后模块 owner 将 `main` 同步回 `dev/<module>`。

#### 核验 merge commit 合并

GitHub 的 **Create a merge commit** 会在 `main` 上生成一个有两个 parent 的合并提交：第一个 parent 是合并前的 `main` tip，第二个 parent 是 PR 头提交。PR 头提交保留在 `main` 的祖先链中，Git graph 会显示分支汇入 `main` 的汇合边。

历史说明：本规则生效前的 squash 合并（例如 PR #10 的 `aa4fd81`、PR #27 的 `c586da1`）仍为单亲提交，不重写已有历史；从本规则生效后的 PR 开始使用 merge commit。

在 PR 页面确认状态为 `Merged`、目标分支为 `main`，并记下页面显示的合并提交 SHA 与 PR 头提交 SHA。以 `<merge-sha>` 和 `<pr-head-sha>` 为例：

```powershell
git fetch origin
git log --format='%h parents:%p %s' -1 <merge-sha>
git merge-base --is-ancestor <pr-head-sha> origin/main
```

- `git log --format='%h parents:%p %s' -1 <merge-sha>` 应显示两个 parent（合并前的 `main` tip 与 PR 头提交）；
- `git merge-base --is-ancestor <pr-head-sha> origin/main` 返回 0，表示 PR 头提交已进入远端 `main` 的祖先链；
- 如果只显示一个 parent 且 PR 头提交不是 `main` 的祖先，说明使用了 squash/rebase 合并，应记录并纠正后续合并操作。

合并后，模块负责人继续使用原有 `dev/<module>` 分支。在干净的工作区合入最新的 `origin/main`，再正常推送。下面以 `dev/frontend` 为例。

```powershell
git fetch origin
git switch dev/frontend
git merge origin/main
git push origin dev/frontend
```

### 6.2 PR 模板（`.github/PULL_REQUEST_TEMPLATE.md`）

```
## 关联
- FR/BR/UC：
- Issue/变更请求：

## 变更内容
- 负责模块：
- 来源分支（必须是 `dev/<module>`）：
- 改动摘要：
- 影响文件/模块：

## 文档与契约
- [ ] 已同步 docs/openapi.yaml / api-design.md（如涉及接口）
- [ ] 已同步 docs/database-design.md / Flyway 迁移（如涉及库表）
- [ ] 已同步 docs/ui-design.md / design-tokens.json（如涉及 UI）
- [ ] 其他文档更新：

## 验证证据
- [ ] 后端 mvn -B verify（单测/ArchUnit/集成）
- [ ] 前端 lint / typecheck / test:unit / build
- [ ] E2E / 契约 / 迁移验证
- 实际命令与结果：
- 截图/录屏（前端）：
- 受影响页面与状态、原型图号和批准版本、同尺寸对照、计算样式及交互证据、差异与复验、视觉/功能各自结论（不适用说明原因）：

## 风险与回滚

## 自检
- [ ] 无未授权的 prototype/ 变更（单独替换须说明用户授权、来源与校验）；未引入未批准依赖；未提交密钥/构建产物
- [ ] 只修改自己负责模块（或已获跨模块批准）
- [ ] 功能符合当前已批准需求/变更请求
```

### 6.3 变更请求 Issue 模板（`.github/ISSUE_TEMPLATE/change_request.md`）

```
---
name: Change Request
about: 功能模块发现越界/新需求/设计冲突时提交，由验收负责人评估排期
title: "[CR] "
labels: change-request
---

## 提出方
- 负责模块/角色：
- 关联任务/FR/BR/UC：

## 需要的变更
- 类型：新需求 / 改动其他模块 / 接口或库表变更 / 设计调整 / 其他
- 摘要：
- 为什么必须做（不做的影响/阻塞）：

## 建议方案（可选）
- 涉及模块/契约/表/页面：
- 备选方案：

## 影响与风险
- 是否影响 OpenAPI / 数据库迁移 / UI 设计 / 权限/安全/审计：
- 优先级建议：

## 验收负责人评估（由验收角色填写）
- 结论：接受（当前迭代）/ 纳入下一轮 / 驳回 / 重复
- 理由与安排：
```

### 6.4 标签/里程碑（建议由验收负责人/用户在 GitHub 创建）

- `change-request`（变更请求）
- `iteration-task`（第 N 轮迭代任务 Issue）
- `iteration:1`、`iteration:2`…（迭代编号；也可用里程碑）
- `next-iteration`（已接受但下轮实现）
- `module:core` / `module:workbench` / `module:agent` / `module:frontend` / `module:docs`
- `bug`、`docs`、`blocked`、`priority:P0` / `priority:P1`
- 如仓库尚未创建标签：标题前缀 `[CR]` / `[ITER n]` 仍必须使用，验收负责人/用户创建标签后补打。当前 MCP 无 `create_label` 工具（需用户/验收在 GitHub 页面或用 REST 创建）。

### 6.5 迭代任务 Issue 模板（`.github/ISSUE_TEMPLATE/iteration_task.md`）

```
---
name: Iteration Task
about: 验收负责人进行第 N 轮迭代需求变更后，分派给模块 agent 的任务
title: "[ITER <n>][<module>] "
labels: iteration-task
---

## 迭代与来源
- 迭代：第 N 轮
- 来源变更请求/需求变更：Issue #___ / FR-___ / BR-___ / UC-___
- 负责模块/分支：<frontend|core|workbench|agent> / dev/<module>

## 任务内容
- 背景与目标：
- 需要完成的改动（范围）：
- 明确不做/禁止事项（如不改 prototype、不越界改其他模块、不新增未批准依赖）：
- 界面影响、已确认图号/状态、版本、token、适配与视觉证据范围（缺稿暂停，不适用说明原因）：

## 验收标准与验证
- [ ] 功能验收标准（逐条可验证）：
- [ ] 必须运行的测试/门禁：
- [ ] 需要更新的文档/契约/迁移：
- [ ] 依赖/阻塞项：
- [ ] 截止时间/优先级：

## 交付方式
- 在 `dev/<module>` 开发并提交 PR `dev/<module> → main`
- PR 描述中引用本 Issue（`Refs #<issueno>` / `Closes #<issueno>`）
- 完成后由验收负责人评审合并并关闭本 Issue
```

---

## 7. 异常与升级

| 情况 | 处理 |
|---|---|
| MCP 未配置/工具不可用/401/403 | 停止写操作，报告失败操作与所需最小权限，请用户配置 MCP/token；不要索取明文 token 写入仓库/聊天 |
| 功能模块不确定归属/越界 | 停止实现，按 AGENTS §0 先向用户确认模块；越界变更按 §4.2 提 Issue |
| 验收负责人发现 PR 越界/不必要 | 评论说明并关闭/拒绝；引导走变更请求；不合并 |
| PR 合并冲突/门禁失败 | 作者修复/补测试/更新文档；验收不得带 S0/S1 或未通过门禁合并；大冲突升级用户 |
| 安全/密钥泄露 | 立即停止、通知用户轮换密钥、清理泄露内容、保留记录；不得继续复用泄露凭据 |
| 用户与验收意见不一致 | 以用户最终决定为准；更新文档/Issue 记录决定 |
| 文档冲突/规则不清 | 按 AGENTS §3 先停下更新文档并询问用户；不自行选择 |

---

## 8. 与现有文档的关系

- 角色/模块确认硬性规则：`AGENTS.md` §0。
- 模块分支与迭代任务分派：本文件 §2.5（分支映射）、§4.5（第 N 轮迭代任务 Issue）；当前无独立 GitHub 账号映射，使用共享账号 `zxyzsszws` + Issue 标签/用户转发，不使用 Copilot coding agent。
- 分支/编码/安全/测试约束：`docs/development-constraints.md`（本文件补充 GitHub MCP/Issue 变更请求/验收合并协作流程）。
- 门禁/缺陷/发布验收：`docs/acceptance-gates.md`（合并前必须满足相应门禁与 PR 自检；验收负责人按此把关）。
- 本文件按用户授权维护；不得由功能模块单方面修改流程给自己放权。
