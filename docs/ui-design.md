# Astra 正式版 UI/UX 设计规范（步骤三 · Figma-ready）

| 项目 | 内容 |
|---|---|
| 文档版本 | v1.2（#69 体验验收修订） |
| 日期 | 2027-01-02 |
| 状态 | 01～06、09～14 为 P0 视觉依据；补图 14A、15～34 待复核，实施验收另记 |
| 输入依据 | [需求规格](requirements.md)、[领域模型](domain-model.md) |
| 改版唯一视觉参考 | [双栏界面静态稿](../prototype/双栏界面静态稿.html) · [图号、阶段和使用边界](prototype-inventory.md) |
| 配套文件 | `docs/design-tokens.json`（结构化 token，与 §2 一一对应） |
| 目标工程 | 前端 Vue 3 + TS + Vite（`astra-web`）；后端 Spring Boot 3 多模块。本文只做 UI/UX 与设计交付，不含接口、库表与业务代码 |
| 设计基线 | 桌面优先；Figma 以 **1440×900** 为基准画板，**≥1024** 为适配验收重点，更窄按 §2.4.6 降级 |

> **版本边界**：全前端依据[图号与状态](prototype-inventory.md)、本节与[事件详情](#iter-3-event)。下文涉及固定侧栏、工作台首页、Agent 弹窗、自动引用、来源弹层、独立回复区、可选问题、普通发送及旧审批的画板和流程仅记录迁移前设计。未变更的字段、空态、错误态、权限与可访问性要求仍适用。图 07～08 属 P1。原型缺失或与 token、功能要求不一致时执行[视觉门禁](acceptance-gates.md#visual-gate)，禁止自行补设计。

<a id="iter-3-workspace"></a>

## Iter 3 双栏交互规范

**图 01～02 · 首屏与选页**（FR-SHELL-01～04）。左栏显示 Agent 历史入口、新对话、提问与对象引用；右栏消息常驻，两个输入区分别注明提问对象及发送目标。使用 `workspace` 比例和 `breakpoint.compact`。拖动分隔条可调宽，键盘方向键可调，提供恢复默认和收起/展开右栏按钮。窄屏切换 Agent/业务，不卸载对话。管理端独立布局沿用同套字阶、间距、颜色和焦点样式。

「＋」复用空白选页，已开项目显示切换提示。业务标签按剩余宽度压缩，截断标题可读全名，当前标签明显可辨，键盘可以切换、关闭并归还焦点；消息固定不可关闭。达到 10 个时提示「已打开 10 个页面，请先关闭一个标签」，仍允许复用。切页保留输入、引用及位置；关闭含草稿的标签后重新进入可继续或丢弃。刷新先校验对象再显示，网络错误可重试，确认撤权显示「内容不可查看」。

**图 03 · 列表与详情**（FR-WB-12/13）。保留三类计数、搜索和分页，增加「待我回复」「我的任务」；切换条件回第一页。列表显示匹配数，详情定位首项，展开全部匹配问题或切至任务页签。问题和任务不加整行高亮、色条、「当前关联」标签或重复标题。独立问题复用讨论。只在问题下答复，显示唯一问题编号及目标会话；换会话提示清除的不兼容引用。普通聊天从消息页进入。

**Agent 输入和结果**（FR-AGENT-01～05/10～11）。新对话展示四个快捷提问，历史收起。`@` 候选分事件、问题、会话、消息，支持搜索、分页、混选，显示已选数和上限 20。移除最后一项清空引用，右栏导航不预填。运行或待审批禁用新建、切换和再次发送，保留停止/拒绝操作；右侧可用。执行过程完成后折叠并可回看。`READ → MAP → REDUCE → FINAL` 展示读取数、已处理数、批次和覆盖说明，总量未知不显示百分比。断线提示恢复中，部分结果显式说明原因。

**图 04～06 · 卡片**。同一回答按事件 ID 去重，首张 A 卡展开，其余仅显示标题与进展，可独立展开。历史回答标生成时间，卡片标最新更新时间；没有可见数据不显示旧摘要。原消息定位成功才高亮；返回恢复原标签、展开项、滚动、草稿和焦点。无原消息的时间用普通文字。多个来源可由用户选择。

**图 12～14 · Agent 结果**（FR-AGENT-12）。正文先给结论，按 `answerItems` 顺序展示事件。用户明确需要的业务编号及卡片元信息可以保留。执行过程和查看来源各只有一个展开标记、一个可操作标题；隐藏浏览器重复标记，键盘可切换并宣告展开状态。时间线条目若计数用「条记录」，不得表示模型步数。来源按首次引用去重，优先「会话 · 发言人 · 时间」或事件标题。不在正文末重复附编号清单。无匹配不渲染空卡；概览失败保留正文、原顺序与重新加载入口，重试只读概览。

| 对象 | 设计 token 与约束 |
|---|---|
| 收起右栏 | `workspace.answerMaxWidth` 828px；每侧留白 `answerGutter` 22px，≤640px 用 `answerGutterNarrow` 14px。可用宽不足时自然收缩。提问、回答、卡片与输入容器共享居中边线，提问气泡在列内靠右、上限 `askMaxWidth` 560px。双栏仍遵循图 04。 |
| 编辑器 | 周围用 `workspace.surface` 连续铺底，白色仅在圆角输入容器内；Agent 半径 `composerRadius` 22px，就地答复 `replyRadius` 10px。图 13 两处是分别聚焦的局部。鼠标、Tab、自动聚焦和输入时仅外框改为 `editorFocus`，外环 `editorRing`；内层 textarea 无边框、轮廓或阴影，保留光标。失焦复原，按钮及其他控件仍有独立键盘焦点。 |
| 长内容 | 对话区独立滚动，底部留出输入与回底部按钮的实际高度。回到底部只在离开底部时出现，位于输入区上方；不得遮挡「新对话」、卡片操作或正文末行。验证缩放、输入增高及两键中心命中。 |

图 15～34 的样本覆盖登录、业务页、管理端、浮层及状态，逐项范围见索引。设计稿的展示缩放不用于产品，静态选中态不能代替操作、错误与返回验证。

### 第二轮评审 · 图 14A、19、24（取景和尺寸待复核）

本轮按用户反馈修订，图 14 保留短过程。以下是待复核的展示方案，确认后再同步相应 token 并开放实施。不得据此自行修改业务范围。

- **图 14A · FR-AGENT-03**：运行中展开，按时间展示可公开的动作、进度和结果。标题区保留一个箭头，显示记录数和可核实的耗时。桌面示例最多显示 7 行单行记录（224px），窄屏减少行数，长文本折行。超出时记录区单独滚动，支持键盘浏览。用户上滚查看旧记录时暂停自动跟随；回到底部继续跟随。结束收成一行，可再展开查看全部。正文、来源、需本人处理的审批操作始终在滚动记录区之外。记录条数与模型步数分别计算。
- **图 19 · FR-AGENT-01**：按用户要求，历史会话为 Agent 内可展开、可收起的左侧栏。默认收起，展开后列表独立滚动，支持标题搜索、当前会话标记及删除确认。沿用 `size.agent.historyPane` 232px，空间足够时与当前对话并排；空间不足时在 Agent 内侧滑覆盖，选择会话后关闭。支持按钮和 Esc 收起，归还焦点，不改变右侧标签与位置，不丢失提问草稿和阅读位置。运行或待确认时遵守既有互斥规则。
- **图 24 · FR-ADMIN-03**：在 `layout.formMax` 内采用同一表单，左侧服务地址、模型名称、脱敏密钥；右侧采样温度、最大输出 Token、请求超时，三行对齐。共用底部操作区，测试不保存。窄屏先服务后参数。图示为已配置、未测试状态；密钥更换、校验、恢复、测试和保存反馈仍按 §4.9 核对，未绘变体先补稿。

**待确认写入**（FR-AGENT-06）。仅从 `approval_required` 和本人待审批详情恢复表单，操作名只读。问题标题、正文或任务说明可编辑；事件和来源共用选择器，负责人用在职业务人员候选，期限可清空。必填项缺失时标注并禁用确认；校验错误就地修正，编辑不续期。确认中防连点；冲突重新读取决定。区分「已确认，正在执行」与「已创建」，成功后提供可见结果链接。拒绝、过期、失败均为只读终态；历史卡展示最终摘要和修改字段。使用 `dataLimits`，审批来源上限与工作台引用证据上限分开。

---

## 0. 文档说明

### 0.1 交付物与范围

| 交付物 | 说明 |
|---|---|
| `docs/ui-design.md`（本文） | 设计目标、Token、信息架构、逐页面规格、组件规范、用户流程、Figma 交接、文案规范、假设清单、覆盖检查表 |
| `docs/design-tokens.json` | 颜色/字体/文本样式/间距/圆角/尺寸/布局/阴影/动效/层级/断点/状态映射/数据上限，供 Figma Variables 与前端 token 共用 |

- **P0 全覆盖**：登录、应用外壳、工作台（列表 + 详情 + 回复协作 + 个人待办 + 来源消息）、消息页、会话弹窗、通讯录、Agent 全局弹窗、系统管理 4 个 tab。
- **P1 仅占位**：工作回顾、数据看板、Agent 增强（个人记忆/个人 Skill）只给出导航占位与信息架构，不做详细界面。
- **不在本文范围**：接口契约、数据库、算法、前端工程搭建、业务代码。

### 0.2 约束与既定决策（不可违背）

1. **取消独立 AI 页面**：改为全局 Agent 弹窗；工作台事件详情「AI 助手」按钮自动填入 `@this`；消息页只保留「AI 总结」入口（打开同一弹窗）。导航中不再有 `AI 助手` 路由页。
2. **工作台保留**：分类（与我相关/其他可见/全部）+ 计数、搜索、分页、事件详情（进展/下一步/责任人、问题与协作、任务与待办、消息证据）、来源消息查看、回复与协作、个人待办。**去掉**：截止时点/自定义范围、我的工单、并发事项演示、内嵌/侧栏助手、本地新增问题提示。
3. **回复**：只选择已有可写会话（原群或私聊，或本人可写的其他已有会话），**不自动建会商群**；取消「正式答复」开关；绑定问题发出答复即置为「已回复 · 待确认」；界面不出现「模拟/演示/本地规则/时点/工单」等字样。
4. **系统管理 P0 仅 4 个 tab**：用户与权限、Skill 管理、模型配置、审计日志。不做数据导入、超时提醒、运行监控、检索参数、全局 Prompt 页、Skill 审核流、Skill 测试运行。
5. **四角色**：一线员工 / 运维人员 / 业务管理人员 / 系统管理员。业务用户仅访问自己为成员的会话；管理员不读消息正文、不代发、不进入业务会话与工作台；无身份切换、无演示模拟。
6. **状态机**：问题 `待认领/待回复 → 已回复·待确认`（其余状态仅透出样例数据）；任务 `待认领 → 已分配 → 已完成`；P0 不提供问题「确认/解决/重开」与任务「完成」的专门操作界面。
7. **消息仅文本**：无附件、无已读回执、无撤回、无输入中/在线状态；发送幂等由后端保证，前端只防重复点击，不展示幂等细节。
8. **P1**：工作回顾、数据看板、个人记忆/个人 Skill 只留导航占位与 IA，不设计可交互界面。

### 0.3 命名与阅读约定

| 约定 | 说明 |
|---|---|
| 画板编号 | `模块前缀-两位序号`：`AUTH` 登录、`SHELL` 外壳、`WB` 工作台、`MSG` 消息、`CHAT` 会话弹窗、`DIR` 通讯录、`AG` Agent 弹窗、`ADM` 系统管理、`P1` P1 占位、`CMP` 组件（Figma 组件库页） |
| 画板命名 | `编号 名称 / 优先级`，例：`WB-05 事件详情 / P0`；状态后缀用 `- 状态名`，例：`WB-06 回复与协作 - 校验错误 / P0`（§7.2 给完整清单） |
| 处置标记 | `【保留】` 沿用原型口径；`【调整】` 原型有但改版式/交互/文案；`【删除】` 原型有但不进正式版；`【新增】` 原型没有、正式版新增 |
| 设计假设 | 文中以 `（假设 A-xx）` 标注，汇总在 §9；需求未明确处一律取**最小一致方案**，不新增需求外功能 |
| Token 引用 | 形如 `color.brand.primary`、`type.pageTitle`、`space.16`、`size.modal.agent`，与 `docs/design-tokens.json` 路径一致 |
| 尺寸单位 | 全部为 px（除标注 `dvh`/`vw`/`%`）；基准画板 1440×900 |

### 0.4 原型对照总览（保留 / 调整 / 删除 / 新增）

| 领域 | 原型做法 | 正式版设计 | 处置 |
|---|---|---|---|
| 登录与身份 | 15 个演示身份切换器，无登录 | 账号 + 密码登录页、JWT 会话、用户菜单退出 | 【删除】身份切换；【新增】登录与退出 |
| 主导航 | 212px 图标+文字侧栏（工作台/消息/AI 助手/通讯录/工作回顾/看板/系统管理） | 同宽侧栏；业务用户：工作台、消息、通讯录、P1 入口（仅 manager）、「AI 助手」弹窗按钮；管理员：仅系统管理 | 【调整】 |
| 工作台列表 | 左侧分类 + 时点/范围下拉 + 搜索/AI 提问 + 我的工单/范围摘要/并发演示 + 每页 6 条 | 保留分类+计数、搜索、分页；去掉时点/范围/工单/演示/AI 提问 | 【调整】【删除】 |
| 事件详情 | 进展块 + 回复区（含内嵌/侧栏助手、正式答复、会商渠道）+ 折叠区 | 进展块 + 「用 AI 助手分析」按钮 + 回复与协作卡片 + 四个分区（默认展开前几条） | 【调整】 |
| 消息 | 两栏（会话列表 + 聊天）、AI 总结抽屉、AI 解读、自动登记问题提示条、模拟异常 | 两栏保留；AI 总结按钮打开 Agent 弹窗；删除解读/自动登记/模拟 | 【调整】【删除】 |
| 会话弹窗 | 阅读/回复双模式；渠道切换（原群/私聊/会商）；正式答复开关；模拟事件；已读模拟 | 阅读/回复双模式；固定发往当前会话；无正式答复开关；绑定问题答复即置「已回复 · 待确认」 | 【调整】【删除】 |
| 通讯录 | 部门/群聊 + 人员表格 + 资料卡 + 发消息 | 保留结构与字段；停用账号禁用发消息；文案去演示化 | 【保留】微调 |
| AI 助手 | 独立 `#ai` 页面 + 本地规则 + 个人偏好/个人 Skill | 全局 Agent 弹窗（流式、执行过程时间线、写入确认卡片、证据引用、历史会话） | 【删除】独立页；【新增】弹窗 |
| 系统管理 | 7 个 tab（数据导入/用户/技能/模型与 Prompt/超时/审计/监控） | 4 个 tab：用户与权限、Skill 管理、模型配置、审计日志 | 【删除】其余 3 个与检索参数/全局 Prompt |
| 视觉体系 | 蓝色主色 + 青色 AI 色、浅灰蓝侧栏、圆角卡片、轻阴影 | 延续色板/圆角/阴影/组件语汇，统一 token 化并补齐状态与可访问性 | 【保留】并规范 |
| 演示机制 | 身份切换、时点回放、失败注入、模拟发送、授权模拟、localStorage 演示态 | 全部不进正式版 | 【删除】 |

---

## 1. 设计目标与原则

### 1.1 设计目标

| 编号 | 目标 | 可检验的设计结果 |
|---|---|---|
| G-1 | **工作台更直观** | 事件详情 1440×900 首屏（不滚动）内可读到：标题与待处理标签、当前进展、下一步、责任人、回复入口；列表行一眼可分「要我做 / 等对方答 / 进展摘要 / 责任人 / 证据时间」 |
| G-2 | **信息层级清晰** | 每页最多 3 级视觉层次（页面/分区标题 → 正文 → 元信息）；一屏只有一个主按钮；长内容渐进披露（默认 3–5 条 + 展开） |
| G-3 | **一个 Agent，处处一致** | 所有 AI 入口打开同一个弹窗、同一套对话气泡/执行过程时间线/审批卡片/证据 chip；不存在第二个 AI 界面或旧助手残留 |
| G-4 | **去演示感、去业务逻辑混入** | 界面不出现模拟/演示/时点/工单/本地规则等字样与开关；不出现原型中的模拟按钮；前端只展示服务端状态，不推导业务结论 |
| G-5 | **角色边界清楚且克制** | 管理员看不到工作台/消息/Agent 入口，业务用户看不到系统管理；越权统一走无权限页并说明原因与下一步 |
| G-6 | **视觉与工程实现** | 双栏改版按静态稿对照布局、层级和信息密度，组件使用 `design-tokens.json`，Figma 与前端一致。迁移前的侧栏宽度不约束双栏分配 |

### 1.2 设计原则

| 编号 | 原则 | 含义 | 落地示例 |
|---|---|---|---|
| P-1 | 结论先行 | 详情先给状态与下一步，再给过程与来源 | 详情顺序：进展块（进展/下一步/责任人）→ 回复与协作 → 事件进展 → 问题与协作 → 任务与待办 → 消息证据 |
| P-2 | 单一主操作 | 每个区域只保留一个 primary 按钮 | 详情主操作「发送回复」；Agent 审批卡片主操作「确认执行」；登录「登录」 |
| P-3 | 渐进披露 | 默认只展示决策所需信息，其余按需展开 | 长列表默认 3–5 条 +「展开其余 N 条」；Agent 执行过程运行中展开、完成后折叠为一行摘要 |
| P-4 | 状态齐全 | 任何数据区域都要定义加载/空/错误/只读/无权限/禁用 | §4 每页「状态」小节逐项给出；组件规范见 §5 |
| P-5 | 真实与克制 | 不造假数据、不伪造执行、不展示模型私有推理 | 不显示固定延迟/假在线；执行过程只展示步骤、工具、参数摘要、结果摘要；证据不足由 Agent 明确说明 |
| P-6 | 写操作可预期 | 写入前说明目标、参数与后果；写入中防重复；失败不产生半成品 | 审批卡片列明工具、目标对象、参数摘要；回复区提示「发出后问题 Q-xxx 将标记为已回复 · 待确认」 |
| P-7 | 权限显性但不恐吓 | 说明「为什么不能」与「可以做什么」，不堆叠权限标签 | 只读态：「当前为只读状态，不能在该会话发送消息」；无权限页给「返回工作台」 |
| P-8 | 一致复用 | 同一语义用同一组件与颜色；颜色只表达状态，不表达装饰 | 状态标签只用 `statusMap` 映射的 tone；证据编号统一 `EvidenceRef`；弹窗统一 `Modal` 规格 |
| P-9 | 可访问性 | 键盘可达、焦点可见、流式内容可播报、对比度达 AA | 焦点环 2px `color.brand.primary`；Agent 回答区 `aria-live="polite"`；正文对比度 ≥ 4.5:1 |

### 1.3 桌面优先与响应式策略（摘要）

| 断点 | 宽度 | 目标 | 关键策略 |
|---|---|---|---|
| 标准桌面 | ≥1280（基准 1440） | P0 验收主场景 | 完整 212px 侧栏；工作台/通讯录/后台两级侧栏；消息两栏；Agent 弹窗 860px 内嵌历史栏 |
| 紧凑桌面 | 1024–1279 | P0 可用性验收 | 侧栏保持 212px；多列收敛（后台表单 4 列→2 列；工作台详情仍单列；通讯录隐藏「直属主管」列；消息列表 240px） |
| 窄屏降级 | 768–1023 | 可完成核心任务 | 侧栏收为 72px 图标栏；消息列表↔会话双视图 + 返回；Agent 历史栏浮层化；卡片内边距 12px；触控控件 ≥40px |
| 最小可用 | <768（参考原型 ≤900 底部导航） | 可用但不作为 P0 验收重点 | 底部导航 62px；单列；表格横向滚动；弹窗全屏化（Agent/会话弹窗 100dvh） |

详细规则见 §2.4.6 与 §7.8。

### 1.4 P0 明确不做（设计边界）

- 不做深色模式、多主题、国际化；不做原生移动 App。
- 不做消息附件/图片/语音、撤回、编辑、已读回执、在线状态、输入中提示、未读数强一致、会话内全文搜索（仅会话级搜索：名称/编号/最近消息摘要，FR-MSG-09）。
- 不做工作台「我的工单」、截止时点、自定义时段/会话范围、内嵌/侧栏助手、本地新增问题提示、并发事项演示。
- 不做自动建会商群、正式答复开关、提问人可达性判断、二次确认弹窗（服务端校验 + 行内错误即可）。
- 不做独立 AI 页、消息 AI 解读入口、单条消息 AI 入口、Agent 个人记忆/个人 Skill（P1）。
- 不做管理员通讯录、管理员进入业务页面、身份切换/演示模拟。
- 不做 Skill 审核流、Skill 测试运行/试跑身份、Skill 版本/调用次数/最近调用、模型检索参数、全局系统 Prompt 页、数据导入、超时提醒、运行监控。
- 不提供问题「确认/解决/重开/部分恢复」与任务「完成」的专门操作界面（仅样例数据透出状态）。

---

## 2. 设计 Token

> 全部 token 同时存在于 `docs/design-tokens.json`。来源标记仅记录沿革。Figma 中同名建立 Color / Text / Effect / Number Variables，分组名与 token 路径一致（如 `color/bg/page`、`type/pageTitle`）。

### 2.1 命名规范

- 路径格式：`{类别}.{语义}.{变体}`，例 `color.text.tertiary`、`color.status.danger.base`、`shadow.modal`、`size.modal.agent`。
- 语义优先于外观：用 `color.text.tertiary`，不用 `color.gray500`（色板原值仅保留在 `color.avatar.*` 等确实按色名使用的场景）。
- 尺寸 token 直接用像素数值作键（`space.16 = 16px`、`font.size.14 = 14px`），与设计稿标注一一对应。
- Figma 样式命名：`Color/BG/Page`、`Color/Text/Tertiary`、`Type/Page Title`、`Effect/Shadow Modal`、`Radius/LG`。

**原型没有、由本规范补齐的新增 Token（`source=new`，需评审确认；其余 token 均来自原型 CSS）**

| 类别 | 新增项 | 说明 |
|---|---|---|
| 颜色 | `color.bg.skeleton` `#EEF2F7` | 加载骨架块（原型无骨架屏） |
| 尺寸 | `size.modal.xs` 420、`size.modal.md` 680、`size.modal.source` 720、`size.modal.agent` 860 / `agentHeight`、`size.button.lg` 40、`size.switch` 38×22、`size.pagination.button` 32、`size.table.row/header` | 轻量确认、Skill 表单、来源消息弹层、Agent 弹窗、登录/主按钮、开关标准化、分页按钮、表格行高；原型已有 580/940 弹窗与 880 会话弹窗 |
| 布局 | `layout.readingMax` 860、`layout.formMax` 1120、`layout.sectionGap` 12、`layout.agent.historyPane` 232（`size.agent.historyPane`） | 阅读宽度、后台表单最大宽、分区间距、Agent 历史栏 |
| 阴影 | `shadow.agent`、`shadow.agentButton` | Agent 弹窗与侧栏 AI 入口投影（其他阴影取自原型） |
| 圆角 | `radius.semantic.agentModal` 16 | Agent 弹窗专属圆角（其余沿用原型 6/7/8/9/10/11/12/14/15/18/999 归并为标准梯度） |
| 层级 | `zIndex.dropdown 80`、`zIndex.agent 95`、`zIndex.modal 100`、`zIndex.nested 105`、`zIndex.confirm 110`、`zIndex.toast 120` | 原型 z-index 为散落数值，统一收敛为 6 级 |
| 动效 | `motion.duration.*` 150/180/240/2800ms、`motion.easing.*` | 原型为散落 transition，统一为 token |
| 文本样式 | `type.*`（pageTitle/detailTitle/sectionTitle/cardTitle/body/answer/meta/tag/code/metric 等） | 原型为离散 CSS 规则，正式版固化为 Figma Text Styles |
| 数据上限 | `dataLimits.*`（每页条数、字数上限、审批 TTL 建议值等） | 设计规范新增的默认值，可在后端配置化时调整 |
| 组件新增 | `Banner`、`Skeleton`、`ErrorState`、`ApprovalCard`、`TraceTimeline`、`ContextChip`、`AgentComposer`、`AgentHistoryPane`、`SourceMessageModal`、`ConfirmDialog`、`Tooltip` 等 | 见 §5，均为正式版新需求（Agent 审批/执行过程、统一弹窗、状态补全） |

### 2.2 颜色

#### 2.2.1 基础色与语义色（全部取自原型 `:root`）

| Token | 值 | 原型变量 | 用途 |
|---|---|---|---|
| `color.bg.page` | `#F2F4F8` | `--bg` | 页面画布、系统管理外层底色 |
| `color.bg.canvas` | `#FFFFFF` | — | 主内容区白底（满屏布局） |
| `color.bg.card` | `#FFFFFF` | `--card` | 卡片 |
| `color.bg.subtle` | `#F8FAFC` | `--card-2` | 次级块/表头浅底 |
| `color.text.primary` | `#182132` | `--ink` | 标题/正文 |
| `color.text.secondary` | `#3A4658` | `--ink-2` | 次级正文/表格正文 |
| `color.text.tertiary` | `#5B6779` | `--muted` | 辅助说明/元信息/图标 |
| `color.text.placeholder` | `#7C8899` | `--muted-2` | 占位符、非必要装饰（不用于正文） |
| `color.border.default` | `#E3E8EF` | `--line` | 默认边框/分割线 |
| `color.border.subtle` | `#EEF1F6` | `--line-2` | 弱分割线（列表行、消息流） |
| `color.brand.primary` | `#1B63E0` | `--primary` | 主色/主按钮/链接/选中态 |
| `color.brand.primaryHover` | `#1552BD` | `--primary-600` | 主按钮 hover |
| `color.brand.primarySoft` | `#EBF2FF` | `--primary-soft` | 浅主色底（选中、标签、提示块） |
| `color.ai.base` | `#0E7C86` | `--ai` | AI 识别色（图标、强调、选中描边） |
| `color.ai.hover` | `#0B6670` | `--ai-600` | AI 文字/按钮 hover |
| `color.ai.soft` | `#E6F5F5` | `--ai-soft` | AI 浅底/标签 |
| `color.status.ok.base` / `.soft` | `#146643` / `#E7F5EE` | `--ok` / `--ok-soft` | 成功/已完成/启用 |
| `color.status.warn.base` / `.soft` | `#855000` / `#FDF2DF` | `--warn` / `--warn-soft` | 待处理/待认领/警示 |
| `color.status.danger.base` / `.soft` | `#A8342A` / `#FCECEA` | `--danger` / `--danger-soft` | 失败/危险/拒绝 |
| `color.status.info.base` / `.soft` | `#12588F` / `#E8F2FB` | `--info` / `--info-soft` | 信息/待回复/提示 |
| `color.status.violet.base` / `.soft` | `#4E45B8` / `#EFEDFC` | `--violet` / `--violet-soft` | 业务管理人员角色/辅助区分 |

#### 2.2.2 背景与表面层级

| 层级 | Token | 值 | 使用位置 |
|---|---|---|---|
| L0 页面画布 | `color.bg.page` | `#F2F4F8` | 后台外层、登录页背景外区域 |
| L1 导航/侧栏 | `color.bg.rail` / `color.bg.side` | `#ECF2FA` / `#F7F8FA` | 主导航侧栏 / 工作台与通讯录二级侧栏、后台 tab 栏、会话列表 |
| L2 内容画布 | `color.bg.canvas` | `#FFFFFF` | 主区白底（工作台主列、消息会话区、通讯录主列） |
| L3 卡片 | `color.bg.card` | `#FFFFFF` + `border.default` | 卡片、后台卡片、弹窗 |
| L4 内嵌块 | `color.bg.subtle` / `color.bg.infoTint` / `color.bg.aiTint` | `#F8FAFC` / `#F0F6FF` / `#F1F9F9` | 问题文本块、当前进展块、AI 浅色块 |
| 交互 | `color.bg.hover` / `color.bg.hoverRow` / `color.bg.selected` | `#F4F7FB` / `#F5F9FF` / `#E1ECFC` | 按钮 hover / 列表行 hover / 会话选中 |
| 输入 | `color.bg.input` / `color.bg.inputSubtle` / `color.bg.search` / `color.bg.disabled` | `#FFFFFF` / `#FAFBFD` / `#F4F5F7` / `#F5F6F8` | 默认输入 / 浅底文本域 / 工作台搜索 / 禁用输入 |
| 表头/表尾 | `color.bg.tableHead` / `color.bg.footer` | `#FAFBFD` / `#FAFBFD` | 表头、分页栏、弹窗底栏 |
| 提示条 | `color.bg.warnTint` / `color.bg.warnSoft` | `#FFF5DF` / `#FDF2DF` | 警示条底 / 警告标签底 |
| 遮罩 | `color.overlay.mask` / `color.overlay.chat` | `rgba(15,23,42,.42)` / `rgba(15,23,42,.46)` | 通用弹窗 / 会话弹窗（Agent 弹窗用 `.42`） |
| 其它新增 | `color.bg.skeleton` `#EEF2F7`、`color.bg.tagNeutral` `#EEF1F6`、`color.bg.cite` `#EAF0F9`、`color.bg.selection` `#CFE0FF`、`color.bg.scrollbar` `#CBD5E3`、`color.bg.toast` `#1D283A` | — | 骨架屏、中性标签、引用 chip、文本选区、滚动条、Toast |

#### 2.2.3 文字颜色

| Token | 值 | 使用场景 |
|---|---|---|
| `color.text.primary` | `#182132` | 标题、正文、关键数字 |
| `color.text.secondary` | `#3A4658` | 次级正文、表格单元格、摘要正文 |
| `color.text.tertiary` | `#5B6779` | 标签说明、时间、占位标签、辅助文案、图标 |
| `color.text.placeholder` | `#7C8899` | 输入占位符（对比度 3.6:1，仅 placeholder/装饰） |
| `color.text.disabled` | `#9AA6B8` | 禁用文字/链接 |
| `color.text.inverse` | `#FFFFFF` | 主色/深色/头像底上的文字 |
| `color.text.link` | `#1B63E0` | 文字按钮、链接 |
| `color.text.onPrimarySoft` | `#174EA6` | 浅主色底上的文字（primary 标签） |
| `color.text.onNeutralSoft` | `#4F5B6E` | 中性浅底上的文字 |

#### 2.2.4 边框、分割线、焦点环

| Token | 值 | 说明 |
|---|---|---|
| `color.border.default` | `#E3E8EF` | 输入框/卡片/按钮默认边框、表格横线 |
| `color.border.subtle` | `#EEF1F6` | 列表行分隔、消息流分隔、表格内行线 |
| `color.border.strong` | `#CDD7E6` | 按钮/输入 hover 边框 |
| `color.border.cite` | `#D9E1EE` | 编号 chip 边框 |
| `color.border.side` | `#D9E3F0` | 主导航右边框 |
| `color.border.ai` | `#CBE7E8` | AI 按钮/卡片边框 |
| `color.border.warn` | `#F0DCB6` | 警示条/缺项标签边框 |
| `color.border.dangerSoft` | `#EBC4BE` | 危险幽灵按钮边框 |
| `color.border.focus` | `#1B63E0` | 键盘焦点描边（2px，offset 2px） |
| `color.focus.ring` | `rgba(27,99,224,.14)` | 容器/按钮 focus-within 外环 3px |
| `color.focus.ringSoft` | `rgba(27,99,224,.12)` | 输入框 focus 外环 3px |

**焦点规则**：`:focus-visible` 使用 `outline: 2px solid color.border.focus; outline-offset: 2px; border-radius: 6px`（原型口径）；输入类控件聚焦时边框变 `color.brand.primary` 并叠加 `0 0 0 3px color.focus.ringSoft`。

#### 2.2.5 状态色、标签 tone 与语义映射

标签（Tag）统一高 21px、圆角 999、字号 11.5/500，只用以下 7 个 tone（`tone` 表，与 `design-tokens.json` 一致）：

| tone | 背景 | 文字 | 典型语义 |
|---|---|---|---|
| `ok` | `#E7F5EE` | `#146643` | 启用、已完成、成功、连接正常 |
| `info` | `#E8F2FB` | `#12588F` | 待回复、已分配、普通信息 |
| `warn` | `#FDF2DF` | `#855000` | 待认领、部分恢复、待确认、等待审批 |
| `danger` | `#FCECEA` | `#A8342A` | 重新处理中、失败、拒绝、错误 |
| `primary` | `#EBF2FF` | `#174EA6` | 已回复 · 待确认、等我答/等对方答/我要做、运行中、选中标记 |
| `muted` | `#EEF1F6` | `#4F5B6E` | 停用、已取消、只读背景、已超时?（超时用 `warn`）、次要信息 |
| `violet` | `#EFEDFC` | `#4E45B8` | 仅用于业务管理人员角色或 P1 指标辅助区分 |

**业务状态 → tone 映射（`statusMap`，前端不得自行改色）**

| 枚举 | 值 → tone |
|---|---|
| 问题状态 `QuestionStatus` | `UNCLAIMED 待认领 → warn`；`OPEN 待回复 → info`；`REPLIED 已回复 · 待确认 → primary`；`CONFIRMED 已确认收到 → info`；`RESOLVED 已解决 → ok`；`REOPENED 重新处理中 → danger`；`PARTIAL 部分恢复 · 待验证 → warn` |
| 任务状态 `TaskStatus` | `UNCONFIRMED 待认领 → warn`；`ASSIGNED 已分配 → info`；`COMPLETED 已完成 → ok` |
| 账号状态 `AccountStatus` | `ACTIVE 启用 → ok`；`DISABLED 停用 → muted` |
| Agent 运行 `AgentRunStatus` | `RUNNING 生成中 → primary`；`WAITING_APPROVAL 等待你确认 → warn`；`SUCCEEDED 已完成 → ok`；`FAILED 失败 → danger`；`CANCELLED 已停止 → muted`；`TIMEOUT 已超时 → warn` |
| Tool 调用 `ToolCallStatus` | `PROPOSED → muted`；`PENDING_APPROVAL → warn`；`APPROVED → primary`；`REJECTED → muted`；`EXECUTING → info`；`SUCCEEDED → ok`；`FAILED → danger`；`CANCELLED → muted` |
| 审计结果 | `SUCCESS 成功 → ok`；`FAILED 失败 → danger`；`DENIED 拒绝 → warn` |

> 说明：问题状态中文统一用 `已回复 · 待确认`（带间隔号），与 `A.STATUS_LABEL` 口径一致；`CONFIRMED/RESOLVED/REOPENED/PARTIAL` 在 P0 只作为样例数据或 P1 透出，不提供操作入口。

#### 2.2.6 角色标签与人员姓名色

| 角色 | 枚举 | 角色标签底 | 角色标签字 | 姓名文字色（正文内） | Figma 组件 |
|---|---|---|---|---|---|
| 一线员工 | `FRONTLINE` | `#EBF2FF` | `#174EA6` | `#1D4FBF` | `RoleTag/Frontline` |
| 运维人员 | `OPS` | `#E6F5F5` | `#0B6670` | `#0B6B75` | `RoleTag/Ops` |
| 业务管理人员 | `MANAGER` | `#EFEDFC` | `#4E45B8` | `#5646BE` | `RoleTag/Manager` |
| 系统管理员 | `ADMIN` | `#EEF2F8` | `#3F4C61` | `#3F4C61` | `RoleTag/Admin` |

- 角色标签（RoleTag）：字号 11、行高 1.65、内边距 0 7px、圆角 6px、字重 600；仅用于角色展示（资料卡、账号表、个人菜单），消息流内不再重复展示角色标签（用职位文字）。
- 人员姓名在元信息里加粗着色（`color.person.*`），正文内提及用普通文字，避免花哨。

#### 2.2.7 头像色板与生成规则

- 8 色板（`color.avatar.*`）：`blue #2B6BE4`、`teal #0B6B75`、`violet #5B4BD1`、`amber #9A5B00`、`green #177347`、`rose #B23A5C`、`slate #52627A`、`cyan #15719E`；文字恒为 `#FFFFFF`（字重 600，居首字）。
- 生成规则（沿用原型）：对用户 id / 会话 id 字符串做 `hash = (hash * 31 + charCode) % 9973`，取 `hash % 8` 选色；显示姓名或会话名首字符（`trim().slice(0,1)`）。
- 尺寸：`xs 22`、`sm 28`、`md 38`、`lg 44`、`xl 64`（font-size 10.5 / 11.5 / 14 / 16 / 24）；人员为圆形（radius 999），群聊为圆角方形（radius 10；xs 为 7）。会话列表用 `md 38`，消息流行内用 `sm 28`，侧栏用户块用 `36`（Figma 可取 `lg 44` 的 36 变体或新增 `avatar.user 36`）。

#### 2.2.8 消息与 Agent 专属色

| Token | 值 | 用途 |
|---|---|---|
| `color.message.meFrom` → `color.message.meTo` | `#2B70E8` → `#1B63E0` | 己方消息气泡/用户消息气泡渐变（180°） |
| `color.message.otherBg` | `#F4F6FA` | 对方消息气泡（消息页） |
| `color.message.dateSepBg` | `#E7EDF5` | 日期分隔胶囊 |
| `color.message.anchorBg` / `anchorBorder` | `#F0F5FF` / `#709BEE` | 弹窗定位消息高亮底/边框（+ 3px 左侧主色条） |
| `color.ai.orbFrom` → `orbTo` | `#1B63E0` → `#0E9AA7` | AI 徽标 135° 渐变、AI 入口按钮图标底 |
| `color.bg.aiTint` | `#F1F9F9` | AI 摘要卡/弹窗浅色区域（可选） |
| `color.badge.countBg` | `#C9362B` | 导航角标、@我 胶囊（白字 10.5/700，高 18，圆角 999，2px 白描边） |

#### 2.2.9 对比度检查（WCAG 2.1 AA）

| 前景 / 背景 | 对比度 | 结论 |
|---|---:|---|
| `#182132` on `#FFFFFF` | 16.12:1 | AAA，正文/标题可用 |
| `#3A4658` on `#FFFFFF` | 9.56:1 | AAA |
| `#5B6779` on `#FFFFFF` / on `#F2F4F8` / on `#F7F8FA` | 5.74 / 5.21 / 5.40:1 | AA，辅助文字/元信息可用 |
| `#1B63E0` on `#FFFFFF` / 白字 on `#1B63E0` | 5.37:1 | AA，主按钮/链接可用 |
| `#174EA6` on `#EBF2FF` | 6.98:1 | AA，primary 标签可用 |
| `#0B6670` on `#E6F5F5` | 5.95:1 | AA，AI 标签可用 |
| `#146643` on `#E7F5EE`；`#855000` on `#FDF2DF`；`#A8342A` on `#FCECEA`；`#12588F` on `#E8F2FB`；`#4E45B8` on `#EFEDFC`；`#4F5B6E` on `#EEF1F6` | 6.21 / 6.02 / 5.75 / 6.57 / 6.34 / 6.07:1 | AA |
| 白字 on `#C0392B`（危险实心按钮） | 5.44:1 | AA |
| 白字 on `#1D283A`（Toast） | 14.82:1 | AAA |
| `#7C8899` on `#FFFFFF` / on `#F2F4F8` | 3.60 / 3.27:1 | 未达 AA：**仅用于 placeholder 与纯装饰**，禁止承担正文/必要说明 |

> 新增约束：`color.text.placeholder` 不可用于标签、提示语、表格内容；需要辅助文字时用 `color.text.tertiary`。

### 2.3 字体与排版

#### 2.3.1 字体族

| Token | 值 | 用途 |
|---|---|---|
| `font.family.sans` | `"Microsoft YaHei", "PingFang SC", "Segoe UI", system-ui, -apple-system, sans-serif` | 全部界面文字（Windows 优先微软雅黑，macOS 苹方） |
| `font.family.mono` | `"Consolas", "SFMono-Regular", ui-monospace, monospace` | 业务编号（YS-1102、Q-101、TASK-031、MA000803）、Tool 名、traceId、代码块、数字对齐场景可选 |

数字、时间、计数统一开启 `font-variant-numeric: tabular-nums`。中英文/数字之间不额外加空格；`@` 提及写作 `@张三`（无空格）。

#### 2.3.2 文本样式（Figma Text Styles，与 `type.*` 对应）

| Token / Figma 样式名 | 字号 / 行高 / 字重 | 颜色 | 使用场景 |
|---|---|---|---|
| `type.detailTitle` · `Type/Detail Title` | 22 / 1.35 / 600 | `color.text.primary` | 事件详情标题（长标题最多 2 行） |
| `type.pageTitle` · `Type/Page Title` | 20 / 1.3 / 600 | `color.text.primary` | 页面主标题（工作台侧栏标题 17/600 可用 17 变体；后台 h2 19 可用 19 变体） |
| `type.sectionTitle` · `Type/Section Title` | 16 / 1.4 / 600 | `color.text.primary` | 详情分区标题、当前进展摘要、登录卡片标题（24 为特例） |
| `type.cardTitle` · `Type/Card Title` | 14 / 1.45 / 600 | `color.text.primary` | 卡片标题、弹窗区块标题、Agent 卡片头部 |
| `type.body` · `Type/Body` | 14 / 1.6 / 400 | `color.text.primary` | 正文默认（会话标题 15/600、列表行标题 15/600 为局部变体） |
| `type.bodyStrong` · `Type/Body Strong` | 14 / 1.6 / 600 | `color.text.primary` | 正文强调、关键字段值、标签名 |
| `type.bodySm` · `Type/Body Sm` | 13 / 1.6 / 400 | `color.text.primary` 或 `secondary` | 列表摘要、说明文字、表单辅助 |
| `type.answer` · `Type/Answer` | 14 / 1.75 / 400 | `color.text.primary` | Agent 回答正文、长文阅读（段落间距 8px，列表项间距 4px） |
| `type.table` · `Type/Table` | 12.5 / 1.55 / 400 | `color.text.secondary` | 表格正文 |
| `type.tableHead` · `Type/Table Head` | 11.5 / 1.5 / 600 | `color.text.tertiary` | 表头、列标题 |
| `type.meta` · `Type/Meta` | 12 / 1.55 / 400 | `color.text.tertiary` | 时间、计数、辅助元信息、回复摘要 |
| `type.caption` · `Type/Caption` | 11.5 / 1.5 / 500 | `color.text.tertiary` | 角标说明、Tool 参数摘要标签、分区计数 |
| `type.tag` · `Type/Tag` | 11.5 / 1.1 / 500 | 见 tone | 标签、胶囊 |
| `type.button` · `Type/Button` | 13 / 1.2 / 500 | 随 variant | 默认按钮文字（small 按钮为 12/1.2/500；大按钮 14/600） |
| `type.code` · `Type/Code` | 12 / 1.5 / 400 / mono | `color.text.tertiary` | 消息编号、事件编号、traceId（正文引用为 11.5） |
| `type.metric` · `Type/Metric` | 19 / 1.2 / 700 / tnum | `color.text.primary` | 后台统计数字、列表计数（P1 指标 34/1.12/700 为 `type.kpi`） |

字号梯度（px）：11（极少，仅徽标小字）→ 11.5（标签/说明）→ 12（元信息）→ 12.5（表格）→ 13（按钮/次级正文）→ 13.5（消息正文/列表摘要）→ 14（正文）→ 15（列表行标题/弹窗标题）→ 16（分区标题）→ 18–20（页面标题）→ 22（详情标题）→ 24（登录标题）→ 28（空态图标）→ 34（P1 KPI）。**不使用 800/900 字重与斜体**；正文不用全大写。

#### 2.3.3 排版规则

| 规则 | 说明 |
|---|---|
| 标题截断 | 页面/详情标题最多 2 行，超出省略号并在 hover 显示完整 title；列表行标题单行省略（行内代码不截断） |
| 正文换行 | 长文本（回复草稿、消息正文、Agent 回答、审计摘要）`white-space: pre-wrap; overflow-wrap: anywhere`，保留用户换行 |
| 摘要/摘要截断 | 列表摘要最多 2 行（`-webkit-line-clamp: 2`）；会话列表最后消息单行（约 30 字）；证据摘要单行 48–60 字并保留原文 tooltip |
| 单行元信息 | 行内元信息（作者/时间/编号）不换行；空间不足时编号优先保留、职位可隐藏 |
| 时间格式 | 消息流/会话列表同一天显示 `HH:mm`，跨天 `MM-DD HH:mm`；工作台证据时间 `MM-DD HH:mm`；详情/弹窗/审计/模型更新时间 `YYYY-MM-DD HH:mm`（审计精确到秒 `YYYY-MM-DD HH:mm:ss`）。全站使用 24 小时制，由服务端时间格式化后展示（BR-11） |
| 编号格式 | 业务编号保持大写与连字符：`YS-1102`、`Q-101`、`TASK-031`、`MA000803`、`SK-1`；编号用 `type.code`，可点击时用 `EvidenceRef` 组件（§5） |
| 空值 | 表格/资料卡空值统一 `—`（em dash），不写“无/暂无/N/A”混用；空态说明另起 |

### 2.4 间距、布局与尺寸

#### 2.4.1 间距刻度

| Token | 值 | 典型用途 |
|---|---:|---|
| `space.2` | 2px | 图标与角标微调、相邻标签内间距 |
| `space.4` | 4px | 图标与文字（紧凑）、标签内元素间距 |
| `space.6` | 6px | 图标与文字默认间距、按钮组内间距、标签组间距 |
| `space.8` | 8px | 表单标签与控件、区块内小间距、按钮组 |
| `space.10` | 10px | 卡片头部与内容、会话项内距、侧栏菜单项水平内距 |
| `space.12` | 12px | 卡片之间、分区之间、表单列间距、弹窗底栏按钮间距 |
| `space.14` | 14px | 列表行内距（弹窗头部/消息气泡内距） |
| `space.16` | 16px | 卡片内边距、页面水平内边距（紧凑）、列表行水平内距 |
| `space.18` | 18px | 页面/详情/后台卡片水平内边距、弹窗头/体水平内距 |
| `space.20` | 20px | 工作台列表行水平内距、详情标题区间距 |
| `space.24` | 24px | 大区块间距、弹窗宽屏内边距 |
| `space.28` | 28px | 页面底部留白（紧凑） |
| `space.32` | 32px | 登录卡片内边距、大空态上下留白 |
| `space.40` | 40px | 登录页左右留白、空态 |
| `space.48` | 48px | 空态垂直留白 |
| `space.64` | 64px | 登录/空态大留白 |

**语义间距约定**

| 场景 | 取值 |
|---|---|
| 页面（工作台主列/后台）水平内边距 | 桌面 `space.18`，详情 `space.22`，紧凑 `space.12` |
| 工作台列表行 / 详情 | 行内距 `space.16 space.20`；详情内距 `space.18 space.22 space.48` |
| 卡片内边距 | 常规 `space.16`；后台卡片 `space.16 space.18`；紧凑 `space.12` |
| 表单字段垂直间距 | `space.12`（字段内 label→control→hint 各 `space.6`/`space.4`） |
| 消息气泡 | 内距 `space.8 space.11`；气泡间距 `space.10`；行最大宽 `min(78%, 620px)` |
| Agent 回答卡片 | 内距 `space.12 space.14`；消息间距 `space.14`；回答段落间距 `space.8` |

#### 2.4.2 布局尺寸

| Token | 值 | 说明 |
|---|---:|---|
| `layout.rail.width` | 212px | 主导航侧栏宽度（桌面）；右侧主区 `margin-left: 212px` |
| `layout.rail.collapsed` | 72px | 窄屏（768–1023）图标侧栏宽度 |
| `layout.rail.mobileBottom` | 62px | <768 底部导航高度（参考原型 ≤900 规则） |
| `layout.rail.item` / `size.rail.item` | 42px | 侧栏导航项高度（圆角 9，内距 9×12） |
| `layout.workbenchSide` | 224px | 工作台二级侧栏（分类） |
| `layout.directorySide` | 236px | 通讯录部门侧栏 |
| `layout.adminNav` | 212px | 系统管理页内 tab 栏（桌面固定，≤1120 转顶部横向） |
| `layout.msgListMin` / `Max` | 240px / 310px | 消息会话列表宽度（`clamp(240px, 20vw, 310px)`） |
| `layout.pageHeadMinHeight` | 54px | 页头（如使用）最小高度，内距 9×18 |
| `layout.readingMax` | 860px | Agent 回答/对话文本阅读最大宽度（弹窗内 860−232 历史栏时自然收窄） |
| `layout.formMax` | 1120px | 后台/设置表单区域最大宽度（超宽屏不拉伸输入框） |
| `layout.historyMaxWidth` | 330px | 会话信息弹层宽度 |
| `layout.sectionGap` | 12px | 卡片/分区垂直间距 |

**弹窗尺寸规范（`size.modal.*`）**

| 画板/场景 | Token | 宽 | 高度 | 说明 |
|---|---|---|---|---|
| 轻量确认（停用账号、删除会话、停用 Skill） | `size.modal.xs` | 420px | 自适应 | 标题 + 说明 + 取消/危险或主操作 |
| 标准弹窗（个人待办、资料卡、角色修改、新建/编辑 Skill） | `size.modal.sm` | 580px（Skill 表单可用 680） | 自适应，最大 88dvh | 头/体/底三段；`md 680` 用于 Skill 表单 |
| 来源消息弹层 `SourceMessageModal` | `size.modal.source` | 720px | min(82dvh, 760px) | 见 §4.4.6；可叠在 Agent 弹窗之上（z 105） |
| Agent 全局弹窗 | `size.modal.agent` | `min(860px, calc(100vw - 48px))` | `min(86dvh, 820px)` | 见 §4.8 |
| 会话弹窗 `ChatModal` | `size.modal.lg` | 880px | min(92dvh, 940px) | 见 §4.6 |
| 宽弹窗（通用 wide） | `size.modal.xl` | 940px | 自适应 | 保留给 P1/扩展，不用于 P0 主流程 |
| 遮罩内边距 | — | 顶部 40，水平 16（紧凑 16×10） | — | 弹窗垂直居中（会话弹窗/Agent）或顶部对齐（长表单） |

**各页面布局区域一览（1440 基准）**

| 页面 | 侧栏 | 二级侧栏/辅助栏 | 主区 | 备注 |
|---|---|---|---|---|
| 登录页 | 无 | 无 | 左侧品牌区约 44%（`min(560px, 44vw)`）+ 右侧登录卡片 400px 居中 | <900 品牌区收为顶部品牌条 |
| 工作台列表 | 212px | 224px 分类侧栏 | 搜索顶栏 42px 高 + 列表行 + 分页栏 | 列表行高约 96–104px（2–3 行信息） |
| 事件详情 | 212px | 224px 分类侧栏（点击分类返回列表） | 单列最大 980px（在剩余宽度内左对齐，超宽屏不铺满到难以阅读）：头部 → 进展块 → 回复与协作卡 → 四个分区 | 详情内边距 18×22×48 |
| 消息页 | 212px | 会话列表 240–310px | 会话区（头部 60px + 消息流 + 输入区 68–100px） | 整页 `height: 100vh`，内部滚动（无页面级页头） |
| 通讯录 | 212px | 部门/群聊侧栏 236px | 搜索栏（sticky 54px）+ 人员/群聊列表 | 整页 `min-height: 100vh` 白底 |
| 系统管理 | 212px | 页内 tab 栏 212px | 页头 + 内容区（统计卡/卡片，最大 1120px 的表单区） | 外层 `color.bg.page`，白卡片 |
| P1 占位 | 212px | 无 | 居中占位卡（640px） | 见 §4.10 |

#### 2.4.3 圆角

| Token | 值 | 用途 |
|---|---:|---|
| `radius.xs` | 6px | 编号 chip、状态小标签内块、引用块、kbd |
| `radius.sm` | 8px | 按钮（md）、输入框、下拉、Tool 代码 chip、证据引用块 |
| `radius.md` | 10px | 搜索框、次级卡片、会话项、进度块、统计小块、组织项 |
| `radius.lg` | 12px | 卡片（通用）、问题卡片、弹窗内容块、会话弹窗/通用弹窗（原型 14 例外见下） |
| `radius.xl` | 14px | 弹窗（通用/会话弹窗）、后台卡片、Tab 容器、登录卡片 |
| `radius.2xl` | 18px | Agent 输入区（聚焦大输入框） |
| `radius.pill` | 999px | 标签、角标、Toast、滤镜 chip、按钮胶囊（AI 入口/发送） |
| 语义 `radius.semantic.*` | 见右列 | `agentModal` 16px；`buttonSm` 7px；`cite` 6px；头像圆形（群头像 10px）；消息气泡 `4 12 12 12`（己方镜像 `12 4 12 12`）；AI/用户气泡 `13 4 13 13` |

#### 2.4.4 控件尺寸

| 控件 | 尺寸（高） | 水平内距/其它 | Token |
|---|---|---|---|
| 按钮 md（默认） | 34px | 0 12px，圆角 8，字号 13/500，图标 15–16 | `size.button.md` |
| 按钮 sm | 28px | 0 9px，圆角 7，字号 12/500，图标 13–14 | `size.button.sm` |
| 按钮 lg | 40px | 0 16px，圆角 8–10，字号 14/600（登录、Agent 确认） | `size.button.lg` |
| 输入框（后台表单/登录） | 38px | 内距 0 11px（文本域除外），字号 13 | `size.input.height` |
| 输入框（消息/详情文本域） | min 46px（消息）/ 60px（Agent） | 内距 8×10；最大 140 / 168 | `size.textarea.*` |
| 下拉 Select | 34px（后台表单 38px） | 内距 0 8px，字号 12.5 | `size.select.height` |
| 搜索框 | 34px（工作台 42px，后台 36–38px） | 图标 15–16 + 8 间距 | `size.search.*` |
| 图标按钮 | 30px（弹窗内最小 34px；触控 40px） | 圆角 8 | `size.iconButton.*` |
| 开关 Switch | 38×22px，滑块 18px | 开：`color.brand.primary`；关：`#CBD5E3` | `size.switch.*` |
| 标签 Tag | 21px | 内距 0 8px，字号 11.5/500 | `size.tag.height` |
| 胶囊 Chip | 26px（筛选 25px） | 内距 0 9px，字号 11.5 | `size.chip.*` |
| 头像 | 22 / 28 / 38 / 44 / 64 | 见 §2.2.7 | `size.avatar.*` |
| 触控降级 | 所有可点控件 ≥40px；small 按钮 ≥36px；标签式 chip ≥34px | 仅 <1024 生效（参考原型 ≤900 规则） | `size.control.touch` |

#### 2.4.5 表格、分页与列表

| 项 | 规范 |
|---|---|
| 表格（`Table`） | 宽 100%，`border-collapse`；表头高 36px，字号 11.5/600 `color.text.tertiary`，底 `color.bg.tableHead`，下边框 `color.border.default`；单元格垂直居中，内距 8px，行高 42px（紧凑 36），行间线 `color.border.subtle`；行 hover `#FAFCFF`；外框 `tblwrap` 横向滚动，无斑马纹 |
| 单元格内容 | 正文 12.5px `color.text.secondary`；强调（姓名/关键值）600 `color.text.primary`；编号列等宽 12px；时间列等宽不换行；摘要列最大宽 240–320px 两行截断；操作列右对齐或左对齐固定 |
| 空表格 | 不出表头 + 空行，而用 `Empty` 组件替换整表（带操作按钮，见 §5） |
| 分页（`Pagination`） | 高 32px 按钮（最小宽 32）；页码当前页 `primary` 实底白字；上一页/下一页在边界禁用；左侧文案「共 N 条 · 每页 M 条 · 第 x / y 页」；页码 >7 个时用省略号（`1 … 4 5 6 … 12`） |
| 工作台分页 | 每页 6 条（`dataLimits.workbenchPageSize`），条数固定，无 page-size 选择器（原型口径） |
| 后台分页 | 用户表每页 20；Skill 列表 20；审计日志每页 20（可选 20/50，`dataLimits.auditPageSizeOptions`） |
| 工作台列表行 | 全宽按钮行，内距 16×20，底边框 `color.border.subtle`；网格 `minmax(0,1fr) minmax(140px, 18%) 16px`（箭头）；hover `color.bg.hoverRow`；信息三行（标题+编号+标签 / 摘要 / 下一步）；右侧元信息两行（责任人 / 证据时间） |
| 问题/任务/证据记录 | 垂直列表；记录内距 11–12px 0；记录间 1px `color.border.default` 分隔；操作链接 12.5px `color.text.link` |

#### 2.4.6 断点与响应式降级

| Token | 值 | 语义 |
|---|---:|---|
| `breakpoint.wide` | 1440px | 设计基准（Figma 画板 1440×900） |
| `breakpoint.desktop` | 1280px | 标准桌面下限 |
| `breakpoint.compact` | 1024px | 紧凑桌面下限；**P0 适配验收线** |
| `breakpoint.tablet` | 900px | 原型移动断点参考（底部导航） |
| `breakpoint.narrow` | 768px | 窄屏/单列 |
| `breakpoint.mobile` | 520px | 手机小屏参考 |

| 页面/区域 | 标准桌面 ≥1280（1440 基准） | 紧凑桌面 1024–1279 | 窄屏 768–1023 | 最小可用 <768 |
|---|---|---|---|---|
| 主导航 | 212px 完整侧栏 | 同左 | 72px 图标栏（仅图标+角标+头像，hover/长按显示名称；品牌只留 logo） | 底部 62px 导航（参考原型 ≤900），用户头像悬浮右上 |
| 工作台列表 | 224px 分类侧栏 + 主列 | 同左；列表行 meta 宽 140px | 分类侧栏转顶部横向 chip 条（3 项 + 计数），主列单列，行内右侧 meta 移到第三行 | 单列，分页简化（上一页/页码/下一页） |
| 事件详情 | 224px 侧栏 + 单列内容（最大 980px） | 同左 | 分类条收起（可点「‹ 工作台」返回）；回复区两列字段转单列；分区操作按钮换行 | 单列；标题 19px；Agent 按钮全宽 |
| 消息页 | 列表 240–310px + 会话区 | 列表 240px + 会话区 | 列表 240px + 会话区；或按视图切换（见下） | 单视图：默认会话列表；点会话进入会话区，左上返回按钮 |
| 会话弹窗 | 880px 居中；消息卡片式 | 同左 | 全屏 100dvh（无圆角）；输入区自适应 | 全屏；工具栏换行 |
| 通讯录 | 236px 部门侧栏 + 人员 5 列表格（含直属主管） | 隐藏「直属主管」列（4 列） | 侧栏转顶部横向部门 chip；人员行两行卡片式（姓名+操作 / 岗位·部门·主管） | 同窄屏；操作按钮仅图标+短文案 |
| 系统管理 | 212px tab 栏 + 内容；表单 6 列网格 | 同左；统计卡 4 列保持 | tab 栏转顶部横向换行；表单 4 列→2 列（w6 通栏、w3 半栏、w2 三分之一）；统计卡 2 列；表格横向滚动 | 单列表单；卡片内边距 12px；弹窗近全屏 |
| Agent 弹窗 | 860px；历史栏（232px）展开时内嵌左侧 | 同左；宽度取 `min(860px, 100vw−32px)` | 弹窗占满 `100dvh`；历史栏改为覆盖式抽屉（打开时覆盖对话区，带返回） | 全屏；工具/审批卡片按钮上下排列，主按钮全宽 |
| 登录页 | 左品牌 + 右 400px 卡片 | 同左 | 顶部品牌条 + 卡片居中 | 卡片满宽（内边距 20px） |

### 2.5 阴影、层级与动效

#### 2.5.1 阴影（`shadow.*`）

| Token | 值 | 用途 |
|---|---|---|
| `shadow.xs` | `0 1px 2px rgba(24,33,50,.05)` | 卡片默认轻投影、统计卡、侧栏激活项之外的轻量元素 |
| `shadow.sm` | `0 1px 2px rgba(24,33,50,.04), 0 8px 24px rgba(24,33,50,.05)` | 内容容器投影（原型卡容器） |
| `shadow.pop` | `0 18px 44px rgba(15,23,42,.18)` | 会话信息弹层、下拉面板、气泡浮层 |
| `shadow.popSoft` | `0 18px 44px rgba(24,33,50,.16)` | 轻量浮层（可选） |
| `shadow.modal` | `0 24px 60px rgba(15,23,42,.25)` | 通用弹窗、资料卡、确认弹窗 |
| `shadow.agent` | `0 28px 70px rgba(15,23,42,.30)`（新增） | Agent 全局弹窗（强调浮动层级） |
| `shadow.toast` | `0 12px 30px rgba(15,23,42,.28)` | Toast |
| `shadow.buttonPrimary` | `0 2px 6px rgba(27,99,224,.22)` | primary 按钮 |
| `shadow.buttonDanger` | `0 2px 6px rgba(192,57,43,.22)` | danger 按钮 |
| `shadow.railActive` | `0 2px 8px rgba(27,99,224,.14)` | 侧栏激活项 |
| `shadow.composer` | `0 10px 32px rgba(24,33,50,.08)` | Agent 大输入区聚焦态（可选） |
| `shadow.agentButton` | `0 4px 12px rgba(14,124,134,.20)`（新增） | 侧栏「AI 助手」入口 hover/激活 |

#### 2.5.2 层级（`zIndex.*`）

| Token | 值 | 覆盖对象 |
|---|---:|---|
| `zIndex.nav` | 60 | 主导航侧栏、顶部固定条 |
| `zIndex.dropdown` | 80 | 下拉菜单、用户菜单、会话信息弹层、@ 候选浮层、筛选下拉 |
| `zIndex.agent` | 95 | Agent 全局弹窗 |
| `zIndex.modal` | 100 | 通用弹窗（Modal、ChatModal、个人待办、来源消息、确认弹窗） |
| `zIndex.nested` | 105 | 叠在 Agent 弹窗之上的 `SourceMessageModal`；叠在会话弹窗上的轻确认 |
| `zIndex.confirm` | 110 | 嵌套确认对话框（如在已打开弹窗上确认取消/删除） |
| `zIndex.toast` | 120 | Toast（全局最高，不被任何层遮挡） |

> 规则：同一时刻最多一个 `zIndex.modal` 主弹窗（嵌套关系见上）；关闭上层后焦点归还给触发元素或原弹窗。

#### 2.5.3 动效（`motion.*`）

| Token | 值 | 用途 |
|---|---|---|
| `motion.duration.fast` | 150ms | hover/颜色/边框过渡、Tab 切换 |
| `motion.duration.base` | 180ms | 开关滑块、下拉展开、折叠、按钮按下（translateY 0.5px） |
| `motion.duration.slow` | 240ms | 弹窗/抽屉进出（透明 + 轻微上移 8px） |
| `motion.easing.standard` | `ease` | 默认过渡 |
| `motion.easing.enter` | `cubic-bezier(0.2, 0.8, 0.2, 1)` | 弹窗、浮层进入 |
| `motion.easing.exit` | `ease-in` | 浮层退出 |
| `motion.duration.toast` | 2800ms | Toast 停留（与原型一致） |

- 骨架屏微光循环 1.4s；流式输出的光标闪烁 1s（仅文本生成时）。
- `prefers-reduced-motion: reduce` 时取消位移/缩放，仅保留即时显示。

### 2.6 图标

| 项 | 规范 |
|---|---|
| 风格 | 线性图标，24×24 网格，`stroke-width: 1.7`，`stroke-linecap/linejoin: round`，`fill: none`，`currentColor`；填充仅用于极少数状态（如 AI 徽标内的星形） |
| 尺寸 | 13/14/15/16 用于按钮、标签、元信息；17/18 用于导航/输入前置；20/22 用于主导航；26/28 用于空态/无权限 |
| 来源 | 使用正式前端已有图标组件；新增图标按同规格绘制，第三方资源遵守许可与依赖评审规则 |
| Figma 组织 | 页面 `01 Foundations` 内建 `Icons` 组件集：`Icon/<name>`，属性 `size`（13/14/15/16/17/18/20/22/26/28）、`color` 绑定文字色；命名与下表一致 |

**原型已有图标（保留）**：`work, msgs, ai, contacts, review, dash, admin, search, bell, plus, send, close, chev, arrowl, arrowr, refresh, download, doc, copy, check, checkc, alert, clock, users, building, more, shield, db, cpu, edit, trash, info, lock, eye, play, link, target, brain, puzzle, folder, flag, layer, scale`。

**正式版新增图标（新增）**

| 名称 | 形态建议 | 使用位置 |
|---|---|---|
| `stop` | 圆角实心方块（10×10 内嵌） | Agent 运行中「停止生成」 |
| `history` | 时钟 + 逆时针箭头（Lucide `history`） | Agent 弹窗历史会话开关/列表头 |
| `panelLeft` | 左侧栏示意框 | 历史会话面板收起 |
| `wrench` | 扳手（Lucide `wrench`） | 执行过程·Tool 调用步骤 |
| `messagesquareplus` | 消息框 + 加号 | Agent「新建对话」（可与 `plus` 二选一，统一用 `plus` + 文案「新建对话」） |
| `filter` | 漏斗 | 审计日志筛选区（可选） |
| `external` | 方框右上箭头 | 「打开会话」「在工作台查看」 |
| `logout` | 门 + 箭头 | 用户菜单·退出登录 |
| `spark` | 四角星（同 `ai` 局部） | 输入区提示/技能标签（仅装饰，不单独作按钮） |
| `chevup` | 与 `chev` 镜像 | 折叠面板收起态 |

### 2.7 通用组件视觉口径（详细清单见 §5）

#### 2.7.1 按钮（Button）

| Variant | 默认 | Hover | Active | Disabled |
|---|---|---|---|---|
| `primary` | 底 `color.brand.primary`，字白，边框同色，`shadow.buttonPrimary` | 底 `color.brand.primaryHover` | `translateY(0.5px)` | 整钮 `opacity 0.5`，`cursor: not-allowed`，无阴影 |
| `default` | 底 `#FFFFFF`，字 `#2B3648`，边框 `color.border.default` | 底 `color.bg.hover`，边框 `color.border.strong` | 同左 | `opacity 0.5` |
| `soft` | 底 `color.brand.primarySoft`，无边框，字 `color.brand.primary` | 底 `#DCE8FF` | 同左 | `opacity 0.5` |
| `ai` | 底 `color.ai.soft`，边框 `#CBE7E8`，字 `color.ai.hover`，600 字重 | 底 `#D8EEEF`，边框 `#B5DEE1` | 同左 | `opacity 0.5` |
| `ghost` | 透明无边框，字 `#4A566B` | 底 `#EEF2F8`，字 `color.text.primary` | 同左 | `opacity 0.5` |
| `danger` | 底 `#C0392B`，字白，`shadow.buttonDanger` | 底 `#A93226` | 同左 | `opacity 0.5` |
| `danger-ghost` | 底白，边框 `#EBC4BE`，字 `color.status.danger.base` | 底 `#FDF3F2`，边框 `#DDA69E` | 同左 | `opacity 0.5` |
| `link`（文字按钮） | 无底无框，字 `color.brand.primary`，12.5px | 下划线 | — | 字 `color.text.disabled`，无下划线 |

- 尺寸：`sm 28 / md 34 / lg 40`（令牌 `size.button.*`）；图标在左或右，与文字间距 4–6px；按钮内不换行。
- **Loading（新增）**：左侧 14px 旋转环（currentColor 30% 底 + 顶弧），文案改为进行时（「发送中…」/「登录中…」/「测试中…」/「保存中…」），保持原宽度（`min-width` 取原按钮宽），并 `aria-busy="true"` + 禁用重复点击。
- **快捷键提示**：按钮内不放 kbd；快捷键写在输入框旁的小字或 tooltip。
- 主操作唯一：同一卡片/表单底栏只有一个 `primary`；危险操作使用 `danger` 或 `danger-ghost` 并配确认弹窗。

#### 2.7.2 表单控件

| 控件 | 默认 | Hover | Focus | Error | Disabled / Readonly |
|---|---|---|---|---|---|
| Input | 高 38，白底，边框 `line`，圆角 8，内距 0 11，13px | 边框 `border.strong` | 边框 `brand.primary` + 3px `focus.ringSoft` | 边框 `status.danger.base` + 下方 12px 红色说明 + `aria-invalid` | Disabled：底 `bg.disabled`，字 `text.disabled`；Readonly：无底变化，字 `text.secondary`，不可编辑 |
| Textarea | 同 Input，内距 8×10，`resize: vertical`，行高 1.6 | 同左 | 同左 | 同左 | 同左 |
| Select | 高 34（表单 38），右侧 chevron 14px，内距 0 8（左）0 28（右） | 同 Input | 同 Input | 同 Input | 同左；占位项置灰不可选 |
| 搜索框 | 左图标 15 + 8 间距，占位符 `text.placeholder`；可带清空 × 按钮 | 同 Input | 白底 + primary 边框 + ring（工作台 `bg.search → bg.input`） | 不适用 | 只读可复制 |
| Switch | 38×22，关 `#CBD5E3`，开 `brand.primary`，滑块 18px 白色 | 滑块阴影略增强 | 2px primary outline offset 2 | — | `opacity 0.5` |
| Checkbox / Radio | 14–16px，`accent-color: brand.primary`；26px 行高可点区域，label 13px | — | 同左 | — | `opacity 0.5` |

- 字段结构（`Field`）：`Label`（12–13px `#4A566B`，必填项加红色 `*` 并在读屏 `aria-required` 标注）+ 控件 + `Hint`（11.5px `text.placeholder`，仅说明格式/范围/安全提示）+ `Error`（12px `danger`，优先替换 Hint）。后台表单字段间距 12×14（`frm-grid` 6 列栅格：`w6` 通栏、`w3` 半栏、`w2` 三分之一）。
- 输入内容过长：显示计数 `N/limit`，超限时计数变 `danger` 且禁用提交。

#### 2.7.3 卡片与内嵌块

| 类型 | 规格 |
|---|---|
| 通用卡片 `Card` | 白底，1px `border.default`，圆角 12，内距 16，`shadow.xs` |
| 后台卡片 `Card/Admin` | 白底，1px `border.default`，圆角 14，内距 16×18，`shadow.xs`；头部（标题 14.5/600 + 说明 12 + 右侧操作）下距 12 |
| 信息块 `Banner` | 圆角 8–10，内距 9–12；`info`：底 `bg.infoTint`（#F0F6FF）；`warn`：底 `#FFF5DF`，字 `#905416`；`danger`：底 `#FCECEA`，字 `status.danger.base`，边框 `#F1C9C4`；`ai`：底 `aiTint`，边框 `border.ai`；`neutral`：底 `#F7F9FC`，边框 `border.subtle` |
| 问题文本块 | 底 `#F8FAFD`，圆角 8，内距 7×9，字号 13.5/1.65，可带前缀小标签（`问题` primary 底 11/700 圆角 5） |
| 当前进展块 | 底 `bg.infoTint`，圆角 10，内距 14×16；标签行：`当前进展`（`brand.primary` 600）+ 证据时间 + 证据 chips；摘要 16/1.55/600；下方 `下一步`、`责任人` 两行（标签 600 primary，内容 14） |

#### 2.7.4 标签、胶囊与角标

| 组件 | 规格 | 说明 |
|---|---|---|
| `Tag` | 高 21，圆角 999，内距 0 8，11.5/500，7 个 tone（§2.2.5） | 只表达状态/分类，不用于可点击操作 |
| `RoleTag` | 高约 19，圆角 6，内距 0 7，11/600，4 种角色色 | 角色标识 |
| `Chip`（可点击） | 高 26，圆角 999，底 `#F1F5FA` 字 `#41506A`，11.5px；hover 底 `primarySoft` 字 `primary`；选中底 `primarySoft`、字 `primary`、边框 `#C4D6F5`、600 | 成员、共同群聊、快捷追问等 |
| 筛选 chip（会话/工作台） | 高 25，底 `#EDF1F7`，字 `#4A566B`，11.5；选中：底 `brand.primary` 字白；计数 `em` 10.5 opacity .78 | 全部/群聊/单聊/@我 |
| `Badge`（计数） | 高 18，最小宽 18，内距 0 5，圆角 999，底 `#C9362B`，白字 10.5/700；侧栏角标可带 2px 白描边；>99 显示 `99+` | 仅计数，不表达状态 |
| `@我` 标记 | 同 Badge，文案固定「@我」 | 会话项、消息元信息内 |
| `Kbd` | 11px，内距 1×5，边框 `line`，底 `#F7F9FC`，圆角 5，字 `text.tertiary` | 仅提示快捷键（Ctrl K、Ctrl Enter、Enter） |

#### 2.7.5 弹窗（Modal）解剖

```
┌──────────────────────────────────────────────┐  mask rgba(15,23,42,.42)  z 100
│ 标题（15.5/600）                      [×]   │  header：内距 14×18，底线 border.default
├──────────────────────────────────────────────┤
│ 内容区（16×18；超出 max-height 时内部滚动）  │  body
├──────────────────────────────────────────────┤
│                          [次按钮] [主按钮]   │  footer：内距 12×18，顶线，底 bg.footer
└──────────────────────────────────────────────┘
```

- 容器：白底，圆角 14（Agent 16），`shadow.modal`（Agent `shadow.agent`），宽按 §2.4.2；最大高度 `min(88dvh, …)`，body 超出滚动，header/footer 固定。
- 打开：遮罩淡入 180ms + 弹窗上移 8px → 0；关闭：反向 150ms。打开时 `body` 禁止滚动（`overflow: hidden`）。
- 焦点：打开后焦点落在「关闭」按钮或首个输入框（表单弹窗聚焦第一个输入框；确认弹窗聚焦「取消」）；Tab 在弹窗内循环；`Esc` 关闭（确认/危险操作弹窗与 Agent 运行中的「停止确认」除外，Esc 仅对可关闭弹窗生效）；关闭后焦点归还触发按钮。
- 遮罩点击：信息类/表单类弹窗点击遮罩关闭；**确认类、危险操作类、表单有未保存修改时点击遮罩不关闭**（可抖动提示或无操作）。Agent 弹窗点击遮罩不关闭（避免误触打断生成），仅 × 或 Esc（运行中 Esc 需先停止或提示）。
- 同一时刻仅一个主弹窗；嵌套规则见 §2.5.2。

#### 2.7.6 Toast

- 位置：底部居中，`bottom: 30px`（窄屏 `bottom: 84px` 避开底部导航）；深色胶囊底 `#1D283A`，白字 13px，内距 9×18，圆角 999，`shadow.toast`，最大宽 `min(560px, 90vw)`，居中换行。
- 时长 2800ms；同一时刻仅显示一条，新 Toast 替换旧内容并重置计时；`role="status" aria-live="polite"`。
- 只用于结果反馈（成功/轻提示）；错误优先使用就地错误（字段/弹窗内 banner），Toast 用于全局性失败兜底。

#### 2.7.7 Tab、分段与下拉面板

| 组件 | 规格 |
|---|---|
| 分段控件 `Segmented` / `Tabs` | 容器底 `#E8EDF5`，内距 3，圆角 10；项高 28–32，内距 6×16，13px，字 `#4A566B`；选中：白底、字 `brand.primary`、600、轻投影 `0 1px 3px rgba(24,33,50,.1)` |
| 后台 Tab 栏（竖向） | 宽 212px；项高 38，内距 9×10，圆角 9，13px，字 `text.secondary`，图标 17；hover 底 `#F1F5FA`；选中底 `primarySoft` 字 `primary` 600；底部隔离提示 11px |
| 弹层 `Popover`（会话信息、用户菜单、@ 候选） | 白底，边框 `border.default`，圆角 12，`shadow.pop`，内距 12 14；宽 `layout.historyMaxWidth` 330（用户菜单 248，@ 候选 240）；带箭头可省略；点击外部/Esc 关闭并归还焦点 |

#### 2.7.8 证据引用 `EvidenceRef`

| 变体 | 外观 | 交互 |
|---|---|---|
| `EvidenceRef/Cite`（编号引用） | 行内小按钮，最小宽 22、高 22，内距 0 5，圆角 6，底 `bg.cite` `#EAF0F9`，字 `#3C4F6E` 11.5/600；hover 底 `primarySoft` 字 `primary` 边框 `#B9CDF3`；数字按当次回答/上下文中的引用顺序 `[1][2][3]` | 点击打开 `SourceMessageModal` 定位该消息；tooltip 显示「会话名 · 发言人 · 时间 · 消息编号」 |
| `EvidenceRef/Id`（编号标签） | 文本按钮，等宽 11.5px，内距 1×6，圆角 6，底 `#F7F9FD`，边框 `#D9E1EE`，字 `#2B4472`，高约 21；hover 边框 `brand.primary` 字 `primary` | 工作台证据/问题/任务来源编号、审计目标编号（非链接场景用纯文本 code） |
| `EvidenceRef/Plain` | 等宽 12px，`text.tertiary`，无底 | 仅展示不跳转（如弹窗内消息自身编号） |

#### 2.7.9 空态、加载、错误

| 状态 | 规范 |
|---|---|
| `Empty`（标准） | 居中，内距 42×16（页面级 48×16）；上图标容器 52×52 圆角 15 底 `#EEF2F8` 图标 28 `text.tertiary`；标题 16/600 `text.primary`；说明 13px `text.tertiary` 最大宽 520px 行高 1.7；可选主按钮（1 个，`primary` 或 `soft`）。页面级空态置于白底内容区（无外框）。 |
| `Empty/Slim` | 内距 16×8，左对齐，仅一行说明 13px `text.tertiary`（用于分区内小空态，如「暂无进展记录」） |
| `Skeleton`（加载） | 底 `color.bg.skeleton #EEF2F7`，圆角 6，微光 1.4s；**形状贴合真实内容**：列表 3–6 行（每行标题 40% + 摘要 70% + 元信息 20%）、表格 5 行、卡片块；面积不超过真实内容；不使用整页转圈（仅局部刷新按钮用 14px 旋转环） |
| `ErrorState` | 卡片/分区内：底 `#FFF8F7`，边框 `#F1C9C4`，圆角 10，内距 12，左侧 alert 图标 `danger`；标题 13/600「加载失败」+ 说明 12.5（可读原因）；右侧 [重试] `soft sm` 按钮；页面级错误用 `Empty` 版式 + [重试] |
| 行内错误（表单/发送） | 12px `danger` 文本，位于控件下方 4px；发送失败用 banner（`#FCECEA` 底 + 文字 + 可选重试），草稿不丢 |
| 全局兜底 | 路由级加载失败/未捕获异常显示 `Empty` 版式「页面加载失败」+「请刷新重试或返回首页」+ [重新加载]；不白屏 |

---

## 3. 信息架构与角色导航

### 3.1 站点地图

```
[未登录]
└─ /login 登录页（AUTH-01~03）
   └─ 登录成功（按角色落地）
      ├─ 业务用户（一线员工 / 运维人员 / 业务管理人员）
      │   ├─ /work 工作台列表（WB-01~04）──▶ /work/:itemType/:itemId 事件详情（WB-05~12）
      │   │        ├─ 来源消息弹层 SourceMessageModal（z 105）
      │   │        ├─ 会话弹窗 ChatModal（阅读/回复）
      │   │        ├─ 个人待办弹窗 PersonalTodoModal
      │   │        └─ Agent 弹窗（@this，预填「分析当前事件…」）
      │   ├─ /messages 消息页（MSG-01~06）──▶ 会话信息弹层 / Agent 弹窗（AI 总结）
      │   │        └─ 来源消息弹层 ──▶ 会话弹窗（同一套组件）
      │   ├─ /directory 通讯录（DIR-01~04）──▶ 资料卡 ──▶ /messages?cid=
      │   ├─ [AI 助手] 全局 Agent 弹窗（无路由，AG-01~12）
      │   ├─ /review 工作回顾（P1 占位，仅业务管理人员可见，P1-01）
      │   └─ /dashboard 数据看板（P1 占位，仅业务管理人员可见，P1-02）
      └─ 系统管理员
          └─ /admin 系统管理（仅管理员）
              ├─ /admin/users 用户与权限（ADM-01~03）
              ├─ /admin/skills Skill 管理（ADM-04~06）
              ├─ /admin/model 模型配置（ADM-07~09）
              └─ /admin/audit 审计日志（ADM-10~11）
公共：/403 无权限（SHELL-05）、404 未找到、用户菜单 → 退出登录 → /login
```

### 3.2 应用外壳（SHELL-01~05）

**结构（1440 基准）**

```
┌──────────────┬───────────────────────────────────────────────────────────┐
│ 侧栏 212px    │ 主区（页面自带头部/二级侧栏；无全局顶栏）                    │
│ bg #ECF2FA   │                                                           │
│ ┌──────────┐ │  ┌─ 工作台：224px 分类侧栏 + 白底主列                       │
│ │Astra 品牌│ │  ├─ 消息：会话列表 + 会话区（整页 100vh 内部滚动）           │
│ ├──────────┤ │  ├─ 通讯录：236px 部门侧栏 + 白底主列                       │
│ │头像 姓名角色│ │  └─ 系统管理：212px tab 栏 + 画布内容                        │
│ │   角色   ⌄│ │                                                           │
│ ├──────────┤ │                                                           │
│ │▣ 工作台  ➌│ │                                                           │
│ │▣ 消息    @│ │                                                           │
│ │▣ 通讯录   │ │                                                           │
│ │▣ 工作回顾*│ │   * P1 占位（仅业务管理人员可见，灰色标注「规划中」）        │
│ │▣ 数据看板*│ │                                                           │
│ │──────────│ │                                                           │
│ │✦ AI 助手  │ │   ← 全局入口按钮（非路由），打开 Agent 弹窗                 │
│ └──────────┘ │                                                           │
└──────────────┴───────────────────────────────────────────────────────────┘
```

| 区域 | 规格 | 说明 |
|---|---|---|
| 侧栏容器 | 固定左侧，宽 `layout.rail.width` 212px，满高 100vh，底 `color.bg.rail #ECF2FA`，右边框 `color.border.side #D9E3F0`，内距 12×10×10，可纵向滚动 | 窄屏 768–1023 收为 72px 图标栏（仅图标、角标、头像，选中项白底）；<768 转底部 62px 导航 |
| 品牌区 | 高 48px，内距 2×6 下距 6；Logo 28×28 圆角 8 渐变（`color.ai.orbFrom → orbTo`）内白色 `ai` 星形 16px + 字标「Astra」17/700 `text.primary` | 原型无品牌区，**新增**；提供产品识别，不占过多高度 |
| 用户块 | 行排列：头像 36（圆形）+ 姓名 13.5/600 + 角色 11 `text.tertiary` + 右侧 chev（14）；内距 4×6 下距 10，底边框 `rgba(27,99,224,.12)`；hover 底 `rgba(255,255,255,.6)`；整块可点击打开用户菜单 | 替代原型「点击头像切换身份」；不显示“切换身份” |
| 导航列表 | 项高 42，圆角 9，内距 9×12，图标 20 + 间距 10 + 标签 13.5/500；默认字 `#43526B`；hover 底 `rgba(255,255,255,.65)`；选中：白底、字 `brand.primary`、600、`shadow.railActive`；角标右侧（红底白字，见 §2.2.8） | 业务用户顺序：工作台、消息、通讯录、工作回顾（仅 manager）、数据看板（仅 manager）；管理员仅「系统管理」一项 |
| AI 入口 | 位于导航列表底部，与上方项以 1px 分隔线（`rgba(27,99,224,.10)`）隔开；样式：圆角 9，内距 9×12；图标 20（`ai` 星形 + 渐变圆形底 24×24 或直接青色 `ai` 图标）+ 文案「AI 助手」13.5/600 + 右侧 `Kbd` 不显示；默认字 `color.ai.hover`、透明底；hover 底 `color.ai.soft`；弹窗打开时选中态底 `color.ai.soft` 字 `ai.hover` + `shadow.agentButton` | **新增（替代原 AI 导航页）**；仅业务用户可见；点击打开 Agent 弹窗；禁用态：管理员无此入口（不渲染） |
| 底部模型状态 | 移除（原型 `rail-model`） | 「本地规则/模型名」属演示态；模型连通性只在系统管理·模型配置展示 |
| 页面头部 | 各页自带（工作台用侧栏标题 + 搜索顶栏；消息无页头；通讯录侧栏标题；系统管理页头 h2 19/600 + 说明）。P1/错误页复用 `PageHeader`：高 ≥54，白底，底边框，内距 9×18，标题 20/600 + 副标题 12 `text.tertiary` | 不引入全局顶栏，保持原型满屏无顶栏的客户端布局 |

**SHELL-04 用户菜单（Popover）**

- 触发：点击侧栏用户块；`aria-haspopup="menu"`、`aria-expanded`。
- 位置：侧栏右侧紧邻用户块下方（桌面）或头像上方（窄屏），宽 248px，圆角 12，`shadow.pop`，内距 12，底白。
- 内容：顶部（头像 lg 44 + 姓名 15/600 + RoleTag + 部门/岗位 12 `text.tertiary`）；分隔线；信息行「账号 `U011`」（等宽）、「部门 云网运营部」、「角色 一线员工」；分隔线；底部 [退出登录]（`ghost` 全宽，icon `logout` 16，文字 `color.status.danger.base`，hover 底 `#FDF3F2`）。
- 交互：点击外部/Esc 关闭；不设「切换身份」「个人设置」（P1 个人记忆入口不进 P0）。
- 退出：点击即调用退出（前端清除令牌）→ 跳转 `/login`（可带 Toast「已退出登录」）。无二次确认。

**SHELL-05 无权限页 / 404**

| 状态 | 版式 | 文案 | 操作 |
|---|---|---|---|
| 403 无权限 | 主区居中卡片（最大宽 560px，白底/或无底色直接居中）：`empty-ic` 52（lock 28）+ 标题 16/600 + 两行说明 + 按钮组 | 标题「无权访问该页面」；说明「当前账号（{角色}）无权访问此页面。」+ 原因：「系统管理仅对系统管理员开放。」/「工作台、消息与通讯录仅对业务用户开放。」/「数据看板与工作回顾仅对业务管理人员开放。」 | 管理员访问业务页：[前往系统管理] primary；业务访问管理页：[返回工作台] primary；统一附 [退出登录] ghost |
| 404 未找到 | 同上（search/alert 图标） | 「页面不存在」/「链接可能已失效，或地址有误。」 | [返回首页] primary（按角色落地） |
| 会话/事件无权或不存在（内嵌态） | 页面内 `Empty` 版式 | 「无法查看该事件（或会话）」/「内容不存在，或你当前无权查看。」 | [返回工作台/消息] soft |

### 3.3 路由表

| 路由 | 页面 | 画板 | 可访问角色 | 入口与返回 |
|---|---|---|---|---|
| `/login` | 登录页 | AUTH-01~03 | 未登录 | 已登录访问 → 按角色落地页 |
| `/work` | 工作台列表 | WB-01~04 | 一线/运维/业务管理 | 侧栏「工作台」；默认首页；`?filter=mine|other|all&q=&page=` 可与 URL 同步（可选） |
| `/work/:itemType/:itemId` | 事件详情 | WB-05~12 | 业务用户（服务端校验可见性） | 列表行点击；「‹ 返回列表」回到上次分类/搜索/页码；itemType 为 event 或 question，itemId 为数字主键 |
| `/messages` | 消息页 | MSG-01~06 | 一线/运维/业务管理 | 侧栏「消息」；`?cid=` 直达会话；从通讯录「发消息/打开会话」带 cid 跳转 |
| `/directory` | 通讯录 | DIR-01~04 | 一线/运维/业务管理 | 侧栏「通讯录」；`?tab=people|groups&dept=&q=` 可选 |
| `/admin` | 重定向到 `/admin/users` | — | 系统管理员 | 侧栏「系统管理」 |
| `/admin/users` | 用户与权限 | ADM-01~03 | 系统管理员 | 系统管理 tab 1 |
| `/admin/skills` | Skill 管理 | ADM-04~06 | 系统管理员 | 系统管理 tab 2 |
| `/admin/model` | 模型配置 | ADM-07~09 | 系统管理员 | 系统管理 tab 3 |
| `/admin/audit` | 审计日志 | ADM-10~11 | 系统管理员 | 系统管理 tab 4 |
| `/review` | 工作回顾（P1 占位） | P1-01 | 业务管理人员 | 侧栏「工作回顾」（带「规划中」轻标注，假设 A-01） |
| `/dashboard` | 数据看板（P1 占位） | P1-02 | 业务管理人员 | 侧栏「数据看板」（带「规划中」轻标注） |
| `/403` | 无权限 | SHELL-05 | 已登录 | 角色不匹配或后端 403 |
| `*` | 404 | SHELL-05 | 任意 | 未匹配地址 |

### 3.4 角色导航与首页

| 角色 | 主导航（按顺序） | 登录后首页 | Agent 全局入口 | 说明 |
|---|---|---|---|---|
| 一线员工 `frontline` | 工作台、消息、通讯录、（分隔线）AI 助手 | `/work` | 有 | 工作台默认「与我相关」 |
| 运维人员 `ops` | 工作台、消息、通讯录、（分隔线）AI 助手 | `/work` | 有 | 与一线相同权限；业务侧重处理/答复（通过可见事件与待处理标签体现） |
| 业务管理人员 `manager` | 工作台、消息、通讯录、工作回顾（P1 占位）、数据看板（P1 占位）、（分隔线）AI 助手 | `/work`（P1 上线前） | 有 | P1 占位仅 manager 可见（§9 A-01） |
| 系统管理员 `admin` | 系统管理（页内 4 个 tab） | `/admin/users` | **无** | 不显示工作台、消息、通讯录、Agent、P1 入口 |

### 3.5 角色可见性矩阵

| 能力/页面 | 一线员工 | 运维人员 | 业务管理人员 | 系统管理员 |
|---|---|---|---|---|
| 登录 / 退出 | ✓ | ✓ | ✓ | ✓ |
| 工作台（列表/详情/回复/待办/Agent 入口） | ✓（可见范围） | ✓（可见范围） | ✓（可见范围） | ✗（无入口，直达 403） |
| 消息会话与发送 | ✓（所属会话） | ✓（所属会话） | ✓（所属会话） | ✗ |
| 通讯录（人员/群聊/资料卡/发起单聊） | ✓ | ✓ | ✓ | ✗（假设 A-02） |
| 全局 Agent 弹窗（只读 Tool） | ✓ | ✓ | ✓ | ✗ |
| Agent 写入 Tool（本人确认） | ✓ | ✓ | ✓ | ✗ |
| 系统管理 4 tab | ✗ | ✗ | ✗ | ✓ |
| 工作回顾（P1 占位） | ✗ | ✗ | ✓ | ✗ |
| 数据看板（P1 占位） | ✗ | ✗ | ✓ | ✗ |
| Agent 增强（个人记忆/个人 Skill，P1） | ✗（P0 不出现） | ✗ | ✗ | ✗（P1 形态待定） |

### 3.6 路由守卫与访问结果矩阵

| 访问 \ 当前状态 | 未登录 | 一线/运维 | 业务管理人员 | 系统管理员 | 令牌失效/停用 |
|---|---|---|---|---|---|
| `/login` | 显示登录页 | → `/work` | → `/work` | → `/admin/users` | 显示登录页（带提示条） |
| `/work`、`/work/:itemType/:itemId` | → `/login?redirect=…` | 允许（事件可见性由服务端校验，403 显示内嵌无权态） | 允许 | → `/403`「工作台仅对业务用户开放」 | 清除登录态 → `/login?reason=expired`（停用：`reason=disabled`） |
| `/messages`、`/directory` | → `/login?redirect=…` | 允许 | 允许 | → `/403` | 同上 |
| `/admin/**` | → `/login?redirect=…` | → `/403`「系统管理仅对系统管理员开放」 | → `/403` | 允许 | 同上 |
| `/review`、`/dashboard`（P1 占位） | → `/login?redirect=…` | → `/403` | 允许（占位页） | → `/403` | 同上 |
| 其他路径 | 404 | 404 | 404 | 404 | 404 |

- 守卫在路由跳转前执行（仅体验优化）并读取当前用户信息（FR-AUTH-04）；最终数据权限以服务端 401/403 为准（BR-01）。
- 任何接口返回 401（令牌过期/无效）：清登录态 → `/login?reason=expired`，登录页显示信息条「登录已过期，请重新登录。」；返回 403 且页面级无权时展示对应内嵌无权态。
- 接口返回账号停用类错误：清登录态 → `/login?reason=disabled`，信息条「账号已停用，请联系系统管理员。」

### 3.7 角标与计数口径

| 位置 | 口径 | 上限 | 依据 |
|---|---|---|---|
| 侧栏「工作台」 | 当前用户「与我相关」分类中带任一待处理标签（等我答/等对方答/我要做）的事件数 | `99+` | 原型 G-03；FR-WB-02 计数实时准确 |
| 侧栏「消息」 | 当前用户可见会话中，每个会话最近 30 条可见消息内存在他人 `@我` 的会话数（不是未读数） | `99+` | 原型 G-03；未读数 P0 不做（假设 A-08） |
| 侧栏「系统管理」 | 不显示角标（Skill 审核流为 P1） | — | 简化后无待审核 |
| 工作台分类计数 | 按当前搜索关键词过滤后，各分类（与我相关/其他可见/全部）的事件条数；与当前分类高亮无关 | — | 原型 `filtered(rows, filter, q)` 口径 |
| 会话筛选计数 | 搜索关键词过滤后，全部/群聊/单聊/@我 各自的会话数 | — | 原型 MSG-02 |
| 通讯录计数 | 当前部门（或全部）下匹配搜索的人数；群聊为可见群聊数 | — | 原型 DIR-01/03 |

> 计数由后端列表接口返回（分类计数、总数），前端不自行统计越权数据；搜索输入防抖 250ms 后请求并回第 1 页。

### 3.8 P1 入口占位

- 业务管理人员侧栏在「通讯录」之后显示「工作回顾」「数据看板」两项，文字后附 `tag muted`「规划中」或默认可用但点击进入占位页（设计取：**可点击进入占位页**，避免死入口，页面见 §4.10）。其他角色不显示这两项。
- Agent 弹窗 P0 不出现个人记忆/个人 Skill 入口；P1 预留说明见 §4.10.3 与 §7.2（`P1-03` 仅存在于 `99 Archive/P1` 页）。

---

## 4. 页面与组件设计规格（P0）

> 每节结构：目标 → 入口/路由 → 布局（线框 + 区域）→ 字段/内容 → 关键交互 → 状态（加载/空/错误/只读/无权限/禁用）→ 与原型差异 → 需求映射。画板编号与 §7.2 清单一致。「假设 A-xx」指向 §9。

### 4.1 登录页（AUTH-01~03）

**画板**：`AUTH-01 登录 / P0`、`AUTH-02 登录 - 校验与错误 / P0`、`AUTH-03 登录 - 过期与停用提示 / P0`

**目标**：账号 + 密码登录并取得 JWT；失败提示不泄露账号是否存在；停用账号被拒绝；登录态过期/失效时给出清晰引导（FR-AUTH-01~04）。

**入口/路由**：`/login`。未登录访问任何受保护路由 → `/login?redirect=<原路径>`；退出登录 → `/login`；令牌过期/失效 → `/login?reason=expired`；账号停用被拒 → `/login?reason=disabled`。已登录访问 `/login` → 按角色落地页。

**布局（1440×900）**

```
┌──────────────────────────────── 1440 ────────────────────────────────────────────┐
│ ┌── 左侧品牌区 44%（min 560px）─────────────┐ ┌── 右侧登录区（白底）────────────┐ │
│ │ 渐变 #0F2D6B → #1B63E0（160°）+ 柔光装饰   │ │                                │ │
│ │                                           │ │        ┌─ 登录卡片 400px ─┐    │ │
│ │  ◆ Astra                                  │ │        │ 登录 Astra         │    │ │
│ │                                           │ │        │ 使用你的工作账号继续 │    │ │
│ │  让事件、消息与 AI                         │ │        │                    │    │ │
│ │  在同一处协同                              │ │        │ 账号               │    │ │
│ │                                           │ │        │ [ 请输入账号      ] │    │ │
│ │  ◉ 事件进展与协作，一屏掌握                 │ │        │ 密码               │    │ │
│ │  ◉ 会话、引用回复与 @ 提及                  │ │        │ [ 请输入密码    👁 ] │    │ │
│ │  ◉ AI 助手只基于你可见的内容作答与执行       │ │        │ (错误提示条)        │    │ │
│ │                                           │ │        │ [      登录      ] │    │ │
│ │  Astra · 云网协同办公平台                   │ │        │ 遇到登录问题，请联系 │    │ │
│ │                                           │ │        │ 系统管理员。        │    │ │
│ │                                           │ │        └────────────────────┘    │ │
│ └───────────────────────────────────────────┘ └────────────────────────────────┘ │
└─────────────────────────────────────────────────────────────────────────────────┘
```

| 区域 | 规格 |
|---|---|
| 品牌区（新增） | 左侧 44%（`min(560px, 44vw)`）；背景 `linear-gradient(160deg, #0F2D6B 0%, #1B63E0 62%, #2B70E8 100%)` + 两个低透明径向光斑（青/白 8%–12%）；内容左对齐，左内距 64px，垂直居中；Logo 40px 白色圆角 10 内嵌 `ai` 星形 22px（或渐变底白星）+ 字标「Astra」32/700 白；标语 22/1.5/600 白；3 条能力行（图标 18 + 文字 14 `rgba(255,255,255,.82)`，行距 12）；底部 12px `rgba(255,255,255,.6)` |
| 登录区 | 右侧剩余区域白底；卡片 400px 宽，垂直水平居中；不加边框或仅极浅边框，卡片本身无阴影（白底即卡片）；内距 8px 0（垂直节奏 24/8/28/16） |
| 卡片标题 | 「登录 Astra」24/1.3/600 `text.primary`；副标题「使用你的工作账号继续」14 `text.tertiary`，下距离 28px |
| 字段：账号 | Label「账号」13/500；Input 高 42px（`size.control.xl`），圆角 8，前缀无图标；placeholder「请输入账号」；`autocomplete="username"`、`autocapitalize="off"`、`spellcheck="false"`；打开页面自动聚焦 |
| 字段：密码 | Label「密码」13/500；Input 高 42px，`type=password`，`autocomplete="current-password"`；右侧内嵌 34px 图标按钮（`eye` 18），`aria-label="显示密码/隐藏密码"`、`aria-pressed`；显示切换不改变输入值 |
| 提示条（可选） | 位于密码与按钮之间：信息条（`reason=expired`）底 `#E8F2FB` 字 `status.info.base` 圆角 8 内距 8×10 字号 12.5，info 图标 14；停用条底 `#FDF2DF` 字 `status.warn.base`；错误条底 `#FCECEA` 字 `status.danger.base`、`role="alert"` |
| 主按钮 | `primary` 全宽 42px 高（`lg`、圆角 8），文案「登录」；提交中「登录中…」+ 14px 旋转环，输入框禁用 |
| 底部说明 | 「遇到登录问题，请联系系统管理员。」12 `text.tertiary` 居中，上距 18px；不提供注册、忘记密码、演示账号提示 |

**关键交互**

1. 打开页面：焦点在账号输入框（若 `redirect` 存在保持同一行为）；输入框 Enter 触发登录。
2. 提交前本地校验：账号为空 → 字段下错误「请输入账号」；密码为空 → 「请输入密码」；错误时聚焦首个出错字段，不发起请求。
3. 提交：按钮进入 loading 并禁用全部输入；成功后按角色/redirect 跳转（业务用户 `/work`；管理员 `/admin/users`；`redirect` 有权限则优先回原路径）；不弹成功 Toast。
4. 失败：保持已输入账号、清空密码或保留密码？——**保留账号、清空密码并聚焦密码框**；banner 文案见下表。

**状态与文案**

| 状态 | 触发 | 展示 |
|---|---|---|
| 默认 | 进入页面 | 空表单；无提示条 |
| 字段校验 | 提交时为空 | 字段下 12px `danger` 文案；输入框边框变 `danger`、`aria-invalid="true"` |
| 提交中 | 请求中 | 按钮「登录中…」+ 旋转环；输入禁用；`aria-busy="true"` |
| 凭据错误 | 账号不存在或密码错误（统一） | danger 条「账号或密码错误，请重试。」（不区分账号/密码，不暴露账号是否存在） |
| 停用账号 | 凭据正确但账号停用（假设 A-10） | warn 条「账号已停用，请联系系统管理员。」 |
| 登录过期 | `?reason=expired` 或接口 401 | info 条「登录已过期，请重新登录。」（不显示错误红色） |
| 停用被拒 | `?reason=disabled` | warn 条「账号已停用，请联系系统管理员。」 |
| 网络/服务异常 | 请求失败/5xx | danger 条「登录失败，请稍后重试。」 |
| 已退出 | 主动退出后跳转 | info 条「已退出登录」+ 可聚焦账号框 |

**响应式**：<900px 品牌区收起为顶部 64px 深蓝品牌条（Logo 28 + 字标「Astra」20/700 白 + 标语一行 12px 截断），下方白底卡片 400px 居中（窄屏 100% 宽，内距 20px）。

**与原型差异**：登录页为【新增】（原型为 15 个演示身份切换器，已【删除】）；视觉复用原型主色、圆角、输入与按钮口径，新增密码可见切换、过期/停用信息条；不出现「切换演示身份/演示账号/演示环境」等任何文案。

**需求映射**：FR-AUTH-01、FR-AUTH-02、FR-AUTH-03、FR-AUTH-04；BR-01、BR-02；UC-01。

---

### 4.2 全局外壳与用户菜单（SHELL-01~05）

**画板**：`SHELL-01 业务外壳-一线员工 / P0`、`SHELL-02 业务外壳-业务管理人员（含 P1 占位入口）/ P0`、`SHELL-03 管理员外壳 / P0`、`SHELL-04 用户菜单 / P0`、`SHELL-05 无权限与 404 / P0`

**目标**：稳定的角色化导航与账户上下文；无身份切换、无演示态；全局 Agent 入口常驻但不干扰。

**入口/路由**：包裹所有已登录页面（见 §3.3）。

**布局与区域**：见 §3.2 结构图与区域表（侧栏 212px：品牌区 48px、用户块、导航列表项高 42px、分隔线、AI 助手入口；管理员侧栏仅「系统管理」一项；无全局顶栏、无模型状态）。

**内容字段**

| 对象 | 字段 |
|---|---|
| 品牌区 | 渐变 Logo 28×28 + 字标「Astra」17/700 |
| 用户块 | 头像 36（首字+色板）、姓名 13.5/600（单行省略）、角色 11 `text.tertiary`、chev 14 |
| 导航项 | 图标 20、标签 13.5/500、可选角标（计数规则 §3.7） |
| AI 助手入口 | 星形图标 20、「AI 助手」13.5/600；仅业务用户 |
| 用户菜单 | 头像 lg 44、姓名 15/600、RoleTag、部门 · 岗位 12、信息行（账号/部门/角色）、退出登录 |
| 无权限页 | lock 图标 28（52 容器）、标题 16/600、说明 13/1.7、按上下文的主按钮 + 退出登录 |

**关键交互**

- 导航点击：切换路由并保持侧栏状态；选中项 `aria-current="page"`；未保存草稿场景（工作台回复草稿、会话草稿）不因导航丢失（草稿按上下文键保存在前端会话状态，见 §4.4.4/§4.6）。
- 用户块：点击/Enter 打开 `SHELL-04` 菜单；点击外部或 Esc 关闭并归还焦点；菜单内 Tab 循环不强制（非模态 popover），但所有项可键盘到达。
- 退出登录：点击 → 调用退出（如后端提供）/前端清除令牌与用户态与本地草稿 → 跳转 `/login`（Toast「已退出登录」可选，显示在登录页）。
- AI 助手入口：点击打开 Agent 弹窗（`AG-01` 全局入口，恢复当前/最近会话，§4.8）；弹窗打开期间侧栏该项保持选中样式；弹窗关闭后恢复页面原导航选中态。
- 管理员侧栏不出现 AI 入口、工作台、消息、通讯录、P1 入口；若管理员手动访问业务 URL → `SHELL-05` 403（说明「工作台、消息与通讯录仅对业务用户开放。」+ 主按钮 [前往系统管理]）。
- 窄屏（768–1023）侧栏收为 72px 图标栏：仅显示 Logo、头像、导航图标与角标；hover/focus 显示 tooltip 名称；点击头像打开用户菜单；AI 入口显示为渐变圆形星标按钮（24px）并带 tooltip「AI 助手」。

**状态**

| 状态 | 展示 |
|---|---|
| 启动/获取当前用户 | 全屏白底居中：Logo 32 + 14px 旋转环 + 「正在加载…」12 `text.tertiary`（请求 <200ms 不显示，避免闪烁） |
| 启动失败 | 居中 Empty：「页面加载失败」+「无法获取账号信息，请重试。」+ [重试] primary + [退出登录] ghost |
| 401/过期/停用 | 清登录态 → `/login?reason=expired|disabled`，不在业务页留下残余内容 |
| 无权限 403 | §3.2 SHELL-05 |
| 路由不存在 404 | §3.2 SHELL-05 |

**与原型差异**：【删除】身份切换器（点击头像换身份）、模型状态占位、检修/演示文案；【新增】品牌区、用户菜单与退出登录、无权限页的主按钮与原因说明；【调整】AI 助手由导航路由项改为底部独立入口按钮，点击打开弹窗；侧栏选中样式沿用原型（白底 + 主色 + 轻投影）。

**需求映射**：FR-AUTH-02、FR-AUTH-04、FR-AUTH-05；FR-AGENT-01（全局入口）；BR-09；UC-01、UC-08。

---

### 4.3 工作台列表（WB-01~04）

**画板**：`WB-01 工作台-与我相关（默认）/ P0`、`WB-02 工作台-其他可见与全部 / P0`、`WB-03 工作台-搜索与无结果 / P0`、`WB-04 工作台-加载/错误/空态 / P0`

**目标**：让用户一眼看到「需要我处理什么、进展到哪、下一步是什么、谁负责」（FR-WB-11）；默认进入「与我相关」；只保留分类 + 计数、搜索、分页（FR-WB-01~04、FR-WB-10）。

**入口/路由**：`/work`；侧栏「工作台」；登录后默认首页（业务用户）。从详情返回时保留原分类、搜索词与页码。从消息页/会话弹窗「去工作台查看事件」可携带事件编号进入详情。

**布局（1440 基准）**

```
┌─ 212 侧栏 ─┬─ 224 分类侧栏（bg #F7F8FA）─┬─ 主列（白底）────────────────────────────────────┐
│ Astra      │ 工作台 17/600             │ ┌ 搜索栏 高 62（内距 14×20，底边框）─────────────┐ │
│ 黄博 一线员工│ 上午好，黄博              │ │ [🔍 搜索事件编号、标题、问题或消息…        ] [↻] │ │
│ ▣ 工作台 ➌ │ 一线员工 · 云网运营部      │ └───────────────────────────────────────────────┘ │
│ ▣ 消息   ① │                           │ ┌ 列表行（内距 16×20，底线 line-2，hover #F5F9FF）┐ │
│ ▣ 通讯录    │ ▸ 与我相关            2   │ │ 三所高校晚高峰专线复测保障  YS-1102 [等我答][我要做] │ │
│ ────────── │   其他可见            3   │ │ 两所高校已完成复测，剩余一所待今晚窗口复测。        │ │
│ ✦ AI 助手   │   全部                5   │ │ 下一步 · 今晚 22:00 窗口复测第三所高校   张涛       │ │
│            │                           │ │                                     证据 12-26 14:20 ⌄│ │
│            │ ───────────────────────── │ ├───────────────────────────────────────────────┤ │
│            │ 仅统计你有权查看的事件，   │ │ …（每页 6 条）                                    │ │
│            │ 每个事件只计一次。         │ └───────────────────────────────────────────────┘ │
│            │                           │ ┌ 分页栏（bg #FAFBFD，顶边框，内距 12×16）─────────┐ │
│            │                           │ │ 共 12 条 · 每页 6 条 · 第 1 / 2 页  [上一页][1][2][下一页] │ │
│            │                           │ └───────────────────────────────────────────────┘ │
└────────────┴───────────────────────────┴───────────────────────────────────────────────────┘
```

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 分类侧栏头部 | 标题「工作台」17/600；副标题两行：`{问候}，{姓名}` + `{角色} · {部门}`（12 `text.tertiary`，行高 1.55） | 问候按时段：凌晨好/上午好/中午好/下午好/晚上好；**不含时点**；下边框 `line`，下距 8 |
| 分类项 | 图标 17 + 标签 13.5 + 计数（右对齐，`tnum`，12 `text.tertiary`）；项高约 38，内距 9×10，圆角 9，下距 2 | 顺序：与我相关（`person` 图标）、其他可见（`folder`）、全部（`layer`）；选中：白底、字 `brand.primary`、600、`0 1px 3px rgba(24,33,50,.06)`；hover `#EDF2F8` |
| 侧栏注释 | 11px `text.tertiary` 行高 1.55，盾牌图标 13 | 「仅统计你有权查看的事件，每个事件只计一次。」（去掉原型“预设问句与模拟操作不计入业务统计”） |
| 搜索栏 | 输入框高 42、圆角 10、底 `#F4F5F7`（无边框），左图标 `search` 16，占位符「搜索事件编号、标题、问题或消息…」，字号 14；聚焦：白底 + primary 边框 + 3px ring；有内容时右侧显示清空 ×（iconbtn 26）；右侧 [刷新] iconbtn 34（`refresh` 18，tooltip「刷新」） | 搜索范围由后端支持：事件编号、事件标题、问题编号/文本、任务编号/文本、消息编号、证据摘要、相关人姓名（FR-WB-03）；输入防抖 250ms；**无「AI 提问」按钮、无 kbd 提示** |
| 列表行（事件） | 第 1 行：标题 15/600 `text.primary`（单行省略，最大 70%）+ 编号 `type.code` + 待处理标签（`primary` tone，可多个：等我答 / 等对方答 / 我要做）；第 2 行：进展摘要（13.5 `text.secondary`，2 行截断；无摘要用短横线占位）；第 3 行：「下一步 · 」+ 文本（13 `text.tertiary`，单行省略） | 待处理标签只显示标签名（不带数量、不含“含预设”）；独立问题（无事件）行：标题=问题标题、编号=Q-xxx、摘要=问题文本、标签按待处理计算、下一步=由后端读模型给出 |
| 列表行右侧元信息 | 责任人（13/500 `text.secondary`，多位用「、」；无责任人显示「待认领」`text.tertiary`）；第二行「证据 MM-DD HH:mm」（12 `text.tertiary`） | 右对齐，宽 `minmax(140px, 18%)`；最右 chev 16 `text.tertiary` |
| 排序 | 有待处理标签优先 → 与我相关优先 → 证据时间倒序（后端排序，与原型口径一致） | 分页后排序稳定（同分按编号） |
| 分页栏 | 左：「共 N 条 · 每页 6 条 · 第 x / y 页」12 `text.tertiary`；右：上一页 / 页码（32×32）/ 下一页，当前页 primary 实底白字，边界禁用 | 仅 1 页时仍显示条数与页码，上一页/下一页禁用（避免布局跳动） |

**关键交互**

1. 进入 `/work`：默认分类 `mine`（与我相关），`page=1`；展示骨架后渲染；分类计数来自接口。
2. 切换分类：立即更新选中态、请求对应分类第 1 页，保留搜索词；URL 可选同步 `?filter=&q=&page=`。
3. 搜索：输入即防抖请求（250ms）；页码回 1；分类计数随搜索词刷新；Enter 立即请求；点击清空 × 恢复该分类全量。
4. 点击行（或键盘 Enter）：进入 `/work/:itemType/:itemId`（携带来源行上下文，如待处理标签不重算）；返回时恢复分类/搜索/页码/滚动位置。
5. 刷新按钮：保持当前筛选重新拉取列表与计数，按钮短暂旋转，不闪屏。
6. 分页：点击页码/上一页/下一页切换并回到列表顶部；页码越界自动收敛。

**状态**

| 状态 | 展示 |
|---|---|
| 首次加载 | 分类侧栏计数为 8×12 骨架条；列表区 4 行骨架（每行标题 42% + 标签 2 个 48×21 + 摘要 78% + 元信息 20%） |
| 刷新 | 保留旧列表并降低透明度 0.6 + 顶部 2px 进度线（或行内骨架），避免整页闪烁 |
| 分类空态 | 与我相关：「「与我相关」暂无事件」+「当有人向你提问、你负责的任务有更新，或你参与的事件有进展时，会出现在这里。」；其他可见：「暂无其他可见事件」+「切换「全部」查看你有权查看的所有事件。」；全部：「暂无可查看的事件」+「当你有权查看的会话产生进展并被关联到事件后，会出现在这里。」 |
| 搜索无结果 | 图标容器（search 26）+ 标题「没有匹配「{关键词}」的结果」+ 说明「试试事件编号、问题文本或消息编号，或清空搜索词。」+ [清空搜索] `soft` |
| 错误 | 列表区 ErrorState：「加载失败」+ 原因（如「网络异常，请稍后重试。」）+ [重试]；分类侧栏保留上一份计数或为 0 |
| 只读/禁用 | 不适用（列表对所有业务用户可读） |
| 无权限 | 管理员访问 → `/403`；事件级不可见仅在详情处理 |

**与原型差异**

| 原型项 | 处置 | 说明 |
|---|---|---|
| 左侧分类（与我相关/其他可见/全部）+ 计数 + 默认与我相关 | 【保留】 | 计数随搜索词刷新；去掉「含预设」与演示口径注释 |
| 搜索框（输入即筛选 / Enter 问 AI / kbd） | 【调整】 | 仅普通搜索；去掉「AI 提问」按钮与 Enter 问 AI；新增清空 × 与刷新按钮 |
| 截止时点下拉、检索范围下拉、自定义范围、重置筛选 | 【删除】 | FR-WB-10；不再出现任何时点/范围控件 |
| 我的工单、范围摘要、并发事项演示、本地新增问题提示、去消息提问 | 【删除】 | 对应原型 N/X 项 |
| 列表行（标题/编号/待处理标签/摘要/下一步/责任人/证据时间）+ 排序 | 【保留】 | 视觉按 token 重排；标签不带数量 |
| 分页每页 6 条 | 【保留】 | 分页栏样式统一到 `Pagination` |
| AI 提问入口 | 【删除】 | 由事件详情「用 AI 助手分析」与全局 Agent 入口替代 |

**需求映射**：FR-WB-01、FR-WB-02、FR-WB-03、FR-WB-04、FR-WB-10、FR-WB-11；FR-AGENT-01（替代旧 AI 提问）；BR-01、BR-03；UC-04。

---

### 4.4 事件详情（WB-05~12）

<a id="iter-3-event"></a>

#### Iter 3 双栏事件界面（图 04～06）

对照[图 04～06、09～14](prototype-inventory.md)。后文 WB-05～12 画板及 §4.4.1～4.4.10 保留迁移前基线；独立回复区、来源弹层及右侧 Agent 入口的布局不用于双栏改版。

| 区域 | 展示与操作 |
|---|---|
| 左侧 Agent · 图 04～06 | 事件只用 A 型概览卡：来源与编号、标题、负责人、问题与答复数、任务总数与完成数、待回应问题、下一步和「在右侧打开事件」。卡片右上角不放「等我回复」，卡内不设页签或时间线。只使用可校验的对象引用和当前用户可见的数据。 |
| 右侧事件 · 图 04 | 标题区展示编号、来源、更新时间、当前进展和下一步。下方依次为「问题单」「任务」「处理经过」「消息证据」。前两项显示各自的可见数量。任务归属事件，答复归属具体问题；处理经过只展示有依据的记录。 |
| 问题讨论 · 图 04、06 | 每个问题可独立展开或收起。标题下列编号、处理人、答复数；右侧状态保留文字和语义色，去掉底色。展开后由竖线和节点图标串联原始提问与各条可见答复，按时间从早到晚排列。每条展示姓名、动作、可定位的时间和正文，姓名前不加头像。该规则仅适用于问题讨论。 |
| 原消息 · 图 05 | 点提问或答复时间，右侧切至常驻「消息」标签并高亮对应原消息。保留事件标签、问题展开位置和左侧对话。返回时恢复查看位置；无权限时不得展示原文或上下文。 |
| 就地回复 · 图 06 | 在该问题的讨论末尾显示「回复问题」或「补充答复」。展开输入框时明确标示目标会话和关联问题编号，保留引用证据入口。发送与状态变化遵循 FR-WB-06、BR-04/13/14。 |
| 任务 · 图 09 | 平铺分隔行。事项为主，状态靠右，负责人、期限或完成时间、来源在下。仅本人未完成项可操作个人待办。「只看我的任务」保留本人已完成项。 |
| 处理经过 · 图 10 | 早到晚，节点沿同一竖线，姓名、动作与事实分层，时间右对齐。只呈现可见且有依据的进展、提问、答复及结果，背景证据不计进展。同一事实不因多条引用重复展示。 |
| 消息证据 · 图 11 | 最近在前，发言人、会话、类型、时间、摘要同属一行记录，长摘要自然换行。无摘要明确提示，不推断内容；背景只读。多条来源可选择，时间和动作不重复。 |

可定位时间须有对应消息；答复取 `messageId`，提问只有相关证据时按 FR-WB-08 显示「相关证据」。不把 `sourceMessageIds[0]` 当作原话。来源会话不唯一时不得推断主来源。无论从哪一页签返回，先校验权限，再恢复展开、滚动、编辑器和焦点。

#### 迁移前画板

**画板**：`WB-05 事件详情-总览 / P0`（基准）、`WB-06 事件详情-回复与协作 / P0`、`WB-07 事件详情-回复校验与错误 / P0`、`WB-08 事件详情-回复成功 / P0`、`WB-09 事件详情-个人待办弹窗 / P0`、`WB-10 事件详情-来源消息弹层 / P0`、`WB-11 事件详情-只读/无权限/不存在 / P0`、`WB-12 事件详情-任务与待办（只看我的任务）/ P0`

**目标**：一屏回答「现在怎样、下一步做什么、谁负责、证据是什么、我能怎么回复」；把回复与协作做成唯一写操作入口；只读信息按「进展 → 问题 → 任务 → 证据」稳定顺序展开（FR-WB-05~11）。

**入口/路由**：`/work/:itemType/:itemId`（例如 `/work/event/2`，编号仅用于展示）；来源：工作台列表行、消息/会话页「去工作台查看事件」（携带问题编号时同时预选该问题）、Agent 回答中的「在工作台查看事件」按钮（若用户可见）、浏览器直达。

#### 4.4.1 布局（1440 基准）

```
┌ 212 侧栏 ┬ 224 分类侧栏 ┬ 主列（白底，内距 18×22×48，内容最大宽 980）──────────────────────┐
│          │ 工作台        │ ‹ 返回列表   YS-1102  [等我答][我要做]            [✦ 用 AI 助手分析] │
│          │ 分类（计数）   │ 三所高校晚高峰专线复测保障                    ← 22/1.35/600，≤2 行    │
│          │ …            │ ┌ 当前进展块（底 #F0F6FF，圆角 10，内距 14×16）──────────────────┐ │
│          │ 点击分类=返回  │ │ 当前进展   证据 12-26 14:20   [1][2][3]                        │ │
│          │ 列表          │ │ 两所高校已完成复测，剩余一所待今晚窗口复测。   ← 16/1.55/600   │ │
│          │              │ │ 下一步  今晚 22:00 窗口复测第三所高校  [4]                    │ │
│          │              │ │ 责任人  张涛（运维人员）                                       │ │
│          │              │ └─────────────────────────────────────────────────────────────────┘ │
│          │              │ ┌ 回复与协作（白底，1px 边框，圆角 12，内距 16）───────── 4.4.3 ─────┐ │
│          │              │ │ 回复与协作                                                      │ │
│          │              │ │ 关联问题 [▾]                       回复到 [▾]                    │ │
│          │              │ │ (关联提示 / 只读提示)                                           │ │
│          │              │ │ [ 输入回复内容…（3 行，可垂直拉伸）                          ]  │ │
│          │              │ │ 引用证据：[MA000803 张涛：已复测两所… ×] [+ 引用证据]           │ │
│          │              │ │ 将以你的身份发送到「高校保障群」          [取消草稿] [发送回复]  │ │
│          │              │ └─────────────────────────────────────────────────────────────────┘ │
│          │              │ 事件进展 · 4                                 [展开全部]            │
│          │              │  ├ 张涛 · 进展 · 12-26 14:20  已复测两所，第三所待窗口  [1] 原文  │
│          │              │  └ 李敏 · 进展 · 12-25 09:10  …                                   │
│          │              │ 问题与协作 · 3                                                        │
│          │              │  ┌ [待回复] 剩余高校复测进度  Q-101  12-24 10:12   [当前关联]  ──┐ │
│          │              │  │ [问题] 剩余两所高校的复测窗口是否确定？                        │ │
│          │              │  │ 李敏 提问 · 张涛 处理 · 答复 0        [选择该问题] [查看原话]  │ │
│          │              │  └───────────────────────────────────────────────────────────────┘ │
│          │              │ 任务与待办 · 3                                [只看我的任务 ◯]      │
│          │              │  ├ 张涛 [已分配] TASK-019 期限 12-27  核对第三所高校复测结果 [1]   │
│          │              │  │   个人待办：今晚 21:30 前确认窗口 (12-27)  [编辑] [移除]       │
│          │              │  └ 李敏 [已完成] TASK-020 …                                       │
│          │              │ 消息证据 · 8                                                          │
│          │              │  └ 张涛 · 高校保障群 · 进展 · 12-26 14:20 · 已复测两所… [MA000803]  │
└──────────┴──────────────┴────────────────────────────────────────────────────────────────────┘
```

| 区域 | 规格 |
|---|---|
| 顶部返回行 | 「‹ 返回列表」`link` 12.5（点击回 `/work` 保留列表状态）；编号 `type.code`；待处理标签（`primary` tag，规则同列表） |
| 标题行 | 标题 `type.detailTitle`（22/600，≤2 行）；右侧主操作按钮 `btn ai`「用 AI 助手分析」（`ai` 图标 16，高 36，圆角 9）；窄屏按钮移到标题下方并全宽（可选） |
| 当前进展块 | 底 `color.bg.infoTint`，圆角 10，内距 14×16；第 1 行：`当前进展`（`brand.primary` 600 14）+ 证据时间（12 `text.tertiary`）+ 证据 chips；第 2 行：进展摘要 16/1.55/600 可换行；第 3 行：`下一步` 标签（600 primary）+ 文本 14 + 来源 chips；第 4 行：`责任人` 标签 + 姓名（含角色小字，或「待认领」） |
| 回复与协作卡 | 白底、1px `line`、圆角 12、内距 16，上下外距 18；细节见 §4.4.3 |
| 分区通用 | 分区标题行：标题 16/600 + 计数（`type.caption`，如「4」）+ 右侧次要操作（展开/收起、只看我的任务）；头顶距 22–24；分区之间 1px `border.subtle` 或留白 18；默认显示前 3 条（问题与协作前 2 条），其余「展开其余 N 条 ▾」按钮（`link` 12.5） |
| 记录通用 | 左对齐文本块；发言/负责人（12.5/600 按角色着色）+ 标签（`muted` 小 tag：进展/问题/答复等）+ 时间 12 `text.tertiary` + 编号 chips；正文 13.5/1.6；来源消息 chips 用 `EvidenceRef/Id`（点击打开来源消息弹层） |

#### 4.4.2 当前进展块字段（数据来自后端读模型）

| 字段 | 说明 |
|---|---|
| 进展摘要 | 事件当前进展摘要（服务端按可见证据与规则计算）；为空显示「暂无进展摘要」`text.tertiary` |
| 证据时间 | 最近一条计入进展的证据时间，`MM-DD HH:mm`；无则显示「—」 |
| 证据引用 `[1][2]…` | `EvidenceRef/Cite`（按本块引用顺序编号）；点击打开来源消息弹层；超过 4 个折叠为「+N」chip（点击展开列表或打开第一条） |
| 下一步 | 下一步文本（可空 → 「待明确」占位）；来源 chips 可无 |
| 责任人 | 一位或多位姓名 + 角色小字（如「张涛 · 运维人员」）；无 → 「待认领」`text.tertiary` |
| 标签 | 标题旁的待处理标签：等我答 / 等对方答 / 我要做（`primary` tone，可多个；无则不显示） |

#### 4.4.3 回复与协作（WB-06 / WB-07 / WB-08）

**字段与控件**

| 字段 | 控件 | 选项/默认值/校验 |
|---|---|---|
| 关联问题 | `Select`（label「关联问题」） | 选项：`不关联问题（普通消息）`（值空）+ 事件内每个问题：`Q-101 · 剩余高校复测进度 · 待回复`（含状态中文）；默认：进入详情时后端/路由给出的当前问题；否则空（普通消息）。若问题多于 8 个，下拉内可滚动（原生 select 或自定义 listbox 高度 ≤280） |
| 回复到 | `Select`（label「回复到」） | 仅列出**当前用户可写的已有会话**：`{会话名}（群聊 · N 人）` 或 `{姓名}（单聊）`；排序：关联问题来源会话优先 → 其余按最近活跃倒序；**不含会商群、不含新建会话**；无可写会话时 select 禁用并显示「暂无可回复的会话」。默认：所选关联问题的来源会话（若可写）→ 否则最近活跃的可写会话（仅当存在事件证据所属会话且可写时优先）→ 否则空占位「请选择回复会话」 |
| 提示条 | `Banner` | 选择关联问题时 info 条：「将关联问题 Q-101；发送后问题状态变为「已回复 · 待确认」。」（**无开关**）；不关联时 neutral 行内小字：「普通消息：不会改变任何问题状态。」；无可写会话时 warn 条：「你当前没有可发送消息的会话，仅可查看此事件。」（回复区整体禁用态，文本域/按钮 disabled） |
| 回复草稿 | `Textarea`（3 行，min 84px，max 220px，可垂直拉伸） | placeholder「输入回复内容，Ctrl + Enter 发送」；最大 2000 字（超出显示计数变红并禁止发送，内联小字）；草稿按 `用户 + 事件 + 目标会话 + 关联问题` 键保存在前端会话状态（刷新/切换路由后仍保留，退出登录清除） |
| 引用证据 | chips + [+ 引用证据] 按钮（`soft sm` / `ghost sm`） | 点击打开浮层（Popover，宽 360，最大高 320，可滚动）：标题「引用证据」+ 副标题「仅显示属于「{目标会话}」的证据」；列表行：checkbox + 编号（code）+ 发言人 + 摘要（单行省略）+ 时间；勾选即加入，底部 [完成]；**不属于目标会话的证据不出现**；目标会话为空时按钮禁用（tooltip「请先选择回复会话」）；切换目标会话时，自动移除不属于新会话的引用 chip，并内联提示「已移除 N 条不属于「{新会话}」的引用证据」；chips：`[MA000803 张涛：已复测两所… ×]`（圆角 6，底 `#F3F6FC`，边框 `line`，内距 2×8，12px）；最多 5 条（超出提示「最多引用 5 条证据」，设计假设） |
| 辅助栏 | 行内文本 | 左：「将以你的身份发送到「{目标会话名}」」12 `text.tertiary`；有草稿时右：[取消草稿] `ghost sm`；最右 [发送回复] `primary`（md 34；窄屏 40） |
| 发送按钮禁用条件 | — | 草稿去空格为空；未选目标会话；无可写会话；发送中；草稿超长；引用证据不属于目标会话（正常不会出现，切换已自动清理） |
| 成功提示条 | `Banner ok` + 链接 | 发送成功后卡片顶部出现（或替换按钮行上方）：底 `#E7F5EE` 字 `#146643`：「已发送到「高校保障群」」+ 若关联问题：「· 问题 Q-101 已标记为「已回复 · 待确认」」+ 右侧 [查看会话]（打开会话弹窗读模式定位新消息）与关闭 ×；保留 6 秒或直到下一次编辑 |

**关键交互**

1. 修改「关联问题」：若新问题来源会话可写 → 自动切换「回复到」为该会话；若不可写 → 保留当前目标会话不变并内联提示「该问题的来源会话你当前不可发送，可选择其他可写会话回复」；更新提示条文案。当前问题卡片上的「当前关联」标签随之移动。
2. 修改「回复到」：重新计算证据候选项；清理不兼容的引用 chip 并提示（见上）。
3. 输入草稿：实时保存草稿；草稿非空时点击「取消草稿」→ 清空文本与引用 chips、清除成功提示条，Toast「已清空草稿」；不清空下拉选择。
4. 发送（点击或 Ctrl/⌘ + Enter，输入法组合中不触发）：
   - 前端即时校验（空文本/未选会话 → 不改按钮状态，按钮已禁用；超长提示）；
   - 点击后按钮 loading「发送中…」，表单控件禁用，防止重复提交；
   - 成功：更新问题状态标签（→ 已回复 · 待确认，`primary` tone）与答复摘要/答复数；清空草稿与引用 chips（保留关联问题与目标会话）；显示成功提示条 + Toast；若开启了「只看我的任务」等局部过滤保持不变；其他区域的计数/摘要随响应刷新（后端返回最新事件聚合或前端重新拉取详情，以接口设计为准）；
   - 失败：保持草稿、引用、选择；在按钮行上方显示 danger banner：「未能发送：{可读原因}」+ [重试]；常见原因：目标会话不可写 / 引用证据不属于目标会话或不可读 / 账号无权限 / 网络异常 / 消息过长；不改变问题状态。
5. 服务端返回幂等命中（重复提交）：按发送成功处理，不重复追加消息或重复变更状态。
6. 「选择该问题」（问题卡片链接）：设置关联问题为该问题、滚动回顶部回复区并聚焦草稿框（若回复区已可见则不滚动）；卡片显示「当前关联」tag（`primary`）。
7. 发送权限边界（BR-04）：前端只做按钮可用性；最终校验在服务端，拒绝时展示可读错误并保留草稿。

**状态汇总**

| 状态 | 展示 |
|---|---|
| 正常可发送 | 控件可用；提示条按关联问题显示 |
| 无可写会话（只读） | 关联问题/回复到/文本域/引用按钮/发送全部 disabled；warn 条说明；仍可查看所有只读分区与来源消息 |
| 草稿为空 | 发送按钮 disabled（保留在布局中，不隐藏） |
| 发送中 | 按钮「发送中…」+ 旋转环；控件 disabled |
| 校验/发送失败 | danger banner（可读原因 + 重试）；控件恢复可用；草稿保留 |
| 发送成功 | ok banner + [查看会话]；草稿清空；问题状态更新为「已回复 · 待确认」 |
| 超长 | 文本域右下计数「2010 / 2000」变 danger；发送禁用；内联提示「内容过长，请精简到 2000 字以内」 |

#### 4.4.4 事件进展（分区）

- 数据：事件进展/结果来源记录（排除问句/答复/建议等类型；`context_only` 只读背景单独打标）。
- 每条：发言人（12.5/600 角色色）+ 类型 tag（`muted`，如「进展」）+ 时间（12 `text.tertiary`）+ 正文摘要（13.5/1.6，最多 2 行截断，点击「展开」查看全文）+ 来源编号 chips（`EvidenceRef/Id`）+ `只读背景` tag（若 `CONTEXT_ONLY`，`muted`）+ 「关联时间」（若有 linkedAt，12 `text.tertiary`）。
- 默认显示前 3 条；多于 3 条显示「展开其余 N 条 ▾」；展开后显示「收起 ▴」。
- 空态（slim）：「暂无进展记录」。

#### 4.4.5 问题与协作（分区）

**每条问题卡片**（白底，1px `line`，圆角 11，内距 11×12，下距 9；左侧 3px 强调条：当前用户提出问题 → `brand.primary`；当前用户为处理人 → `color.ai.base`；两者都是或都不是 → 无强调条或按提问人优先）：

| 元素 | 规格 |
|---|---|
| 头部行 | 状态 tag（`statusMap.question` tone）+ 问题标题 13.5/600（单行或两行省略）+ 编号 `Q-101`（code 12）+ 时间（12 `text.tertiary`）+ 右侧「当前关联」tag（`primary`，仅关联问题时显示） |
| 问题文本块 | 底 `#F8FAFD` 圆角 8 内距 7×9；前缀小标签「问题」（11/700，`brand.primary`，底 `primarySoft`，圆角 5，内距 1×6）+ 文本 13.5/1.65；超 3 行折叠可展开 |
| 元信息行 | `{提问人姓名} 提问`（姓名 600 角色色）+ `·` + `处理人 {姓名}`（或「待认领」`status.warn.base`）+ `· 答复 {N}`（有答复时） |
| 答复摘要 | 有答复时：第 1 条最新答复：「答复 · {姓名} {MM-DD HH:mm}」+ 摘要（13/1.6 `text.secondary`，2 行）+ 来源编号 chip；多条答复显示「查看全部答复（N）▾」展开为纵向列表（每条：姓名 + 时间 + 文本 + 来源 chip） |
| 来源 | 来源消息编号 chips（`EvidenceRef/Id`）+ 只读背景 tag（若来源为 context_only） |
| 操作 | [选择该问题]（`link`；当前已关联时变为静态文字「已关联」`text.tertiary`）+ [查看原话]（`link`，打开来源消息弹层定位 anchor；无可见来源时隐藏） |

- 默认显示前 2 条（未解决/待处理优先，其次与我相关；具体顺序由后端读模型给出）；「展开其余 N 条」。
- 空态（slim）：「暂无问题记录」。辅助说明（12 `text.tertiary`）：「如需新增问题，可在事件详情点击「用 AI 助手分析」，由 AI 助手协助起草并在你确认后创建。」（不提供直接新建按钮——问题由 Agent 写入 Tool 创建，FR-AGENT-05）。

#### 4.4.6 任务与待办（分区，WB-09 / WB-12）

**分区头部**：`任务与待办` 16/600 + 计数 + 右侧「只看我的任务」开关（Switch 小号或 checkbox 样式；切换仅本地过滤，不请求接口；默认关）。

**任务记录**

| 元素 | 规格 |
|---|---|
| 行 1 | 负责人（姓名 12.5/600 角色色；无 → 「待认领」`text.tertiary`）+ 状态 tag（`statusMap.task`）+ 编号 `TASK-019`（code）+ 「期限 {dueText}」（12 `text.tertiary`；无则不显示）+ 来源编号 chips + 只读背景 tag（如有） |
| 行 2 | 任务说明（14/1.6 `text.primary`；超 2 行折叠展开） |
| 行 3（个人待办，仅存在时） | 内嵌块：底 `#F7F9FC`，边框 `line-2`，圆角 8，内距 8×10；标签「个人待办」（`muted` 小 tag 或 `primary` 淡底）+ 事项文本（13 `text.secondary`）+ 「期限 {YYYY-MM-DD}」+ 行尾 [编辑] [移除] `link` |
| 操作 | 仅当 `任务负责人 = 当前用户` 且 `任务状态 ≠ 已完成`：未建待办 → [加入个人待办] `link`；已建 → 在个人待办块内 [编辑] [移除]；其他情况无操作（不提供改派/完成/删除任务——P0 无此界面） |
| 完成态任务 | 整行文字弱化（负责人/说明 `text.tertiary`），保留状态 tag `ok`、无个人待办操作 |

**个人待办弹窗 `PersonalTodoModal`（WB-09）**

- 尺寸 `size.modal.sm` 580px；标题「加入个人待办」/「编辑个人待办」；右上关闭。
- 顶部上下文块（底 `#F7F9FC` 圆角 8 内距 8×10）：`关联任务 TASK-019 · 事件 YS-1102`（12 `text.tertiary`）+ 任务原文（13.5 `text.primary`，只读）。
- 字段：**事项**（Textarea 2 行，必填，最大 80 字，默认预填任务说明，右下计数 `N/80`）；**期限**（Input `type=date`，可选，默认取已有待办期限或空；显示格式 `YYYY-MM-DD`；清除按钮可选）。
- 辅助说明：「个人待办仅你可见，不会改变任务状态或分配。」（12 `text.tertiary`）
- 底栏：左侧（仅编辑态）[移除待办] `danger-ghost sm`；右侧 [取消] `ghost`、[保存] `primary`。
- 交互：保存校验（事项必填、≤80；期限为空或合法日期）；保存中按钮「保存中…」；成功关闭弹窗、更新任务行内嵌块、Toast「已保存个人待办」；失败在弹窗内显示 danger banner 并保留输入；移除直接生效（无需二次确认——个人待办低风险），Toast「已移除个人待办」并关闭/更新行；移除接口失败则恢复并提示。
- 状态：新增/编辑/保存中/校验错误/保存失败/任务已完成或不再属于我（提交时服务端拒绝 → 展示原因「仅可为负责人是本人且未完成的任务添加个人待办」并刷新详情）。

**状态**

| 状态 | 展示 |
|---|---|
| 只看我的任务 · 有结果 | 仅显示负责人为当前用户的任务 |
| 只看我的任务 · 无结果 | slim 空态：「没有分配给你的任务」+ [查看全部任务] `link`（关闭开关） |
| 无任务 | slim 空态：「暂无任务」+ 说明「可在对话中让 AI 助手创建任务（写入前需你确认）。」 |
| 加载/错误 | 分区级骨架 2 行 / ErrorState + 重试 |

#### 4.4.7 消息证据（分区）与来源消息弹层（WB-10）

**消息证据分区**

- 每条：发言人（12.5/600 角色色）+ 来源会话名（12 `text.tertiary`，前缀群/单聊图标可选）+ 类型 tag（`muted`，如「进展/问题/答复/背景」）+ 时间 `MM-DD HH:mm`（12 `text.tertiary`）+ `只读背景` tag（`context_only`）+ 「关联 {时间}」（如有）+ 摘要（13.5/1.6，2 行截断，点击展开全文）+ 编号 chip（`EvidenceRef/Id`，点击打开来源消息弹层）。
- 默认显示前 5 条，其余「展开其余 N 条 ▾」；空态 slim：「暂无消息证据」。

**来源消息弹层 `SourceMessageModal`（WB-10）**（z 105，可叠在 Agent 弹窗上；独立于会话弹窗的轻量读原文）

| 区域 | 规格 |
|---|---|
| 容器 | 宽 `size.modal.source` 720px；高自适应，最大 `min(82dvh, 760px)`；白底圆角 14，`shadow.modal`；遮罩 `rgba(15,23,42,.42)` |
| 头部 | 标题「消息原文」15.5/600 + 编号 `MA000803`（code）+ 右侧关闭 ×（iconbtn 34） |
| 元信息条 | 会话名（含群聊/单聊 tag）+ 发言人（角色色）+ 职位 + 时间 `YYYY-MM-DD HH:mm`；`只读背景` tag（如有）；右侧 [打开会话] `soft sm`（icon `external` 14） |
| 消息列表（可滚动，底 `#F7F9FC`，内距 12×16） | 顶部：「加载更早」`link`（不可用时禁用）+ 「共 N 条，当前显示第 a–b 条」12 `text.tertiary`；每张消息卡：白底，1px `line`，圆角 10，内距 8×10，下距 8；meta 行：姓名（600 角色色）+ 职位（11 `text.tertiary`）+ 时间（12 `text.tertiary`，右对齐）；引用预览（若有 reply）：左 2px 边条 + 灰底块，显示「回复 {姓名}：{摘要 ≤40 字}」，点击滚动到被引用消息；正文 13.5/1.6 `pre-wrap`；`空正文` 不出现（P0 文本消息） |
| 定位消息（anchor） | 底 `#F0F5FF`，边框 `#709BEE`，左侧 3px `brand.primary` 内阴影；meta 行前加 tag「定位消息」（`primary`）；打开时自动滚动居中 |
| 底部 | 左：盾牌图标 13 + 「仅显示你有权查看的消息」12 `text.tertiary`；右：[关闭] `ghost`、[打开会话] `primary`（与元信息条主按钮二选一：**底部为主操作，元信息条不重复放按钮**——最终取底部 [打开会话]） |
| 交互 | 打开后焦点在关闭按钮；Esc/遮罩点击关闭；「加载更早」每次 12 条，前置插入并保持当前滚动位置；「打开会话」→ 关闭来源弹层并以读模式打开 `ChatModal`（定位同一消息；若当前在 Agent 弹窗之上，ChatModal 以 z 105 打开，关闭后回到 Agent 弹窗且保留会话与滚动位置）；来源消息在当前用户不可读时（如权限变化）→ 弹层内显示 Empty：「无法查看该消息」+「你当前无权查看该消息，或消息已不存在。」+ [关闭] |
| 加载/错误 | 打开即显示骨架 3 张卡；失败 ErrorState + [重试]；Escape 可关闭 |

**与 `ChatModal` 的分工**：`SourceMessageModal` 是「看原话」的快速路径（720px，前后各 6 条 + 加载更早，单列卡片）；`ChatModal` 是完整会话阅读/回复（880px，带群成员、引用、回复、绑定问题）。两者标题/元信息/消息卡样式共享同一套消息卡组件。

#### 4.4.8 Agent 入口（WB-12，FR-WB-09 / FR-AGENT-01）

- 按钮：事件详情标题行右侧 `btn ai`「用 AI 助手分析」（`ai` 图标 16 + 文案，高 36，圆角 9）；hover 底 `#D8EEEF`；点击后：
  1. 打开全局 Agent 弹窗（`AG-10`），**新会话**（若当前已有空的新会话则复用，假设 A-04）；
  2. 输入框自动填入 `@this 分析当前事件`（实际文本由前端写入为 `@this` + 空格 + 预置短语「分析当前事件的进展、问题与下一步」，光标置于末尾可编辑）；
  3. 输入框上方上下文 chip：`@this` 事件 `YS-1102 · 高新区产业园三条专线中断`（带 target 图标，可点 × 移除；若在回复区已选择某问题，再附一个 chip：`问题 Q-101 · 三条专线复测是否完成`，类型 `QUESTION`）；
  4. 发送时前端把 `@this` 映射为结构化 `contextRefs: [{type: EVENT, id: 2}]`（及可选 QUESTION），文本中的 `@this` 保留展示；后端按当前用户权限重新解析（FR-WB-09/FR-AGENT-07）。
- 弹窗关闭后仍停留事件详情，不改变页面状态；发送后是否跳转不强制（Agent 回答内提供「在工作台查看事件」链接，若当前已在详情该链接隐藏或置灰）。

#### 4.4.9 状态、权限与异常（WB-11）

| 状态 | 展示 |
|---|---|
| 加载中 | 内容区骨架：标题 60%×28、进展块 180 高、回复卡 220 高、3 个分区标题 + 行骨架；顶部返回行保留 |
| 事件不存在 / 不可见（403/404） | 详情区 Empty：lock 52 + 「无法查看该事件」+「该事件不存在，或你当前无权查看。」+ [返回工作台] `primary`；不渲染任何事件内容 |
| 加载失败 | ErrorState（内容区）；[重试]；返回链接保留 |
| 无写权限/无可写会话 | 见 §4.4.3 只读态 |
| 管理员访问 | 路由守卫 → `/403`（不渲染详情） |
| 事件无问题 / 无任务 / 无证据 | 各分区 slim 空态（见上） |
| 草稿恢复 | 再次进入同一事件/同一问题/同一目标会话时恢复未发送草稿与引用 chips；Toast 不提示（静默恢复），草稿框右下显示「已恢复草稿」小字 1 次 |

#### 4.4.10 与原型差异

| 原型项 | 处置 | 说明 |
|---|---|---|
| 标题/编号/待处理标签 + 当前进展块（进展摘要/时间/来源/下一步/责任人） | 【保留】 | 版式按 token 规范重排；来源编号用 `EvidenceRef` |
| 回复与协作：关联问题、回复到、草稿、引用证据、发送 | 【保留】 | 引用证据改为显式「+ 引用证据」浮层选择目标会话内证据；新增关联问题提示条与成功提示条 |
| 接入「模拟提交」、二次确认弹窗、不真正发送 | 【删除】 | 正式版真实发送、问题状态真实更新（FR-WB-06/10、BR-14） |
| 内嵌分析 / 侧栏助手按钮与面板 | 【删除】 | 由标题行「用 AI 助手分析」打开统一 Agent 弹窗替代 |
| 限制/警告文案（no_forward 等复杂限制） | 【调整】 | 仅保留与权限/引用归属相关的可读提示；不再有“材料限制转发/模拟”类规则 |
| 四个可折叠 `<details>` 分区（事件进展/问题与协作/任务与待办/消息证据）+ 模拟增量 | 【调整】【删除】 | 改为默认展开的四个分区卡（默认显示前 N 条 + 展开）；模拟增量删除 |
| 「当前问题」切换按钮 | 【调整】 | 改为问题卡「选择该问题」链接 + 卡片「当前关联」标签 |
| 个人待办（仅在当前视图有效） | 【调整】 | 弹窗保留，字段事项+期限；持久化由后端负责（FR-WB-07） |
| 来源消息编号点击直接开会话弹窗 | 【调整】 | 先打开更轻的 `SourceMessageModal`，再「打开会话」进入 `ChatModal` |
| Agent 入口 | 【新增】 | 标题行「用 AI 助手分析」→ 全局弹窗 + `@this` |
| 只看我的任务 | 【保留】 | 放分区标题右侧，作为本地过滤 |
| 时点/范围/模拟增量/本地新增问题提示 | 【删除】 | — |

**需求映射**：FR-WB-05、FR-WB-06、FR-WB-07、FR-WB-08、FR-WB-09、FR-WB-10、FR-WB-11；FR-MSG-07、FR-MSG-10、FR-AGENT-01、FR-AGENT-05、FR-AGENT-06；BR-03、BR-04、BR-08、BR-13、BR-14；UC-04、UC-05。

---

### 4.5 消息页（MSG-01~06）

**画板**：`MSG-01 消息-默认会话 / P0`、`MSG-02 消息-@我筛选与搜索无结果 / P0`、`MSG-03 消息-会话信息弹层 / P0`、`MSG-04 消息-AI 总结入口 / P0`、`MSG-05 消息-发送中/失败/草稿保留 / P0`、`MSG-06 消息-只读/无会话/加载错误 / P0`

**目标**：在所属会话中高效查看与发送文本消息、引用回复、@ 提及；一个「AI 总结」入口打开统一 Agent 弹窗；不提供附件/已读/撤回/自动登记等非目标能力（FR-MSG-01~11）。

**入口/路由**：`/messages`（可选 `?cid=C004`）；侧栏「消息」；通讯录「发消息/打开会话」带 `cid` 跳转并选中。整页 `height: 100vh`，内部滚动，无页面级页头。

**布局（1440 基准）**

```
┌─ 212 侧栏 ─┬─ 会话列表 240–310px（bg #F7F8FA）──┬─ 会话区（白底，1fr）────────────────────────────┐
│ …          │ 消息  16/600            5 个会话   │ ┌ 会话头（高 ≥60，内距 12×18，底边框 line-2）───┐ │
│            │ [🔍 搜索会话名称、编号或最近消息  ] │ │ (群头) 高校保障群  15/600  群聊 · 12 人        │ │
│            │ [全部 5][群聊 3][单聊 2][@我 1]    │ │  [✦ AI 总结]  [ⓘ 会话信息]                     │ │
│            │ ┌────────────────────────────────┐ │ └───────────────────────────────────────────────┘ │
│            │ │ ◉ 高校保障群         14:20   @我│ │   ── 12月26日 ──                               │
│            │ │   张涛：已复测两所，第三所…      │ │  ◉ 张涛 运维人员 14:20                         │
│            │ ├────────────────────────────────┤ │  ┌ 已复测两所，第三所待今晚窗口。     ┐        │
│            │ │ ◉ 李敏              12-25 09:10 │ │  │ [回复 李敏：窗口确定了吗？]        │        │
│            │ │   我：收到，我确认一下           │ │  └────────────────────────────────────┘        │
│            │ │ …                              │ │                        ┌ 收到，我确认一下 ┐ 我 14:22│
│            │ └────────────────────────────────┘ │                        └──────────────────┘        │
│            │                                    │ ┌ 输入区（顶边框 line-2，内距 10×18）────────────┐ │
│            │                                    │ │ [引用 李敏：窗口确定了吗？ ×]                  │ │
│            │                                    │ │ [输入消息，Ctrl + Enter 发送…            ] [@][发送]│
│            │                                    │ └───────────────────────────────────────────────┘ │
└────────────┴────────────────────────────────────┴───────────────────────────────────────────────────┘
```

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 会话列表头部 | 标题「消息」16/600 + 右侧「N 个会话」12 `text.tertiary`（N 为当前用户可见会话总数） | 内距 14×14；下边框 `line-2` |
| 会话搜索框 | 高 34，圆角 8，白底，边框 `line`（聚焦 primary + ring），左图标 `search` 14，占位符「搜索会话名称、编号或最近消息」，有内容显示清空 × | 匹配范围：会话名、会话编号、最近一条消息摘要（FR-MSG-09），仅当前用户可见会话；防抖 250ms |
| 会话筛选 | 4 个筛选 chip：全部 / 群聊 / 单聊 / @我，带计数（`em` 10.5）；选中：primary 实底白字；计数为搜索过滤后各筛选的会话数 | 「@我」= 该会话最近 30 条可见消息中存在他人 `@我` |
| 会话项 | 头像 38（群=圆角方；单聊=圆）+ 标题 13.5/600（单行省略）+ 时间 11 `text.tertiary`（右对齐，`HH:mm` 或 `MM-DD`）；第二行：摘要 12 `text.tertiary` 单行省略（自己的消息前缀「我：」）+ `@我` 红胶囊（`color.badge.countBg`，白字 10.5/700，高 17） | 项高 60，内距 9×8，圆角 10，hover `#EEF3FA`；选中底 `color.bg.selected`；排序：最近活跃时间倒序（无消息会话按创建时间）；空消息会话摘要显示「还没有消息，发一条开始会话」（不显示 @我） |
| 会话头部 | 左：头像 38 + 标题 15/600（单行省略）+ 元信息行：类型与人数（群聊 `users` 图标 +「群聊 · 12 人」；单聊 `contacts` 图标 +「单聊」；12 `text.tertiary`）；只读时追加 `tag muted`「只读」 | 右：[AI 总结] `btn ai sm`（`ai` 图标 15 + 文案，高 30，圆角 8）+ [会话信息] iconbtn 34（`more` 20，`aria-label="会话信息"`，`aria-expanded`）。**无「AI 解读」按钮、无选中消息态** |
| 消息流 | 底白，内距 14×20；日期分隔（居中胶囊 11 `text.tertiary` 底 `#E7EDF5`，`M月D日`；跨年含年份）；每行：头像 28 + meta（姓名 12/600 角色色 + 职位 11 `text.tertiary` + 时间 11 `text.tertiary` + `@我` tag `primary`）+ 气泡 | 对方气泡：底 `#F4F6FA`，无边框，圆角 4 12 12 12，内距 8×11，最大宽 `min(78%, 620px)`，正文 13.5/1.62 `pre-wrap`；己方：右对齐，渐变 `#2B70E8→#1B63E0`，白字，圆角 12 4 12 12；系统内不显示任何「已送达/已读/撤回」标记；每条消息 hover（或键盘聚焦）在气泡下方/右侧显示 [引用] `link`（quote 图标 12） |
| 引用预览（消息内） | 气泡内顶部块：左边框 2px（对方 `rgba(120,140,170,.6)`，己方 `rgba(255,255,255,.7)`），内距 0 0 0 6，字号 11.5，单行省略：`{被引用人姓名}：{摘要 ≤44 字}` | 整块可点击：滚动到被引用消息并闪烁高亮 1.2s（底色 `#FFF8EA` → 透明）；被引用消息不在当前已加载分页内时，先自动加载到该消息再定位；若已不可见（权限变化）则 Toast「原消息当前不可查看」 |
| 消息流顶部 | 「加载更早消息」`link` 12.5（不可用时禁用）+ 「共 N 条 · 已显示最近 M 条」12 `text.tertiary` | 默认加载最近 30 条（`dataLimits.messagePageSize`）；每次向前加载 30 条并保持滚动位置 |
| 引用回复条（输入区上方） | 当设置引用对象时显示：底 `#F3F6FC`，边框 `line`，圆角 8，内距 6×10，12.5px：`回复 {姓名}：{摘要 ≤40 字}` + 右侧 [×]（移除引用，tooltip「取消引用」） | 点击「引用」后自动聚焦输入框；Esc 也可取消引用（输入框为空时） |
| 输入区 | Textarea 自适应高度 min 46 / max 140，内距 8×10，圆角 10，底 `#FAFBFD`，placeholder「输入消息，Ctrl + Enter 发送…」；右侧纵向：[@] iconbtn 34（tooltip「提及成员」）+ [发送] `primary`（icon `send` 15 + 文案，高 36） | 发送中：按钮「发送中…」loading + 输入禁用；空文本时按钮仍可点但触发 Toast「请输入消息内容」并聚焦输入框（或直接 disabled——取**保留可点 + Toast 提示**，便于键盘用户获得反馈） |
| @ 候选浮层 | 点击 [@] 或在输入框输入 `@` 触发：Popover 宽 240，最大高 260，可滚动；项：头像 xs + 姓名 + 职位（12 `text.tertiary`）；按输入过滤（`@` 后文字）；↑↓ 选择，Enter/Tab 确认，Esc 关闭 | 候选人仅限当前会话活跃成员且排除自己；选中后在光标处插入 `@姓名 ` 并记录该成员为 mention；发送时若文本已不含「@姓名」（被删改）则剔除对应 mention；无候选时显示「没有匹配的成员」 |
| 会话信息弹层（MSG-03） | Popover 宽 330，锚定头部右侧，圆角 12，`shadow.pop`，内距 12×14：标题「会话信息」+ 关闭 ×；`kvdl` 两行：类型（群聊/单聊）、成员数（N 人）；「成员」标题 + 成员 chips（头像 xs 22 + 姓名 11.5，最多 12 个，超出「等 N 人」，chips 不点击，hover title 显示「姓名 · 职位」）；分隔线；「相关事项」标题 + 该会话关联且当前用户可见的问题列表（标题单行省略 + 状态 tag 12px，点击跳转 `/work/event/{eventId}?issue={questionId}`，无可见父事件则跳转 `/work/question/{questionId}` 并关闭弹层）；空：「该会话暂无关联的问题」；底部说明 11.5 `text.tertiary`：「仅显示你有权查看的成员与消息。」 | 无「在云网办公中继续追问」按钮、无跨部门申请面板、无「经理查看」；点击外部/Esc 关闭并归还焦点；内容过长时弹层内滚动（max-height `calc(100% - 76px)`） |

**关键交互**

1. 进入页面：有 `cid` 且可见则选中；否则选最近活跃会话；无任何会话 → 空态（见下）。加载最近 30 条后滚动到底部（首次无动画）。
2. 切换会话：清空引用条；草稿与引用按会话分别保留（会话草稿键 `用户+会话`）；`@我` 胶囊为信息性标记（**不是未读**），打开会话不消除（无已读模型，假设 A-08；hover title「最近 30 条消息中有 @ 你的内容」）。
3. 发送：点击 [发送] 或输入框 Ctrl/⌘ + Enter（输入法组合中不触发）；空内容 → Toast「请输入消息内容」+ 聚焦；成功 → 乐观追加到末尾（服务端返回消息后替换为权威数据）、滚动到底部、清空输入/引用/@ 选中、会话列表该项摘要与时间更新并移到顶部、Toast「已发送」；幂等命中（重复提交返回原消息）→ 视同成功，不重复追加；失败 → 保留草稿、引用、@ 选择，输入区上方 danger banner「发送失败，内容已保留，请重试」+ [重试]；发送中禁止再次提交。
4. 引用回复：点击消息 [引用]（回复态再点同一条可取消）→ 输入区上方出现引用条；发送后消息带引用预览；点击消息内引用预览定位原文。
5. @ 提及：见上表；`@我` 标签仅对「当前用户被提及且非本人发送」的消息显示。
6. AI 总结（MSG-04）：点击 [AI 总结] → 打开全局 Agent 弹窗（`AG-11`）：**新会话**（若已有空新会话则复用）+ 上下文 chip「会话 · {会话名}（{群聊/单聊}）」+ 输入框预填「总结当前会话的要点、进展与待办」（不自动发送，假设 A-04/A-06）；消息页保持原状不跳转；若当前有未发送草稿/引用，草稿保留；不修改任何问题状态；**不打开抽屉、不写入任何本地规则**。
7. 会话信息：点击 [会话信息] 切换弹层显隐；点击相关事项 → 关闭弹层并跳转工作台详情；点击外部/Esc 关闭。
8. 窄屏（<768）：单视图；点击会话 → 显示会话区（顶部出现返回按钮 `arrowl`），返回显示列表；`?cid=` 直达会话区。

**状态**

| 状态 | 展示 |
|---|---|
| 加载中 | 左：会话项骨架 5 行；右：头部骨架 + 消息气泡骨架 4 条（不转圈） |
| 无可访问会话 | 整页 Empty（白底居中）：`msgs` 图标 + 「还没有可访问的会话」+「当你加入群聊或收到单聊后，会话会显示在这里。」（无按钮） |
| 搜索无结果 | 会话列表区 slim 空态：search 图标 + 「没有匹配的会话」+ [清空搜索] `link` |
| 筛选无结果（如 @我） | 会话列表区 slim 空态：「暂无 @ 你的会话」/「暂无群聊会话」/「暂无单聊会话」 |
| 会话无消息 | 消息流居中提示：`msgs` 图标 26 + 「还没有消息，发第一条消息开始会话吧。」；输入区正常可用 |
| 消息加载中（切换会话） | 消息流骨架 4 条；输入区禁用；失败 → 消息流 ErrorState + [重试] |
| 发送中 | 发送按钮 loading「发送中…」、输入框与 @ 按钮禁用，引用条保留（成功后清除） |
| 发送失败 | 输入区上方 danger banner（原因 + [重试]），草稿/引用/@ 完整保留 |
| 只读 | 输入区替换为只读条：lock 图标 15 + 「当前为只读状态，不能在该会话发送消息。」（底白，顶边框，高 56，居中）；会话头部显示 `只读` tag；[AI 总结] 是否可用？只读会话仍可总结（只读工具）→ **保留可用** |
| 会话不存在/非成员（403/404，含 `?cid=` 无效） | 右侧会话区 Empty：lock + 「无法查看该会话」+「该会话不存在，或你不是会话成员。」+ [返回消息首页] `soft`；左侧列表保持 |
| 网络断开/接口异常 | 会话区 ErrorState + [重试]；不丢失已输入草稿 |

**与原型差异**

| 原型项 | 处置 | 说明 |
|---|---|---|
| 会话列表（按最近活跃倒序、摘要、时间、@我 角标） | 【保留】 | 角标改为 `@我` 药丸；不引入未读数 |
| 筛选（全部/群聊/单聊/@我 带计数）+ 会话搜索 | 【保留】 | 搜索明确为会话级（名称/编号/最近消息） |
| 会话头部（标题/类型/人数/可见数/锁定提示） | 【调整】 | 精简为类型·人数；去掉「可见消息数」盾牌图标堆叠；新增 [AI 总结] 文本按钮；删除 [AI 解读] |
| 消息流（日期分隔、头像、姓名/职位/时间、引用预览、己方右对齐） | 【保留】 | 视觉按 token 重画；去掉“已送达（模拟）/对方已读”标签与「人工答复」演示标签（改为「问题答复」仅在来自问题答复时可选显示） |
| 点击气泡选中消息 + AI 解读 | 【删除】 | N 项；气泡不再有选中态；改为 hover 显示 [引用] |
| 发送（Ctrl+Enter、空内容提示、发送后更新列表） | 【保留】 | 新增发送中/失败保留草稿 + 重试；幂等命中不重复追加 |
| @ 成员 | 【调整】 | 新增显式 [@] 按钮与候选浮层（原型聊天页未提供 @ 交互） |
| AI 总结抽屉（本地规则、带过程/免责声明） | 【删除】 | 改为 [AI 总结] 打开统一 Agent 弹窗（`summarize_conversation`） |
| 系统已自动登记问题提示条 / 自动登记问题 | 【删除】 | N 项；不自动创建问题单 |
| 会话信息弹层（成员/可见数/相关事项/继续追问/授权申请） | 【调整】 | 保留成员 chips 与相关事项（可跳工作台）；删除「在云网办公中继续追问」、跨部门查阅申请、经理查看下属私聊 |
| 模拟发送异常 / 模拟事件 / 已读模拟 | 【删除】 | X 项 |
| 右侧三栏/消息 AI 抽屉布局 | 【删除】 | 保持两栏满屏（会话列表 + 会话区） |

**需求映射**：FR-MSG-01、FR-MSG-02、FR-MSG-03、FR-MSG-04、FR-MSG-05、FR-MSG-06、FR-MSG-07、FR-MSG-08、FR-MSG-09、FR-MSG-10、FR-MSG-11；FR-AGENT-01、FR-AGENT-05；BR-02、BR-12、BR-13、BR-14；UC-02、UC-06。

---

### 4.6 会话弹窗（CHAT-01~05）

**画板**：`CHAT-01 会话弹窗-阅读模式 / P0`、`CHAT-02 会话弹窗-回复模式 / P0`、`CHAT-03 会话弹窗-引用@与发送失败 / P0`、`CHAT-04 会话弹窗-绑定问题答复成功 / P0`、`CHAT-05 会话弹窗-只读/受限 / P0`

**目标**：在不离开工作台/Agent 上下文的前提下定位阅读来源消息并可对其绑定会话回复；绑定问题时答复即置为「已回复 · 待确认」（FR-MSG-07、FR-MSG-10、FR-WB-06/08、BR-14）。

**入口**：仅由 `SourceMessageModal` 的 [打开会话]、工作台回复成功提示条 [查看会话]、Agent 证据引用中的 [打开会话] 打开；不提供独立导航入口（消息页直接看会话）。打开时携带 `cid`、锚点 `mid`、可选 `questionId`（绑定问题）、初始模式（默认 `read`；从「去回复/查看会话」可 `reply`）。

**布局（880px 宽，居中；1440 基准下最大高 940）**

```
┌─ 会话弹窗 880×≤940（圆角 14，shadow.modal，z 100/105）──────────────────────────────┐
│ 高校保障群  16/600   [群聊] 黄博 · 一线员工  可读   事件 YS-1102 · 问题 Q-101   [×] │ 头：内距 12×16，底 #FAFBFE
├─────────────────────────────────────────────────────────────────────────────────────┤
│ 加载更早  共 42 条，当前显示第 14–31 条                                              │ 消息区（可滚动，底 #F7F9FC）
│ ┌ 消息卡（白，1px line，圆角 10，内距 8×10）────────────────────────────────────┐   │
│ │ 张涛  运维人员                              12-26 14:20  [定位消息]           │   │  ← anchor：底 #F0F5FF 边框 #709BEE 左 3px 主色
│ │ ↪ 回复 李敏：今晚窗口能确认吗？                                                 │   │  ← 引用预览可点击定位
│ │ 已复测两所，第三所待今晚 22:00 窗口复测。                                       │   │
│ │ [引用这句]  MA000803                                            [问题答复]      │   │
│ └────────────────────────────────────────────────────────────────────────────────┘   │
│ …                                                                                   │
├─────────────────────────────────────────────────────────────────────────────────────┤
│ 阅读模式：只查看，不会发出任何消息                                    [去回复]        │ 读模式底栏
└─────────────────────────────────────────────────────────────────────────────────────┘
 回复模式时底栏替换为：
┌ 发往：高校保障群（群聊） · 当前账号可发送                                            │
│ ℹ 这是问题 Q-101 的答复：发出后问题将标记为「已回复 · 待确认」。                        │ 绑定条（无开关）
│ 点名  (不点名) (@张涛（责任人）) (@李敏) …   仅提醒被点名的人                          │ 仅群聊
│ 引用 张涛：「已复测两所，第三所待今晚…」  [移除引用]                                     │ 可无
│ ┌ 输入回复内容，Ctrl + Enter 发送…（3 行）──────────────────────────────────────┐   │
│ └────────────────────────────────────────────────────────────────────────────────┘   │
│ (错误提示条：未能发送：{原因} + [重试])                                               │
│ 提示：发送前会由服务端校验会话可写与引用归属。              [返回阅读] [发送]           │
└─────────────────────────────────────────────────────────────────────────────────────┘
```

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 头部 | 标题 16/600（单行省略）；元信息：类型 tag（群聊 `info` / 单聊 `muted`）、当前用户「{姓名} · {角色}」、可读状态「可读」`ok` 文本；绑定信息「事件 YS-1102 · 问题 Q-101」（无绑定则不显示）；右上关闭 ×（iconbtn 34，`aria-label="关闭会话窗"`） | 底 `#FAFBFE`，底边框 `line`，内距 12×16；不含「主管查看/授权时间窗/模拟」类标签 |
| 消息区工具条 | 「加载更早」`link`（顶部无更多时禁用）+ 「共 N 条，当前显示第 a–b 条」12 `text.tertiary` | 每次加载 12 条；加载后保持当前定位居中 |
| 消息卡 | meta：发言人（600 角色色）+ 职位（11 `text.tertiary`）+ 时间（12 `text.tertiary`，右对齐）+（anchor 时）`定位消息` tag `primary`；引用预览（若有 reply）：左 2px 边条灰底块，`↪ 回复 {姓名}：{摘要 ≤40}`，点击跳到被引用消息并闪烁；正文 13.5/1.6 `pre-wrap`；footer：左侧 [引用这句] `link`（reply 模式可点；read 模式隐藏或禁用）+ 消息编号（11.5 code `text.tertiary`）；右侧（若为问题答复）`tag info`「问题答复」 | anchor 卡：底 `#F0F5FF`，边框 `#709BEE`，左侧 3px `brand.primary` 内阴影；己方消息浅蓝底 `#F6FAFF` 边框 `#C9D9F6` |
| 阅读模式底栏 | 左：「阅读模式 · 只查看，不会发出任何消息」12 `text.tertiary`；右：[去回复] `primary`（可写时可用；不可写时 disabled + tooltip「当前账号不能在该会话发送消息」） | 高约 54，顶边框，白底，内距 10×16 |
| 回复模式 · 发往行 | 「发往：{会话名}（{群聊/单聊}） · 当前账号可发送」（可发送 `ok` 色） | 固定发往当前会话，**无渠道切换 tab**（无原群/私聊/会商/会商回原群） |
| 回复模式 · 绑定条 | 绑定问题：info/primary 浅底条（底 `#EBF2FF`，字 `#174EA6` `#1F4FBF`? 用 `color.text.onPrimarySoft`）：「这是问题 Q-101 的答复：发出后问题将标记为「已回复 · 待确认」。」；未绑定：neutral 条（底 `#F7F9FC`）：「此会话未绑定问题：发送普通消息不会改变任何问题状态。」 | **没有「正式答复/仅发消息」开关**、没有提问人可达性提示或警告 |
| 回复模式 · 点名行 | 仅群聊显示：标签「点名」+ chips：「不点名」+ 活跃成员（排除自己，最多 8 个，责任人优先并标注「（责任人）」）+ 已选但已不在群的成员（如有，标注「（已不在群）」）；chip 选中样式 `primarySoft` 底 + primary 边框 + primary 字；说明 12 `text.tertiary`「仅提醒被点名的人」 | 默认不点名；若从工作台带责任人进入且责任人仍为活跃成员，可预选该责任人（沿用原型，可取消） |
| 回复模式 · 引用条 | 引用对象存在时显示：`引用 {姓名}：「{摘要 ≤40}」` + [移除引用] `link` | 默认：从来源消息带入锚点消息作为引用（可移除）；reply 模式点击其它消息 [引用这句] 可替换引用；同一会话内校验（正常恒满足） |
| 回复模式 · 文本域 | 3 行，min 84px，可垂直拉升；placeholder「输入回复内容，Ctrl + Enter 发送」；最大 2000 字；草稿键：`用户 + 会话 + 问题(可空)`；失败/关闭后保留 | 回复失败重开弹窗时草稿恢复 |
| 回复模式 · 错误条 | 位于文本域下方：danger 条「未能发送：{可读原因}」（会话不可写 / 引用不合法 / 网络异常 / 内容过长等） | 保留文本、点名、引用与草稿 |
| 回复模式 · 底栏 | 左：「Ctrl + Enter 发送」12 `text.tertiary` +（绑定问题时）小字「答复后将通知状态更新」不写；右：[返回阅读] `ghost`、[发送] `primary`（高 34；不可写或空文本时 disabled；发送中「发送中…」loading） | 空文本点击禁用态不发请求；Enter 默认换行，Ctrl/⌘+Enter 发送 |

**关键交互**

1. 打开：定位锚点消息并滚动居中（无锚点时滚到底部）；`read` 模式焦点在关闭按钮；`reply` 模式焦点在文本域；加载前后各 6 条上下文（共 12 条，更多点「加载更早」）。
2. 阅读→回复：点击 [去回复] 切到回复模式；若带入的锚点/来源问题存在则默认引用锚点消息；点消息卡 [引用这句] 也可直接进入回复模式并引用该消息。
3. 发送（点击或 Ctrl/⌘ + Enter）：
   - 按钮 loading，控件禁用；成功：消息追加到列表末尾并高亮，滚动到底部；清空文本/点名/引用（引用是否保留？——清空）；草稿清除；若绑定问题：绑定条切换为成功态 6 秒：「已答复，问题 Q-101 已标记为「已回复 · 待确认」」并 Toast 同文案；未绑定：Toast「消息已发送」。
   - 重复提交/幂等命中：按成功处理，不重复追加。
   - 失败：错误条 + 保留全部输入；不关闭弹窗。
4. 关闭：× / Esc / 点击遮罩（非发送中）；草稿自动保留；关闭后焦点回到触发按钮；若由 Agent 弹窗打开（嵌套），回到 Agent 且保留其会话状态。
5. 状态联动：发送成功后，若底层工作台详情仍打开，其问题状态、答复摘要随数据刷新（返回页面时重新拉取或由全局状态更新）。

**状态**

| 状态 | 展示 |
|---|---|
| 加载消息 | 消息区骨架 4 张卡；工具条保留 |
| 加载更早 | 顶部 [加载更早] 变为「加载中…」；完成后保持滚动位置 |
| 无消息 | 消息区居中 slim：「还没有消息。」 |
| 只读（不可写） | 底栏只读文本「当前为只读状态，不能在该会话发送消息。」；[去回复] disabled；若从 reply 模式进入则自动回退 read |
| 无权/受限（CHAT-05） | 消息区显示受限块（底 `#FDF2F0`，虚线边框 `danger`，圆角 10，内距 14）：「无权查看该会话」+「你已不是该会话成员，或会话不存在；原消息内容不会显示。」；底栏仅 [关闭]；不发起任何发送 |
| 发送中 | 按钮 loading；点名/引用/文本域禁用 |
| 发送失败 | 错误条（原因 + 可选 [重试] 按钮）；输入完整保留 |
| 引用目标已不可见 | 引用条显示「引用的消息当前不可查看」+ 移除引用按钮（正常同会话内不会出现，权限变化兜底） |

**与原型差异**

| 原型项 | 处置 | 说明 |
|---|---|---|
| 阅读模式 + 锚点定位 + 加载更早 + 引用这句 + Ctrl+Enter + 草稿按会话隔离 | 【保留】 | 视觉用统一消息卡 |
| 回复模式渠道切换（原群/私聊/会商/会商回原群） | 【删除】 | 固定发往当前会话；回复渠道选择只在工作台回复区（已有可写会话） |
| 正式答复/仅发消息开关 + 提问人可达性判断 + 二次核对 | 【删除】 | 绑定问题即答复即置「已回复 · 待确认」（BR-14）；不设开关 |
| 未绑定问题的“仅发消息”提示 | 【保留改文案】 | 改为 neutral 提示条 |
| 消息已送达（模拟）/对方已读/模拟事件/模拟发送异常/撤权/退群演示 | 【删除】 | X 项 |
| 帮我拟稿（本地规则）/ 助手建议卡 / 采纳草稿 | 【删除】 | 统一由 Agent 弹窗 + `draft_reply` Tool 实现（P0 无独立按钮） |
| 发送前二次确认面板 | 【删除】 | 服务端校验 + 错误条；行内预检（空文本/不可写）禁用按钮 |
| 问题绑定标识 | 【保留改呈现】 | 头部显示「事件 · 问题」，回复区为绑定条 |
| 草稿按登录人/会话/事件/问题隔离 | 【保留】 | 前端会话态保存 |

**需求映射**：FR-MSG-03、FR-MSG-04、FR-MSG-05、FR-MSG-06、FR-MSG-07、FR-MSG-10、FR-MSG-11；FR-WB-06、FR-WB-08；BR-04、BR-13、BR-14；UC-02、UC-04。

---

### 4.7 通讯录（DIR-01~04）

**画板**：`DIR-01 通讯录-人员列表 / P0`、`DIR-02 通讯录-群聊列表 / P0`、`DIR-03 资料卡 / P0`、`DIR-04 通讯录-搜索无结果/停用/加载错误 / P0`

**目标**：按部门/群聊浏览同事与群组、搜索人员、查看资料卡、从资料卡发起单聊并进入会话（FR-DIR-01~05）。

**入口/路由**：`/directory`；侧栏「通讯录」。仅业务用户可见；管理员无入口（假设 A-02）。

**布局（1440 基准）**

```
┌─ 212 侧栏 ─┬─ 部门侧栏 236px（bg #F7F8FA，右框 line）─┬─ 主区（白底）─────────────────────────────────┐
│ …          │ 通讯录 17/600                          │ ┌ 工具条（sticky 顶，内距 10×16，底边框 line）┐ │
│            │ 共 20 位成员 · 6 个部门                 │ │ [🔍 搜索姓名、部门、岗位或角色      ]  全部成员 · 20 人│ │
│            │ ─────────────────────────────────────  │ └─────────────────────────────────────────────┘ │
│            │ ◉ 全部成员                        20    │  姓名 / 角色        岗位        部门       直属主管   操作      │
│            │ ▣ 云网运营部                       4    │  ◉ 黄博 [一线员工]  客户经理   云网运营部   王磊     [查看资料][发消息]│
│            │ ▣ 网络监控中心                     3    │  ◉ 张涛 [运维人员]  值班主管   网络监控中心 王磊     [查看资料][发消息]│
│            │ ▣ 传输维护中心                     2    │  …（停用账号整行弱化 + [已停用] tag，[发消息] 禁用）           │
│            │ …                                      │                                                               │
│            │ ─────────────────────────────────────  │                                                               │
│            │ ✉ 群聊                            4    │                                                               │
│            │ 只显示你所在或可查看的群聊；             │                                                               │
│            │ 同事资料仅用于内部协作。                 │                                                               │
└────────────┴────────────────────────────────────────┴───────────────────────────────────────────────────────────────┘
```

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 部门侧栏头部 | 标题「通讯录」17/600；副标题「共 N 位成员 · M 个部门」11.5 `text.tertiary` | 内距 0 6 下距 10，底边框 `line`；N/M 仅统计业务账号（不含系统管理员账号，假设 A-02） |
| 部门项 | 图标 16 + 名称 13 + 计数（右对齐 11.5 `text.tertiary`）；「全部成员」用 `users` 图标，部门用 `building` 图标 | 顺序：全部成员 → 各部门（按后端部门排序，如云网运营部/网络监控中心/传输维护中心/信息化部/政企客户部/平台运维）→ 分隔线 → 群聊（数量=当前用户可见且有消息的群聊数，或可见群聊数；取**当前用户可查看的群聊数**并标注）；选中：底 `primarySoft` 字 `primary` 600；hover `#F1F5FA` |
| 侧栏底部说明 | 盾牌 13 + 「只显示你所在或可查看的群聊；同事资料仅用于内部协作。」11 `text.tertiary` | — |
| 主区工具条 | 搜索框（高 34，左图标 15，placeholder 人员 tab「搜索姓名、部门、岗位或角色」/ 群聊 tab「搜索群聊名称或编号」；防抖 250ms，局部刷新列表）；右侧计数「{部门名或全部成员} · N 人」（群聊：「群聊 · N 个」） | sticky 顶部，白底，底边框 `line`，z 5 |
| 人员列表表头 | 列：姓名 / 角色、岗位、部门、直属主管、操作；11.5/600 `text.tertiary`，底 `#FAFBFD`，高 36；行高约 56，行间线 `line-2`，hover `#F7FAFF` | 列宽：`minmax(200px,1.25fr) minmax(120px,.9fr) minmax(120px,.9fr) minmax(90px,.6fr) auto`；<1280 隐藏「直属主管」列 |
| 人员行 | 头像 38 + 姓名 13.5/600 + RoleTag（+ 停用账号加 `tag muted`「已停用」）；岗位/部门/直属主管（12.5 `text.secondary`，空显示 `—`）；操作：[查看资料] `btn sm`（icon `eye` 14）+ [发消息] `btn sm soft`（icon `msgs` 14） | 停用行：整行 `opacity .68`；[发消息] disabled + title「账号已停用，无法发起会话」；当前登录用户行：[发消息] 位置显示 `tag primary`「当前账号」（**不叫「当前身份」**） |
| 群聊列表（DIR-02） | 每行：群头像 38（圆角方）+ 群名 13.5/600 + 「{群编号} · N 位成员 · {最近消息摘要 ≤48 字}」12 `text.tertiary`；右侧：最近时间 11.5 `text.tertiary` + [打开会话] `btn sm primary`（icon `msgs` 14） | 仅列出当前用户可查看的群聊（成员关系）；按最近活跃倒序；无消息群聊也可显示（摘要「暂无可见消息」）或由后端过滤；点击 [打开会话] 跳转 `/messages?cid={cid}` |
| 资料卡（DIR-03） | 弹窗 `size.modal.sm` 580px：头部头像 xl 64 + 姓名 18/600 + 「{岗位} · {部门}」13 + 标签行（RoleTag + 状态：启用 `tag ok`「启用中」/ 停用 `tag muted`「账号已停用」）；`kvdl` 两列：账号编号（code）、部门、岗位、直属主管（空 `—`）、角色；「共同群聊（N）」：可点击 chip 列表（`primarySoft` 选中风格），空则「当前账号与该同事暂无共同群聊」；底栏 [关闭] `ghost` +（非本人且启用）[发消息] `primary`（icon `msgs` 15） | 不显示联系方式（原型无则不加）；不显示“共同可见群聊”以外的授权信息 |
| 发起单聊 | 资料卡/人员行 [发消息]：后端获取或创建与目标用户的单聊（`DIRECT`）→ 前端跳转 `/messages?cid={dmCid}` 并选中会话；Toast「已打开与 {姓名} 的会话」；若目标停用/非业务用户/失败 → 错误提示（行内或 Toast）不跳转 | 不出现本地新建会话/会商群；与管理员账号不提供单聊 |

**关键交互**

1. 点击部门/群聊项：切换选中，页码/滚动回顶，列表加载（局部重绘或请求）；搜索词保留（切换部门时保留搜索词，可预期）。
2. 搜索：输入防抖 250ms，按姓名、部门、岗位、角色、账号搜索；清空恢复；无结果显示空态。
3. [查看资料]：打开资料卡；焦点入弹窗、Esc/遮罩关闭、关闭归还焦点；共同群聊 chip 点击 → 关闭资料卡并跳转 `/messages?cid=`。
4. [发消息]：按钮 loading（防重复创建）；成功跳转消息页；失败 Toast 可读原因。
5. 群聊 tab：点击左侧「群聊」或直接 `?tab=groups`。
6. 窄屏：侧栏转顶部横向部门 chips 可横向滚动；人员行变为两行卡片（行 1：头像+姓名+角色+操作；行 2：岗位 · 部门 · 直属主管）；表头隐藏。

**状态**

| 状态 | 展示 |
|---|---|
| 加载中 | 人员列表骨架 6 行（头像圆 + 两段文字）；计数占位 |
| 无匹配人员 | Empty：「没有匹配的成员」+「换个关键词，或选择其他部门。」+ [清空搜索] `link` |
| 无匹配群聊 | Empty：「没有匹配的群聊」+「清空搜索关键词后重试。」+ [清空搜索] `link` |
| 部门为空 | slim 空态：「该部门暂无成员」 |
| 加载失败 | 主区 ErrorState：「成员列表加载失败」+ [重试]；侧栏保留 |
| 停用账号 | 行弱化 + `已停用` tag；资料卡状态为停用、无 [发消息]；行内按钮 disabled + tooltip |
| 发起单聊中/失败 | 按钮 loading「正在打开…」/ Toast 或资料卡内 danger 条 |
| 当前账号本人 | 资料卡仅 [关闭]；行内显示「当前账号」tag |

**与原型差异**

| 原型项 | 处置 | 说明 |
|---|---|---|
| 部门侧栏（全部成员 + 各部门计数 + 群聊 + 说明） | 【保留】 | 文案微调；群聊数口径明确为可查看群聊数 |
| 人员列表（姓名/角色/停用标/岗位/部门/直属主管/操作） | 【保留】 | 「当前身份」→「当前账号」；停用账号 [发消息] 禁用并给 tooltip；不展示管理员账号 |
| 人员搜索 | 【保留】 | 防抖；清空 ×；空态 |
| 群聊列表（群名/编号/成员数/摘要/最近时间/打开会话） | 【保留】 | 文案去演示化 |
| 资料卡（头像/姓名/岗位/部门/角色/状态/编号/主管/共同群聊/发消息） | 【保留】 | 共同群聊可点；停用/本人隐藏发消息 |
| 发起本地私聊并跳消息页 | 【调整】 | 后端获取或创建 DIRECT 会话后跳转；审计由后端记录 |
| 管理员通讯录 | 【删除】 | 管理员无入口（假设 A-02，见 §9） |

**需求映射**：FR-DIR-01、FR-DIR-02、FR-DIR-03、FR-DIR-04、FR-DIR-05；FR-MSG-01；BR-02、BR-08；UC-03。

---

### 4.8 全局 Agent 弹窗（AG-01~12，重点）

> 本节为迁移前基线。Iter 3 在左侧常驻同一个 Agent。事件概览卡与原消息定位参见 §4.4 图 04～06；业务页不再提供「AI 总结」「用 AI 助手分析」按钮或自动新建对话、预填上下文的操作。总结与分析能力保留，由用户在左侧提问、使用预置能力或显式引用对象。

**画板**：`AG-01 Agent 弹窗-空态（全局入口）/ P0`、`AG-02 Agent 弹窗-多轮对话与证据引用 / P0`、`AG-03 Agent 弹窗-流式生成中 / P0`、`AG-04 Agent 弹窗-只读 Tool 与执行过程 / P0`、`AG-05 Agent 弹窗-写入确认卡片（等待确认）/ P0`、`AG-06 Agent 弹窗-已确认执行中/成功 / P0`、`AG-07 Agent 弹窗-已取消/已超时 / P0`、`AG-08 Agent 弹窗-失败/停止/重试 / P0`、`AG-09 Agent 弹窗-历史会话 / P0`、`AG-10 Agent 弹窗-@this 事件分析（工作台入口）/ P0`、`AG-11 Agent 弹窗-消息 AI 总结（消息入口）/ P0`、`AG-12 Agent 弹窗-异常与权限拒绝 / P0`

**目标**：用**一个**通用 Agent 弹窗 + 上下文 chip + 技能 + Tool 白名单承接全部 AI 场景；流式输出并按时间线实时展示可核对的执行过程（步骤/Tool/参数摘要/结果/审批/错误）；任何写入 Tool 必须先由当前用户确认；只基于当前用户可见的内容作答，不编造证据（FR-AGENT-01~09、BR-05/06/07）。

**入口/路由**：无独立路由；入口与上下文规则见 §4.8.1。

#### 4.8.1 定位、入口与边界

- **唯一 Agent 运行时 + 唯一弹窗**：没有独立页面/路由/URL；所有场景共用同一弹窗与同一套消息、执行过程时间线、审批卡片、证据引用组件（FR-AGENT-01）。
- 弹窗只服务业务用户；系统管理员无入口，直接调用接口返回 403 并展示可读错误（不在管理端渲染弹窗）。
- 场景能力全部来自后端注册 Tool（P0：`analyze_event`、`summarize_conversation`、`draft_reply` 只读；`create_question`、`create_task` 写入需确认）；界面**不出现**“检索范围/知识库/向量/本地规则/意图/Skill 选择器/个人记忆/个人 Skill”等入口（FR-AGENT-05、§1.3）。

| 入口 | 位置 | 打开后会话 | 上下文 chip（ContextChip） | 输入框预填 | 自动发送 |
|---|---|---|---|---|---|
| 全局入口 | 侧栏「AI 助手」按钮（SHELL-01/02） | 恢复当前/最近一次会话；无历史则空态新会话 | 无 | 空 | 否 |
| 工作台事件分析（WB-12） | 事件详情标题行 [用 AI 助手分析] | **新会话**（若当前已是空的新会话则复用，假设 A-04） | `@this` 事件 `{eventCode} · {事件标题}`；若回复区已选问题，追加 `问题 {Q-xxx} · {标题}` | `@this 分析当前事件的进展、问题与下一步`（`@this` 保留为文本，光标置末尾） | 否（用户可改后发送） |
| 消息 AI 总结（MSG-04） | 消息页会话头部 [AI 总结] | **新会话**（同上复用规则） | `会话 · {会话名}（{群聊/单聊}）` | `总结当前会话的要点、进展与待办` | 否 |
| 新建对话 | 弹窗头部 [新建对话] | 新建空会话 | 无 | 空 | — |
| 历史会话 | 弹窗头部 [历史] → 选会话 | 打开所选会话（只读回放历史消息与执行过程） | 该会话历史消息自带的 chip | 空 | — |

**不在弹窗内的入口（明确删除）**：独立 AI 页面、旧「AI 提问」、消息页 AI 解读/单条消息解读、会话弹窗「帮我拟稿」、工作台内嵌/侧栏助手、快捷任务卡片（群聊总结/事件分析/我的待办/工作简报）、检索范围下拉、个人记忆与偏好、个人 Skill。快捷任务后续可通过 P1 Skill/Tool 扩展，P0 不做（§4.10.3）。

#### 4.8.2 弹窗布局（1440 基准）

```
┌─ Agent 弹窗 860×min(86dvh, 820px)  圆角 16  shadow.agent  z 95 ──────────────────────────────┐
│ ┌ 头部 高 56（内距 0 16，底边框 line）────────────────────────────────────────────────────┐ │
│ │ [☰历史]  ✦(渐变徽标 30)  AI 助手 16/600   [状态/标题 12 tertiary]   [＋新建对话]  [×]    │ │
│ ├──────────────┬──────────────────────────────────────────────────────────────────────────┤ │
│ │ 历史会话 232px│ 对话区（bg #FBFCFE；内距 18×24；滚动）                                     │ │
│ │ (可收起)      │  ┌ 用户消息（右对齐）─────────────────────────────────────────────────┐  │ │
│ │ [搜索对话标题]│  │ [@this 事件 YS-1102 · … ×]                         ┌ 气泡 渐变蓝 ┐ │  │ │
│ │ ┌──────────┐ │  │                                                    │ @this 分析当前事件… │ │  │ │
│ │ │● 当前会话 │ │  │                                                    └──────────────┘ 14:20│ │ │
│ │ │ 分析YS-1102│ │  └──────────────────────────────────────────────────────────────────────┘  │ │
│ │ │ 12-27 14:20│ │                                                                        │ │
│ │ │ 2 问    🗑 │ │  ┌ AI 回答卡（白，1px line，圆角 4 13 13 13，内距 12×14）──────────────┐  │ │
│ │ ├──────────┤ │  │ ✦ AI 助手   [已完成]   14:20 · 技能 事件分析（若有）                    │  │ │
│ │ │ 总结高校群 │ │  │ ▸ 执行过程 · 3 步 · 1 次工具调用 · 6.4s                        ⌄    │  │ │
│ │ │ 12-26 10:02│ │  │ ──（展开时见下方时间线；生成中默认展开，完成后折叠为摘要行）──       │  │ │
│ │ │ 1 问    🗑 │ │  │ 结论：两所高校已完成复测，第三所待今晚 22:00 窗口复测。[1][2]        │  │ │
│ │ └──────────┘ │  │ • 当前进展：……                                                         │  │ │
│ │ …            │  │ • 下一步：今晚 22:00 窗口复测第三所高校。[3]                           │  │ │
│ │              │  │ 来源  [1] 张涛·高校保障群·12-26 14:20  [2] …  [3] …                     │  │ │
│ │              │  │ 内容由 AI 生成，请结合原始消息核对；不会自动发送或修改数据。             │  │ │
│ │              │  │ [复制]   [在工作台查看事件]（可选）                                     │  │ │
│ │              │  └────────────────────────────────────────────────────────────────────────┘  │ │
│ ├──────────────┴──────────────────────────────────────────────────────────────────────────┤ │
│ │ 输入区（白底，顶边框 line-2，内距 10×16）                                                 │ │
│ │ [@this 事件 YS-1102 · 高新区产业园三条专线中断 ×]                                      │ │
│ │ ┌ 向 AI 助手提问…（Enter 发送，Shift + Enter 换行）──────────────────────────────┐ [发送/停止]│ │
│ │ └──────────────────────────────────────────────────────────────────────────────┘        │ │
│ │ 回答基于你可查看的范围生成，仅供参考 · 0/500                                  Enter 发送   │ │
│ └──────────────────────────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────────────────────────┘
```

| 区域 | 规格 |
|---|---|
| 容器 | 宽 `min(860px, calc(100vw - 48px))`，高 `min(86dvh, 820px)`；白底，圆角 16，`shadow.agent`；遮罩 `rgba(15,23,42,.42)`；`role="dialog" aria-modal="true" aria-label="AI 助手"`；打开动画 180ms；**点击遮罩不关闭** |
| 头部 | 高 56；内距 0 16；底边框 `line`；左：[历史] iconbtn 34（`history` 18，`aria-pressed`，tooltip「历史会话」）+ AI 徽标 30×30（渐变 `orbFrom→orbTo`，圆角 9，白色 `ai` 图标 16）+ 标题「AI 助手」16/600 + 副标题（当前会话标题或「新对话」，12 `text.tertiary`，单行省略，最大 180px）；右：[＋ 新建对话] `ghost sm`（icon `plus` 14）+ 关闭 × iconbtn 34 |
| 历史栏（可收起，默认收起） | 宽 232px，底 `#F7F8FA`，右边框 `line`，内距 12×10；顶部搜索框「搜索对话标题」（高 32，可选，按标题过滤本地列表）；列表项：标题 12.5/500 单行省略 + 次行「MM-DD HH:mm · N 问」11 `text.tertiary`；项圆角 9，内距 7×8，hover `#EAF0F8`，当前项底 `#E1ECFD` 字 `#174EA6` 600；项右侧删除图标（26×26，hover 变 danger，点击弹确认「删除会话「标题」？删除后不可恢复。」[取消][删除]）；顶部可显示「新建对话」入口（与头部重复，可不放）；无历史时：「还没有对话记录」12 `text.tertiary`；列表滚动加载更多（每页 20）。运行中/待确认时禁止切换、删除、新建（按钮 disabled + tooltip「当前回答进行中，请先完成或停止」） |
| 对话区 | 底 `#FBFCFE`，内距 18×24，垂直滚动；消息最大宽：用户气泡 78%，AI 卡片 100%（内部最大宽 `layout.readingMax` 860 在弹窗内不生效，卡片随容器）；消息间距 14；自动滚动：新内容到达时若用户位于底部 80px 内则保持贴底；用户上滑后显示悬浮 [↓ 回到底部] 小按钮（32×32 圆形，白底 `shadow.pop`） |
| 空态（无消息） | 见 §4.8.4 |
| 输入区 | 白底，顶边框 `line-2`，内距 10×16；上下文 chips 行（有则显示，间距 6，可换行）；输入盒（圆角 18，边框 `line`，底白；聚焦：边框 `brand.primary` + `0 0 0 4px rgba(84,140,255,.10)` + `shadow.composer`）；左侧 Textarea 透明无边框，字号 14/1.6，min 60、max 168 自适应；右侧发送按钮（圆形/圆角 13，40×40）：可发送时 `primary` 底、白 `send` 图标 18；禁用（空内容）时 `primary` 底 `opacity .45`；运行中变为 [停止]（`danger-ghost` 风格，`stop` 图标 16 + 文案「停止」或仅图标 + tooltip，取图标+文字 36 高圆角 10）；底部辅助行：左「回答基于你可查看的范围生成，仅供参考」12 `text.tertiary` +（内容 > 400 字时）计数 `N/500`（超限变 danger）；右「Enter 发送 · Shift + Enter 换行」12 `text.placeholder`（窄屏隐藏） |

#### 4.8.3 历史会话（AG-09）

- 头部 [历史] 切换历史栏展开/收起；桌面为内嵌左栏（对话区宽度自适应，内容不换行错位）；窄屏（<1024）历史栏为覆盖层：覆盖对话区全宽显示列表，顶部带 [‹ 返回对话]，选择会话后自动收起。
- 列表项内容：标题（首次用户消息截取前 20 字，超出省略；无消息的会话不落库/不显示）+ 最近更新时间 + 用户提问轮次「N 问」+ 删除按钮；当前会话高亮。
- 交互：点击项 → 加载该会话消息与历史 Run 的执行过程（可展开回看，FR-AGENT-03）；切换前若当前有未发送草稿 → 草稿按会话保存在前端内存（P0 仅保留当前弹窗生命周期内，假设）；删除会话需确认（轻确认弹窗 `size.modal.xs` 420，文案「删除会话「{标题}」？删除后不可恢复。」[取消] [删除] danger）；删除当前会话后回到空态新会话。
- 状态：加载中骨架 4 行；加载失败 ErrorState + 重试；空「还没有对话记录」；搜索无匹配「没有匹配的对话」。

#### 4.8.4 空态（AG-01）

- 布局：对话区垂直水平居中（最大宽 560px），内距 24：
  - 徽标 48×48（渐变 `orbFrom→orbTo`，圆角 14，白色 `ai` 图标 26）；
  - 标题「有什么可以帮你？」22/600 `text.primary`，上距 14；
  - 说明「我会基于你有权限查看的事件与消息作答，并展示用到的工具与来源。」14 `text.tertiary` 居中，行高 1.7；
  - **使用方式**（3 行列表，非卡片、不可点击，避免伪造快捷任务）：`target` 图标 + 「事件分析：在事件详情点击「用 AI 助手分析」，会自动带入 @this 事件上下文。」；`msgs` 图标 + 「会话总结：在消息页点击「AI 总结」，带入当前会话。」；`edit` 图标 + 「创建问题或任务：直接描述需求，我会先给出确认卡片，由你确认后才写入。」（13 `text.secondary`，行距 10；说明文案见 §8.5）
- 输入区处于可输入状态，无上下文 chip；placeholder「向 AI 助手提问…（Enter 发送，Shift + Enter 换行）」。
- **没有**：快捷任务卡、角色示例问题胶囊、「换一批」、检索范围下拉、个人记忆/个人 Skill 入口、模型名状态、Skill 选择器（均不做或属 P1）。不展示任何硬编码业务答案。

#### 4.8.5 对话消息（AG-02）

**用户消息**

- 右对齐；上方（或气泡内首行）显示本次携带的上下文 chips（只读展示，不可在历史里移除）：`@this` 事件 / `问题 Q-xxx` / `会话 · 名称`（文字 11.5，`primarySoft` 或 `ai.soft` 底、圆角 6、内距 2×6，带对应图标 12）；气泡：渐变 `#2B70E8→#1B63E0`，白字 13.5/1.6，圆角 `13 4 13 13`，内距 9×13，最大宽 78%，`pre-wrap`；气泡右侧时间 10.5 `text.tertiary`（`HH:mm`）。
- 发送中用户消息立即上屏（乐观显示），失败则在对应 AI 卡片位置展示错误与重试，不重复上屏。

**AI 回答卡**

| 区域 | 规格 |
|---|---|
| 容器 | 白底，1px `border.default`，圆角 `4 13 13 13`，内距 12×14，`shadow.xs`，左侧 AI 徽标 28×28（圆角 8，渐变）位于卡片外左上（与卡片顶对齐，间距 8，同原型 `ai-orb`） | 
| 头部行 | 「AI 助手」13/600 + 运行状态 tag（`statusMap.agentRun`：生成中 `primary` / 已完成 `ok` / 未完成 `danger` / 已停止 `muted` / 已超时 `warn`）+ 元信息 12 `text.tertiary`：「HH:mm」+（如有）「· 技能 {Skill 名}」；无「意图」字段 |
| 执行过程摘要/时间线 | 位于头部与正文之间：**运行中默认展开**实时更新；**结束后自动折叠**为一行摘要「▸ 执行过程 · N 步 · M 次工具调用 · 6.4s」（`aria-expanded`，点击展开回看，展开状态在本次会话内保持）。详见 §4.8.6 |
| 正文 | `type.answer`（14/1.75 `text.primary`），支持轻量 Markdown：段落、无序/有序列表、加粗、行内代码、二级小标题（加粗）、**引用标记 `[1]` 渲染为 `EvidenceRef/Cite`**；流式期间末尾显示闪烁光标（1s 闪烁的 2px 竖条 `brand.primary`）；`pre-wrap` 保留用户换行；不渲染原始 HTML（防 XSS） |
| 信息缺口 | 若回答声明缺少信息（后端结构化返回 missing）：`askmiss` 行：`tag warn`「信息缺口」+ 若干 `missitem`（底 `#FFF8EA`，边框 `#F0DCB6`，字 `#7A5200`，圆角 6，内距 1×7，12px）；无则不显示 |
| 来源 | 有引用时：「来源」12 `text.tertiary` + `EvidenceRef/Cite` 数字 chips（按出现顺序 1..n）；hover tooltip「{会话名} · {发言人} · {时间} · {消息编号}」；点击打开 `SourceMessageModal`（嵌套 z 105）并定位该消息 |
| 对象引用 | 若 Tool 创建/关联了工作台对象（问题/任务/事件）：出现对象链接行 `[问题 Q-131 · 在工作台查看]`（`link`，icon `external` 14）；点击关闭弹窗并跳转 `/work/event/{eventId}?issue={id}`，无可见父事件的问题跳转 `/work/question/{id}`，任务使用 task 查询参数（Agent 会话保留在历史） |
| 底部操作 | 左：免责声明 11.5 `text.tertiary` + info 图标 13：「内容由 AI 生成，请结合原始消息核对；不会自动发送或修改数据。」；右：[复制] `link`（icon `copy` 13；成功后 Toast「已复制回答内容」，失败「复制失败，请手动选择文本」）；失败态额外提供 [重试]；已停止态提供 [重新生成]（重发同一条用户消息作为新 Run）。不提供导出 txt |
| 失败变体 | 卡片边框 `#F1C9C4`；状态 tag「未完成」`danger`；正文区显示可读错误块（见 §4.8.10）；保留已生成的部分文本；提供 [重试] |

#### 4.8.6 流式输出与运行状态（AG-03）

| 运行状态 | 对话区表现 | 执行过程时间线 | 输入区 |
|---|---|---|---|
| 发送后·排队（`RUNNING` 未出字） | 用户消息上屏；AI 卡片出现，头部 tag「生成中」，正文区显示「正在理解你的问题…」浅灰 13px（由服务端状态/步骤驱动，不伪造） | 展开，首个步骤「已接收问题」+「解析上下文：@this 事件 YS-1102」（若有） | 文本域 disabled，placeholder/提示「AI 正在回答…」；发送按钮变 [停止]（可点） |
| 流式文本中 | 文本逐段出现，光标闪烁；自动贴底滚动；`aria-live="polite"` 在段落结束时播报（避免逐字播报） | 展开并实时追加步骤 | 同上 |
| Tool 调用中 | 正文可暂为空或已有部分内容 | 对应步骤 spinner | 同上 |
| 等待确认（`WAITING_APPROVAL`） | 卡片保持展开，审批卡片高亮出现（§4.8.7）；头部 tag 变「等待你确认」`warn` | 审批卡片固定在时间线最后一项，滚动可见 | **禁用**（提示「请先处理上方的确认请求」），不显示停止按钮（需在卡片上确认或取消） |
| 完成（`SUCCEEDED`） | 状态 tag「已完成」；时间线自动折叠为摘要行；操作行出现 | 折叠；可展开回看 | 恢复可用；发送按钮恢复；清空输入（发送时已清空） |
| 已停止（`CANCELLED`） | 状态 tag「已停止」；保留已输出文本；不追加新文本；操作行出现 [重新生成] | 保留已产生步骤，末尾一行「已停止生成」`muted` | 恢复可用 |
| 失败/超时（`FAILED`/`TIMEOUT`） | 状态 tag「未完成」/「已超时」；错误块 + [重试] | 失败步骤红色高亮 + 错误原因 | 恢复可用；输入框恢复为发送前文本（原问题保留可重试） |

- **停止生成**：点击 [停止] → 立即禁用按钮（「正在停止…」）→ 调用取消接口/中止 SSE → Run 进入 `CANCELLED`；若服务端已产生最终回答则按完成处理（以服务端状态为准）；停止后已生成文本保留，标注「已停止」；Toast「已停止生成」。
- **重试**：复用上一条用户消息文本与上下文引用发起新 Run（不修改历史消息），生成新 AI 卡片；旧失败卡片保留在历史中。
- 同一会话同一时间只允许一个活跃 Run（`RUNNING`/`WAITING_APPROVAL`）；发送按钮在活跃期间不可再次发送；切换历史/新建在活跃期间禁用（假设 A-05）。
- 关闭弹窗：允许；关闭不丢会话（保留在历史）；重新打开（全局入口恢复最近会话）可见最新状态；若期间 Run 完成/超时，按服务端状态展示。

#### 4.8.7 执行过程时间线 `TraceTimeline`（AG-04）

**原则**：只展示可对外的执行步骤、Tool 名称、参数摘要、结果摘要、审批与错误；**绝不展示模型私有推理原文/思维链**（FR-AGENT-03）。「状态摘要」文案由服务端给出（如「正在查阅事件数据…」），不接受模型自由输出的内心独白。

**摘要行（折叠态）**：`▸ 执行过程 · {步骤数} 步 · {M} 次工具调用 · {耗时 s}`（12 `text.tertiary`，左侧 `ai` 图标 14，右侧 chev 14 旋转 180°）；错误时默认保持展开且摘要前缀 `alert` 图标 `danger`。

**时间线（展开态，`at-steps` 结构）**：左侧 21px 圆形序号/状态点（默认底 `ai.soft` 字 `ai.hover` 11/700；失败底 `danger.soft` 字 `danger`；等待审批底 `warn.soft` 字 `warn`；完成底 `ok.soft` 字 `ok`）+ 竖向连接线 `#DDE4EF`；右侧标题 12.5/600 + 结果/详情 12.5/12 `text.secondary`/`text.tertiary`。

| 事件类型（`AgentTraceEvent.type`） | 时间线项标题 | 副文案/详情 | 状态点 | 可交互 |
|---|---|---|---|---|
| `run_started` | 已接收问题 | 上下文：`@this 事件 YS-1102` / `会话 · 高校保障群`（无则「无附加上下文」） | 1（完成 ✓） | — |
| `status`（思考/进度摘要） | 服务端状态短语，如「正在分析问题」「正在整理依据」 | 可无；耗时（ms）若有则显示「· 1.2s」 | 序号 | 不可展开原始推理 |
| `tool_call`（只读） | 调用工具 `analyze_event`（事件分析） | 参数摘要：`eventId=YS-1102`；运行中「执行中…」spinner | spinner → ✓ | 只读，无审批 |
| `tool_result` | 工具返回 | 结果摘要：「进展、4 个问题、3 个任务、8 条证据」；失败：「失败：{可读原因}」 | ✓ / ! | — |
| `approval_required` | 需要你确认：`create_task`（创建任务） | 见下方 ApprovalCard（嵌入为时间线的一项） | 时钟图标（warn） | 确认/取消按钮 |
| `approval_decided` | 已确认执行 / 已取消执行 | 「{姓名} 确认」/「{姓名} 取消」+ 时间 | ✓ / – | — |
| `tool_call`（写入，审批后） | 正在执行 `create_task` | 参数摘要同卡片 | spinner → ✓/! | — |
| `tool_result`（写入后） | 已创建任务 `TASK-031` / 创建失败 | 结果摘要 +（成功时）[在工作台查看] 链接 | ✓ / ! | 跳转 |
| `error` | 步骤失败：{步骤名} | 可读错误原因（模型不可用/超时/权限不足/参数校验失败/工具执行失败）；行尾 [重试]（整条 Run 级别） | !（`danger`） | [重试] |
| `run_finished` | 已完成 · 总耗时 6.4s / 已停止 / 已超时 | 结束原因 | ✓ / – | — |

- 工具显示名映射：`analyze_event` 事件分析、`summarize_conversation` 会话摘要、`draft_reply` 回复草拟、`create_question` 创建问题单、`create_task` 创建任务；界面同时显示中文名与等宽工具名（11.5）。
- 参数摘要（参数以服务端脱敏摘要为准，界面不展示完整 JSON；如需可折叠「查看参数」文本块，默认收起）：
  - `analyze_event`：`eventId`、可选 `focus`（关注点，≤60 字截断）。
  - `summarize_conversation`：`conversationId`、可选 `timeRange`（近 N 天）或 `messageIds`（消息数）。
  - `draft_reply`：`context`（事件/会话编号）、`purpose`（目的摘要 ≤60 字）、`tone`（可选）。
  - `create_question`：标题/问题摘要 ≤60 字、关联事件、处理人（或「待认领」）、来源消息编号列表。
  - `create_task`：任务说明 ≤60 字、负责人（或「待认领」）、期限、关联事件、来源消息编号列表。
- 历史会话回看：展开已完成的 AI 卡片可看到与当时一致的时间线与审批结果（只读，审批按钮不再可点，显示「已确认」/「已取消」/「已超时」）。

#### 4.8.8 写入确认卡片 `ApprovalCard`（AG-05、AG-06、AG-07）

写入 Tool（`create_question`、`create_task`）必须经当前用户在本弹窗内明确确认；卡片内嵌在执行过程时间线中（同时作为 AI 卡片的显著子块），不跳到其它页面（FR-AGENT-06 / BR-06）。

**等待确认（`PENDING_APPROVAL`，AG-05）**

```
┌─ ApprovalCard（底：#FFFAF3 → 或白底+左侧 3px warn；边框 #F0DCB6；圆角 10；内距 12×14）──────┐
│ ⏱ 需要你确认后执行                          [写入操作]  create_task · 创建任务            │
│ ─────────────────────────────────────────────────────────────────────────────────────────  │
│ 目标对象    事件 YS-1102 · 高新区产业园三条专线中断                                        │
│ 任务说明    今晚 22:00 前核对第三条专线复测结果并回报                                         │
│ 负责人      张涛（运维人员）                                                                 │
│ 期限        2026-12-27                                                                      │
│ 来源消息    MA000803  [查看原文]   MA000814  [查看原文]                                      │
│                                                                                             │
│ 确认后才会写入并记录审计；取消不会产生任何数据。              [取消]  [确认执行]              │
└─────────────────────────────────────────────────────────────────────────────────────────────┘
```

| 元素 | 规格 |
|---|---|
| 容器 | 圆角 10，边框 `#F0DCB6`，底 `#FFFBF5`（或白底），内距 12×14，上距 8；左侧不额外加条（与时间线序号区分） |
| 标题行 | 左：`clock` 图标 15 `color.status.warn.base` + 「需要你确认后执行」13.5/600；右：`tag warn`「写入操作」+ 等宽工具名与中文名「`create_task` · 创建任务」（12.5 `text.secondary`） |
| 参数摘要 | 两列 KV 行（`kvdl` dense：标签 72px 宽 12 `text.tertiary`；值 13 `text.primary`，`pre-wrap`）：`create_task` → 目标对象（关联事件编号 · 标题）/ 任务说明 / 负责人（姓名 + 角色小字或「待认领」）/ 期限（`YYYY-MM-DD` 或「未设置」）/ 来源消息（编号 chips，可点开 `SourceMessageModal` 核对原文）；`create_question` → 目标对象 / 问题标题 / 问题描述 / 处理人（或「待认领」）/ 来源消息 |
| 后果说明 | 「确认后才会写入并记录审计；取消不会产生任何数据。」12 `text.tertiary` |
| 操作 | 右对齐：[取消] `ghost`（md）、[确认执行] `primary`（md；无图标或 `check` 15）。按钮高 34（触控 40） |
| 可见性 | 只有 Run 所属用户可见按钮（弹窗本身即当前用户）；等待确认时输入区禁用 |

**状态与流转**

| 状态 | 卡片表现 | 按钮 | Run/时间线联动 |
|---|---|---|---|
| 等待确认 | 如上；头部 Run tag「等待你确认」 | [取消] 可点；[确认执行] 可点；点击后立即禁用全部按钮防重复 | 输入区禁用；切换/新建/删除会话禁用 |
| 确认中（点击后） | [确认执行] → loading「已确认，正在执行…」；[取消] disabled | 全部禁用 | 时间线追加「已确认执行」→「正在执行 create_task」spinner |
| 执行成功（AG-06） | 卡片变成功态：边框 `#CFE8DB`，底 `#F1FAF5`；标题行 `checkc` 图标 `ok` + 「已确认 · 已创建任务」；右侧 `tag ok`「已完成」；参数摘要压缩为 2–3 行只读摘要（保留关键字段）；底部出现结果行：「已创建 `TASK-031`」+ [在工作台查看]（链接，若事件可见） | 无按钮 | 时间线出现「已创建任务 TASK-031 ✓」；Run 继续，模型生成最终答复（流式）；完成后 Run tag「已完成」 |
| 执行失败 | 卡片 danger 态：边框 `#F1C9C4`，底 `#FDF3F2`；标题「执行失败」`danger` + 原因（如「负责人账号已停用」「事件对你不可见」「参数校验失败」）；无按钮 | 无按钮 | 时间线失败步骤高亮；提示「未写入任何数据，可重新向 AI 助手发起请求。」；Run 结束为失败或由模型说明（以服务端为准），不产生半成品 |
| 已取消（AG-07） | 卡片 `muted` 态：底 `#F7F8FC`，边框 `line`；标题行 `close` 图标 + 「已取消 · 未写入任何数据」；参数摘要保留只读（灰字）；无按钮 | 无按钮 | 时间线追加「已取消执行」；Run 继续，模型据此说明未创建（可完成 `SUCCEEDED`） |
| 已超时（AG-07） | 卡片 `warn` 态：底 `#FFF8EC`，边框 `#F0DCB6`；标题「确认已超时 · 未执行任何操作」；无按钮 | 无按钮 | 时间线「审批超时」；Run 结束为 `TIMEOUT` 或 `FAILED`；提示可重新向 AI 助手发起请求（不自动重试，避免意外写入） |
| 历史回看 | 已决定的卡片以对应结果态只读展示（已确认/已取消/已超时/失败），时间显示决策时间 | 无按钮 | 与 Run 终态一致 |

- **确认/取消调用**：仅 Run 所属用户可操作；重复点击/重复请求由服务端幂等返回已处理结果（前端以首次响应为准并禁用按钮）；审批有效期建议 10 分钟（`dataLimits.approvalTtlSeconds = 600`，假设 A-05），界面**不显示倒计时**，仅在过期后展示「已超时」。
- **写入结果不半成品**：失败不显示“部分成功”；创建出的对象编号仅在成功响应后展示。

#### 4.8.9 证据引用与来源定位（贯穿 AG）

- 回答正文内引用写作 `[1]` 形式（后端提供 refs 顺序与引用标记；前端渲染为 `EvidenceRef/Cite`），悬停 tooltip 展示「{会话名} · {发言人} · {时间} · {消息编号}」；点击在 Agent 弹窗之上以 **z 105** 打开 `SourceMessageModal` 定位该消息；关闭后回到 Agent，会话与滚动位置不变；来源弹层内 [打开会话] → 资料以嵌套 z 105 打开 `ChatModal` 只读模式；关闭后回到 Agent。
- 回答内不得出现无来源的编号（后端约束 FR-AGENT-07）；若 `refs` 为空，来源区不显示；模型声明缺少信息时展示「信息缺口」。
- 上下文/证据一律以当前用户权限为准；被拒绝的上下文（如伪造 `eventId`）→ 见 §4.8.10。

#### 4.8.10 输入区、上下文 chip 与校验（AgentComposer / ContextChip）

**ContextChip（输入区）**

| 变体 | 外观 | tooltip/说明 | 移除（×）行为 |
|---|---|---|---|
| `ContextChip/@this`（事件） | 高 28，圆角 8，底 `color.ai.soft` `#E6F5F5`，边框 `color.ai.border` `#CBE7E8`，字 `color.ai.hover` 12；前缀 `@this`（700）+ `事件` tag 小字 + `YS-1102 · 标题`（单行省略，最大 260px）+ × | 「绑定当前事件作为上下文（服务端会校验你是否有权查看）」 | 移除 chip 并删除输入文本开头对应的 `@this ` 字样；若文本因此为空，placeholder 恢复；Toast「已移除事件上下文」；发送时不带该 contextRef |
| `ContextChip/Question`（问题） | 同上但底 `primarySoft`、边框 `#C4D6F5`、字 `#174EA6`；前缀 `问题` + `Q-101 · 标题`（最大 220px） | 「关联当前问题上下文」 | 移除 chip；文本保留；Toast「已移除问题上下文」 |
| `ContextChip/Conversation`（会话） | 底色 `ai.soft`；前缀 `会话` + `{会话名}（群聊/单聊）`（最大 240px） | 「总结当前会话（仅你可见的消息）」 | 移除 chip；预填文本保留（「总结当前会话的要点、进展与待办」变为通用提问，可能触发 Agent 追问，属预期）；Toast「已移除会话上下文」 |
| 消息内展示态（历史） | 更小：高 22，字号 11，无 ×（只读） | — | — |

- ContextChip 数据来自结构化的 `contextRefs`（EVENT/QUESTION/CONVERSATION/MESSAGE），前端文本仅用于展示；禁止用户手工伪造 chip（只能由入口带入或移除）。

**输入规则**

| 项 | 规则 |
|---|---|
| 发送键 | Enter 发送；Shift + Enter 换行；输入法组合（`isComposing`）期间 Enter 不触发；触屏/窄屏可仅用按钮 |
| 长度 | 最大 500 字（`dataLimits.agentInputMaxLength`）；`trim()` 后为空不可发送；达到 400 字起显示计数 `N/500`；超过 500 时计数变 `danger`，发送按钮禁用，内联小字「内容过长，请精简到 500 字以内」；粘贴超长时截断或阻止并提示 |
| 空发送 | 按钮禁用态；若键盘 Enter 强行触发（不应发生）→ Toast「先写下要问的内容」 |
| disabled（运行/待确认） | 文本域 disabled，底 `#F5F6F8`；placeholder 变为「AI 正在回答…」/「请先处理上方的确认请求」；发送按钮：运行中 → [停止]；待确认中 → 隐藏/禁用按钮并展示提示 |
| 多行自适应 | 1–6 行（60→168px），超过内部滚动；`resize: none` |
| 发送后 | 清空输入文本与上下文 chips（已固化到该条用户消息）；焦点保留在输入区；滚动到底部 |

#### 4.8.11 错误、超时、取消与重试（AG-08 / AG-12）

| 场景 | 触发 | 界面表现 | 可执行操作 |
|---|---|---|---|
| 模型服务不可用/鉴权失败 | 后端调用 LLM 失败 | AI 卡片失败态：状态 tag「未完成」；错误块（底 `#FCECEA` 字 `danger`）：「模型服务暂时不可用，请稍后重试。」或「模型服务鉴权失败，请联系系统管理员。」；时间线失败步骤；输入框恢复原问题文本 | [重试]；[复制] 不可用 |
| 运行超时 | 超过最大步数/超时限制 | 状态 tag「已超时」`warn`；错误块：「本次回答超时，未完成全部步骤。」；保留已生成部分；时间线保留到最后一步 | [重试] |
| 用户停止 | 点击 [停止] | 状态 tag「已停止」`muted`；保留已生成文本；时间线末尾「已停止生成」 | [重新生成] |
| Tool 执行失败（只读） | 工具异常/超时 | 时间线 `tool_result` 失败项（红色）：「工具执行失败：{可读原因}」；模型据此说明缺口（或 Run 失败） | 若 Run 失败 → [重试]；若模型给出降级回答 → 正常展示并标注信息缺口 |
| 写入 Tool 失败 | 服务端校验失败/写入异常 | 审批卡片失败态（§4.8.8）；不产生半成品；无自动重试 | 重新向 AI 助手发起请求 |
| 参数校验失败 | Tool 参数不符合 schema | 时间线错误项：「参数不符合要求：{字段}」；模型可自行修正后重试（最多受步数限制）；若仍失败 Run 失败 | [重试] |
| 上下文越权/不存在 | `@this` 指向不可见事件、非成员会话等 | 错误项：「无权访问该事件/会话，或内容不存在。」；AI 卡片失败态并明确说明无法基于该对象回答，不编造内容 | [重试]（需重新带合法上下文或移除 chip） |
| 已有活跃 Run | 同一会话重复触发 | 发送按钮禁用；若接口返回冲突：Toast「上一条回答仍在进行中，请稍候」 | 等待或停止 |
| SSE 连接中断 | 网络中断/服务重启 | 状态 tag「未完成」；错误块：「连接已中断，回答可能不完整。」；保留已接收内容 | [重试] |
| 历史会话加载失败 | 历史接口异常 | 对话区 ErrorState：「会话记录加载失败」+ [重试]；输入区保留可用 | [重试] |
| 弹窗内未捕获异常 | 渲染/解析异常 | 卡片级错误块「回答展示异常，请重试或复制原文」；不白屏弹窗 | [重试] / 关闭后重开 |
| 管理员/无权限调用 | 管理员或停用账号 | 不渲染入口；接口 403 → 全局 Toast + 不进入弹窗 | — |

- 所有错误均为可读中文，不显示堆栈/错误码原文（可附短 traceId 供反馈：如「请求 ID：RQ-…」12 `text.tertiary`，可选）。
- 任一失败不影响主页面与其它会话；关闭弹窗后页面正常。

#### 4.8.12 Agent 状态与画板对照

| 画板 | 场景 | 关键状态 |
|---|---|---|
| AG-01 | 全局入口打开，空态 | 空态说明 + 可用输入区 + 历史收起 |
| AG-02 | 多轮对话（2 轮以上），含证据引用 | 历史用户/回答卡、来源 chips、执行过程折叠 |
| AG-03 | 流式生成中 | 生成中 tag、光标、展开时间线、输入禁用、[停止] |
| AG-04 | 只读 Tool（`analyze_event`）展开时间线 | 步骤 + 参数摘要 + 结果摘要 + 工具名 |
| AG-05 | 写入确认卡片（等待） | `create_task` 卡片、参数摘要、确认/取消 |
| AG-06 | 已确认执行中/成功 | 按钮 loading / 成功态卡片 + `TASK-031` + 跳转链接 + 模型最终答复流式 |
| AG-07 | 已取消 / 已超时 | 取消态 / 超时态卡片（无按钮） |
| AG-08 | 失败 / 停止 / 重试 | 失败卡片 + 错误块 + [重试]；已停止 + [重新生成] |
| AG-09 | 历史会话列表 | 展开历史栏、当前项、删除确认、空态/搜索无匹配 |
| AG-10 | 工作台入口 @this | chip `@this 事件 YS-1102`（+ 可选问题 chip）、预填文本、光标末尾 |
| AG-11 | 消息 AI 总结入口 | chip `会话 · 高校保障群`、预填文本（不自动发送） |
| AG-12 | 异常与权限拒绝 | 上下文越权、Tool 权限不足、参数失败、SSE 中断 |

#### 4.8.13 与原型差异

| 原型项 | 处置 | 说明 |
|---|---|---|
| 独立 AI 页面（三栏：历史/主区/偏好、路由 `#ai`） | 【删除】 | 收敛为全局弹窗；不保留路由 |
| 欢迎页 4 个任务卡（群聊总结/事件分析/待办/工作简报）+ 角色化「试试这样问」+ 换一批 | 【删除】 | 改为 3 条「使用方式」说明（不可点）；不硬编码业务答案；快捷任务留待 P1 |
| 检索范围下拉（全部/某群聊） | 【删除】 | 由 `@this`/会话上下文 chip + Tool 参数承载 |
| 输入框（多行、发送、空内容提示、最长 500 字、Enter 发送/Shift+Enter 换行） | 【保留】 | 增加上下文 chips、计数、运行中禁用与 [停止] |
| 多轮对话与上下文、新建对话、历史列表（标题/时间/提问数/删除/搜索） | 【保留】 | 历史会话作为可收起左栏（232px）；运行中禁止切换；搜索为新增简化项（本地按标题过滤） |
| 复制回答 / 去工作台查看事件 | 【保留】 | 复制成功/失败提示；事件跳转在可见时展示 |
| 导出 txt / 追问胶囊 / 重新生成（成功态）/ 换一批 | 【删除】 | N/后续；仅失败或已停止时提供 [重试]/[重新生成] |
| 回答卡（AI 名称、状态、时间、意图、Skill、正文、缺失项、来源、处理过程折叠区、免责声明） | 【调整】 | 保留状态/时间/正文/缺失项/来源/处理过程/免责声明；去掉「意图」；Skill 名仅在有值时显示；新增对象链接行 |
| 本地规则步骤/工具（`local.perm@1.0` 等）与同步假耗时 | 【删除】 | 接入真实 SSE 事件与 Tool 调用（`tool_call/tool_result/approval_required/approval_decided/error/run_finished`） |
| 执行过程时间线（步骤/工具/引用/失败原因/失败重试） | 【保留】 | 改为 `TraceTimeline`，支持运行中展开、完成后折叠、历史回看；只展示步骤与结果摘要，不展示私有推理 |
| 写入确认卡片 | 【新增】 | 原型无；`ApprovalCard` 内嵌时间线（等待/确认中/成功/失败/取消/超时） |
| 回答失败/记录丢失提示 | 【保留】 | 统一失败卡片 + 可读错误 + 重试 |
| 个人记忆与偏好/个人 Skill 入口（偏好弹窗、新建个人 Skill、Skill 选择） | 【删除】 | P1（FR-AGENT-P1-01/02）；P0 不出现入口（§4.10.3） |
| 管理员运行监控/试跑/失败注入 | 【删除】 | 不进 P0 管理端 |

**需求映射**：FR-AGENT-01、FR-AGENT-02、FR-AGENT-03、FR-AGENT-04、FR-AGENT-05、FR-AGENT-06、FR-AGENT-07、FR-AGENT-08、FR-AGENT-09；FR-WB-09、FR-MSG-06（证据定位）；BR-05、BR-06、BR-07、BR-08、BR-09、BR-10；UC-05、UC-06、UC-07。

---

### 4.9 系统管理（ADM-01~12，仅系统管理员）

**画板**：`ADM-01 用户与权限-列表 / P0`、`ADM-02 用户与权限-停用确认 / P0`、`ADM-03 用户与权限-修改角色 / P0`、`ADM-04 Skill 管理-列表 / P0`、`ADM-05 Skill 管理-新建与编辑 / P0`、`ADM-06 Skill 管理-停用确认与空态 / P0`、`ADM-07 模型配置-已配置 / P0`、`ADM-08 模型配置-未配置与校验错误 / P0`、`ADM-09 模型配置-连通性测试 / P0`、`ADM-10 审计日志-列表与筛选 / P0`、`ADM-11 审计日志-空态/加载/错误 / P0`、`ADM-12 管理员隔离提示（外壳）/ P0`

**目标**：系统管理员在 4 个 tab 内完成账号状态与角色管理、Skill 维护、OpenAI 兼容模型配置与真实连通性测试、审计日志筛选查看；全程不读取业务消息正文、不代发消息、不进入工作台与业务会话（FR-ADMIN-01~06、BR-08/09/10）。

**入口/路由**：`/admin/users`、`/admin/skills`、`/admin/model`、`/admin/audit`（`/admin` 重定向到 `/admin/users`）；侧栏「系统管理」；仅系统管理员可访问（§3.3、§3.6）。

#### 4.9.1 后台外壳与管理员隔离（ADM-12）

```
┌─ 212 主导航 ─┬─ 页内 tab 栏 212px（bg 透明，#F4F6FA 画布）─┬─ 主区（内容最大 1120，卡片白底圆角 14）───┐
│ Astra        │ 用户与权限  ⚙                            │ 用户与权限  19/600                         │
│ SA01 系统管理员│ Skill 管理  🧩                            │ 管理账号状态与角色；停用后账号即刻无法登录…   │
│              │ 模型配置    ⚙                            │ 最近更新 2026-12-26 15:20 · 更新人 系统管理员 │
│ ▣ 系统管理    │ 审计日志    📄                            │ ┌ 统计卡 ×4（账号总数 / 启用 / 停用 / 角色分布）┐│
│              │                                          │ ├ 卡片：搜索 + 表格 + 分页 ────────────────────┤│
│ （无 AI/工作台）│ ─────────────────────────────────────  │ │ …                                            ││
│              │ 🛡 管理员仅查看平台配置与脱敏审计信息，      │ └──────────────────────────────────────────────┘│
│              │   不读取业务消息正文，不能代发消息，         │                                                 │
│              │   也不进入工作台与业务会话。                │                                                 │
└──────────────┴──────────────────────────────────────────┴─────────────────────────────────────────────────┘
```

| 区域 | 规格 |
|---|---|
| 画布 | `color.bg.page` `#F2F4F8`；页内 tab 栏 212px 透明底（桌面 sticky 满高，≤1120 转顶部横向换行）；主区 padding 12×18×28，区域间距 12 |
| 页内 tab 栏 | 4 个 tab（顺序固定）：用户与权限（`users` 图标）、Skill 管理（`puzzle`）、模型配置（`cpu`）、审计日志（`doc`）；项高 38，内距 9×10，圆角 9，13px，图标 17；选中：底 `primarySoft`、字 `primary`、600；hover 底 `#F1F5FA`；**无角标**（无审核流）；底部隔离说明（shield 13 + 11px `text.tertiary`，行高 1.55，上边框 `line-2`）：「管理员仅查看平台配置与脱敏审计信息，不读取业务消息正文，不能代发消息，也不进入工作台与业务会话。」 |
| 页头 | h2 19/600 + 说明 12／13 `text.tertiary`（行高 1.6）；可选 meta 行（12.5，关键数字 600）与右侧操作区（最多 1 个 primary，如 [新建 Skill]）；内距 14×18×0 |
| 卡片 | 白底，1px `line`，圆角 14，内距 16×18，`shadow.xs`，卡片间 12 |
| 统计卡 | 网格 4 列（窄屏 2 列）；每卡：图标盒 34（圆角 9 底 `#EEF2F8` 字 `#4F5B6E`）+ 数值 19/700（长文本可用 12.5/600 两行，如角色分布）+ 标签 11.5 `text.tertiary`；内距 12×14，白底圆角 12，`shadow.xs` |

#### 4.9.2 用户与权限（ADM-01~03）

**目标**：账号列表/搜索、启停、修改角色；保护内置管理员与最后一个系统管理员（FR-ADMIN-01、FR-AUTH-03/05）。

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 页头 | 标题「用户与权限」；说明「管理账号状态与角色；停用后账号即刻无法登录与发送消息，历史记录仍按权限保留。所有变更记入审计日志。」 | 无右侧主操作 |
| 统计卡（4） | ① 账号总数 ② 启用账号 ③ 停用账号 ④ 角色分布（12.5/600，如「一线 12 · 运维 4 · 管理 3 · 管理员 1」，单行省略 + title 全量） | 数值 19/700 `tnum`；随筛选结果还是全量？——**全量账号统计**，不随搜索变化（标注） |
| 卡片头部 | 搜索框（高 36，左图标 `search` 15，placeholder「搜索账号、姓名、部门、岗位或角色」，防抖 250ms，服务端搜索或前端过滤由接口决定，均回第 1 页）+ 右侧计数「共 N 个账号」 | 清空 ×；搜索无结果空态 |
| 表格列 | 账号（等宽 12，`text.secondary`）、姓名（13/600 + 可选头像 xs 22）、部门、岗位、角色（RoleTag）、直属主管（空 `—`）、状态（tag：`启用` ok / `停用` muted）、操作 | 列宽建议：账号 96、姓名 120、部门 120、岗位 140、角色 110、主管 90、状态 72、操作 170；窄屏横向滚动；排序默认账号编号升序（内置管理员置顶） |
| 操作列 | 常规账号：[修改角色] `ghost sm` + [停用] `ghost sm`（`color.status.danger.base` 文字）或 [启用] `soft sm`；内置管理员账号（如 SA01）：[修改角色] + 静态小字「内置账号 · 不可停用」（`text.tertiary` 12）；当前登录管理员本人：显示 [修改角色] + [停用] 禁用（tooltip「不能停用当前登录账号」） | 请求中：被点击按钮 loading（「停用中…」/「启用中…」）且该行其它操作禁用 |
| 表格脚注 | 12 `text.tertiary`：「停用后该账号不能登录、不能发送消息；系统管理员账号不参与业务会话与工作台。共 N 个账号。」 | 位于表格下方 10px |

**停用确认弹窗（ADM-02）**：`size.modal.xs` 420；标题「停用账号「{姓名}」？」；正文：「停用后该账号将立即无法登录和发送消息，历史记录仍按权限保留。此操作会记入审计日志。」；底栏 [取消] `ghost`、[确认停用] `danger`；按钮 loading「停用中…」；成功后关闭、Toast「已停用 {姓名}」、行状态与统计更新；失败在弹窗内 danger 条展示原因（如「不能停用内置管理员账号」/「不能停用当前登录账号」/网络异常）。启用无需确认：点击后按钮 loading，成功 Toast「已启用 {姓名}」。

**修改角色弹窗（ADM-03）**：`size.modal.sm` 580；标题「修改角色 · {姓名}」；顶部信息：头像 sm + 姓名 + 「{部门} · {岗位}」+ 当前 RoleTag；字段「新角色」：4 个单选项（卡片式 radio 行，内距 8×10，边框 `line`，选中底 `primarySoft` 边框 primary 并带说明）：
- 一线员工：查看与发送所属会话消息；在可见范围内使用工作台与 AI 助手。
- 运维人员：与一线员工相同的业务权限，侧重处理与答复。
- 业务管理人员：与业务用户相同的会话、工作台与 AI 助手权限；可访问工作台回顾与数据看板（P1）。
- 系统管理员：仅访问系统管理；不读取业务消息正文，不进入工作台与业务会话。

| 条件 | 提示/处理 |
|---|---|
| 目标账号是「唯一启用的系统管理员」且新角色 ≠ 系统管理员 | danger 条（底 `#FCECEA`）：「至少保留一个系统管理员账号，无法移除最后一个系统管理员。」[保存角色] 禁用 |
| 目标账号 = 当前登录账号 | warn 条：「你正在修改当前登录账号的角色，保存后将按新角色重新登录。」（若新角色仍为管理员则提示弱化；实现以「保存后重新登录」为准，假设 A-10） |
| 新角色 = 原角色 | [保存角色] 禁用 |

- 底栏：[取消] `ghost`、[保存角色] `primary`（loading「保存中…」）；成功：关闭弹窗、Toast「已更新 {姓名} 的角色为 {新角色}」；若修改的是本人 → 清除登录态并跳转 `/login`（信息条「角色已变更，请重新登录。」）；失败：弹窗内 danger 条（如「不能移除最后一个系统管理员」/网络异常）并保留选择。
- 权限提示：修改角色不影响该账号已有会话成员关系，但管理员角色不进入业务会话（由服务端强制）。

**状态**：加载中（统计卡 + 表格骨架 6 行）；加载失败（卡片内 ErrorState + 重试）；搜索无结果（Empty：「没有匹配「{关键词}」的账号」+ [清空搜索]）；操作进行中/失败（行内 loading / Toast 或弹窗内错误）；无权限（非管理员不可达，路由 403）。

#### 4.9.3 Skill 管理（ADM-04~06）

**目标**：管理员维护 Skill 的名称、说明、系统提示词模板、允许使用的 Tool 白名单与启停（FR-ADMIN-02、BR-05）；P0 仅管理员维护，无审核流、无分享范围、无测试运行。

**字段与内容**

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 页头 | 标题「Skill 管理」；说明「维护 AI 助手的预设技能：名称、说明、系统提示词模板与可用 Tool 白名单。停用的 Skill 不会被 AI 助手调用。」；meta「共 N 个 Skill · 已启用 N · 已停用 N」；右侧 [＋ 新建 Skill] `primary` | meta 数字 600 |
| Skill 卡片（列表，纵向间距 12） | 白底，1px `line`，圆角 14，内距 16×18，`shadow.xs`；停用卡片底 `#FAFBFD`、标题/说明弱化为 `text.tertiary` | 不显示版本、审核状态、调用次数、触发意图、创建人（N/D 项） |
| 卡片头部 | 名称 15.5/600 `text.primary` + 状态 tag（`启用` ok / `已停用` muted）；右侧 meta 12 `text.tertiary`：「更新于 MM-DD HH:mm · 更新人 {姓名}」 | 名称过长两行截断 |
| 说明 | 13/1.65 `text.secondary`，最多 2 行省略（可展开） | 空显示「暂无说明」`text.tertiary` |
| 可用 Tool 行 | 标签「可用 Tool」11.5 `text.tertiary` + 若干代码胶囊（`analyze_event` 等，底 `#F3F5F9`，边框 `#E7EBF2`，等宽 11.5 `#3A4658`，圆角 6，内距 2×7）；无则不出现空行（正常至少 1 个） | 白名单为空不会保存成功 |
| 操作行 | 顶部分隔虚线 `line`，上距 12；[编辑] `ghost sm`（icon `edit` 13）、[停用] `ghost sm` 或 [启用] `soft sm` | 停用/启用中按钮 loading |
| 列表脚注 | 12 `text.tertiary`：「Skill 只决定 AI 可使用的 Tool 范围与提示词模板，不改变服务端权限校验；业务用户始终只能访问自己有权查看的数据。」 | — |
| 空态（ADM-06） | 卡片内 Empty：`puzzle` 图标 28 + 「还没有 Skill」+「新建一个 Skill，指定提示词模板与可用 Tool，业务用户即可在 AI 助手中使用。」+ [新建 Skill] `primary` | — |

**新建 / 编辑 Skill 弹窗（ADM-05，`size.modal.md` 680px）**

| 字段 | 控件 | 校验/说明 |
|---|---|---|
| 标题 | 「新建 Skill」/「编辑 Skill」 | — |
| 名称 * | Input（高 38），maxlength 20，计数 `N/20` | 必填；trim 后 2–20 字（名称重复由服务端校验，报错显示在字段下：「已存在同名 Skill」） |
| 说明 * | Textarea 2 行，maxlength 100，计数 `N/100` | 必填；≤100 字 |
| 系统提示词模板 * | Textarea 8 行（min 168px，可拉伸），字号 13/1.7，等宽可选（取正文无衬线更易读）；maxlength 4000，计数 `N/4000`；placeholder「定义该 Skill 的角色、任务与输出要求，例如：你是事件协同助理，请依据工具返回的内容……」；hint「模板只描述通用规则与输出要求，不要写入具体用户数据或密钥；模型是否可调用工具由下方白名单决定。」 | 必填（trim 非空）；超 4000 禁止输入（maxlength） |
| 允许使用的 Tool * | 复选列表（5 项，每项一行卡片：checkbox + 工具中文名 13/600 + 等宽工具名 12 + 类型 tag（`只读` info / `写入 · 需确认` warn）+ 一行说明 12 `text.tertiary`）；列表上方可提供「全选/清空」（可选，默认不做） | 至少选择 1 个；未选择时字段下 error「请至少选择 1 个 Tool」 |
| 启用状态 | Switch + 文案「启用后业务用户可在 AI 助手中使用此 Skill」 | 新建默认开；编辑沿用当前值 |
| 底栏 | 左：无；右：[取消] `ghost`、[保存] `primary`（loading「保存中…」） | 校验失败：滚动到首个错误字段并聚焦；服务端错误用弹窗内 danger 条；成功后关闭 + Toast「已保存 Skill」/「已创建 Skill」，审计由后端记录 |

**Tool 白名单选项（P0 固定 5 个，`dataLimits.tools`）**

| 工具名（等宽展示） | 中文名 | 类型 tag | 一行说明 |
|---|---|---|---|
| `analyze_event` | 事件分析 | 只读 `info` | 读取事件进展、问题、任务与消息证据，生成分析 |
| `summarize_conversation` | 会话摘要 | 只读 `info` | 总结指定会话的要点、进展与待办 |
| `draft_reply` | 回复草拟 | 只读 `info` | 基于事件或会话生成回复草稿，不直接发送 |
| `create_question` | 创建问题单 | 写入 · 需确认 `warn` | 创建问题单并关联事件与来源消息 |
| `create_task` | 创建任务 | 写入 · 需确认 `warn` | 创建任务并关联事件与来源消息 |

- 写入类 Tool 的“需确认”是运行时强制规则（§4.8.8），界面在选项说明与弹窗底部提示：「写入类 Tool 执行前始终由用户确认，Skill 不能跳过确认。」
- **停用确认（ADM-06）**：`size.modal.xs` 420，标题「停用 Skill「{名称}」？」，正文「停用后，AI 助手将不再调用此 Skill，直到重新启用。」[取消] [确认停用] `danger`；启用无需确认（Toast「已启用 {名称}」/「已停用 {名称}」）。
- **状态**：列表加载骨架（2 张卡片骨架）；加载失败 ErrorState + 重试；空态；保存中/失败；停用/启用中；无权限不可达。

#### 4.9.4 模型配置（ADM-07~09）

**目标**：配置 OpenAI 兼容的 `base_url`、`model`、`api_key`（脱敏）、`temperature`、`max_tokens`、`timeout_seconds`；提供真实连通性测试；仅管理员可见可改、API Key 不回传明文（FR-ADMIN-03、BR-10）。**无检索参数、无全局系统 Prompt**。

**布局**：页头 + 信息/状态区 → 卡片 1「模型服务（OpenAI 兼容）」→ 卡片 2「生成参数」→ 页脚操作条（卡片式：白底圆角 12 内距 12×16，或固定底部；内容：左提示、右按钮）。

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 页头 | 标题「模型配置」；说明「配置 OpenAI 兼容的大模型服务与生成参数。配置仅在服务端生效，API Key 不会回传明文。」；meta「最近更新 {YYYY-MM-DD HH:mm} · 更新人 {姓名}」或「尚未配置」 | 无右上主按钮 |
| 卡片 1 头部 | 标题（`cpu` 图标 16 +「模型服务（OpenAI 兼容）」14.5/600，与原型后台卡片头一致但按 token 取 14）；说明 12：「兼容 OpenAI Chat Completions 协议；Agent 运行时读取此处保存的配置。」；右侧连通性状态胶囊：`未配置` muted / `未测试` muted / `测试中…` info（带 12px 旋转环）/ `连接正常 · {N} ms` ok（绿点）/ `连接失败` danger（红点） | 胶囊高 28，圆角 999，内距 0 10，12px |
| 未配置提示条 | 仅尚未保存过配置时显示：info 轻提示条「尚未配置模型服务。保存配置后，业务用户才能使用 AI 助手。」（底 `#E8F2FB` 或 `#F7F9FC` 边框 `line-2`） | 保存成功后消失 |
| `base_url`（接口地址） | 通栏 `w6`；Input 高 38，placeholder「https://api.openai.com/v1」；label「接口地址 base_url」（`base_url` 等宽小代码标签）；hint「需兼容 OpenAI Chat Completions 协议，以 http:// 或 https:// 开头」 | 校验：URL 语法 + http(s)；错误文案「接口地址需以 http:// 或 https:// 开头」 |
| `model`（模型名称） | `w3`；Input，placeholder「例如 gpt-4o-mini / deepseek-chat」；label「模型名称 model」 | 必填；错误「请输入模型名称」 |
| `api_key`（API Key） | `w3`；**已配置态**：只读脱敏展示框（等宽 13）显示 `sk-****3f9a`（仅末 4 位，格式由后端掩码返回）+ [更换] `ghost sm`；点击 [更换] 后变为密码输入框（placeholder「输入新的 API Key」）+ 显示/隐藏切换（`eye` iconbtn）+ [取消更换] `link`；**未配置态**：密码输入框（placeholder「输入 API Key」）+ 显示/隐藏切换；hint「仅保存在服务端并加密存储，任何接口都不会返回明文。」 | 未配置时必填；已配置且未更换时不校验；更换时非空；错误「请输入 API Key」；显示切换只作用于当前输入的新值，绝不回显已保存明文 |
| 卡片 2「生成参数」 | 标题（`layer` 或 `cpu` 图标 +「生成参数」）+ 说明「控制模型输出风格与资源上限；修改后保存生效。」；3 列栅格（`w2`×3，≤1120 时两列，≤640 单列）：`temperature`（标签「采样温度」+ 代码 `temperature`，number 0–2 step 0.1，默认 0.3，hint「0 ~ 2，越低越稳定（默认 0.3）」）、`max_tokens`（标签「最大输出 tokens」+ 代码 `max_tokens`，number 1–32768 step 1，默认 2048，hint「1 ~ 32768（默认 2048）」）、`timeout_seconds`（标签「请求超时（秒）」+ 代码 `timeout_seconds`，number 1–600 step 1，默认 55，hint「1 ~ 600（默认 55）」） | 校验：temperature 数值且 0–2（错误「需在 0 ~ 2 之间」）；max_tokens 整数 1–32768（「需为 1 ~ 32768 的整数」）；timeout 整数 1–600（「需在 1 ~ 600 秒之间」）；非数字视为空错误 |
| 页脚操作条 | 左：说明 12 `text.tertiary`「保存后立即生效并记录审计日志；测试连通性只验证当前填写的配置，不会保存。」；右：[恢复上次保存] `ghost`（无修改时禁用）、[测试连通性] `default`（icon `play`/`refresh` 14；测试中「测试中…」loading）、[保存配置] `primary`（icon `check` 15；保存中「保存中…」loading） | 窄屏按钮占满：保存配置全宽、其它两按钮并排 |
| 连通性测试结果条 | 位于卡片 1 底部（测试后出现）：成功：底 `#E7F5EE` 字 `#146643`，`checkc` 图标 15 +「连接成功 · 模型 {model} · 延迟 {N} ms」；失败：底 `#FCECEA` 字 `color.status.danger.base`，`alert` 图标 15 +「连接失败：{可读原因}」（如「鉴权失败，请检查 API Key」「无法连接到接口地址」「请求超时」）+ 第二行 12px 提示「请检查接口地址、模型名称与 API Key 后重试。」 | 测试结果不改变已保存配置；保存后结果条清除、状态胶囊回到「未测试」 |

**关键交互**

- 表单脏检查：任意字段变化 → [恢复上次保存] 可用；点击恢复为上次已保存值（未配置则清空为默认参数），清除错误与测试结果，Toast「已恢复上次保存的配置」。
- 测试连通性：点击 → 按钮 loading + 状态胶囊「测试中…」；用当前表单值请求后端测试接口（不落库）；返回更新状态胶囊与结果条；期间 [保存配置] 禁用；失败可重试。
- 保存配置：本地校验全部字段 → 首个错误定位聚焦；通过后按钮 loading「保存中…」，禁用页脚按钮；成功：Toast「模型配置已保存」，meta 更新，API Key 字段变为脱敏展示态并清空输入缓存，状态胶囊「未测试」，清除结果条；失败：页脚上方 danger 条「保存失败：{原因}」（如「API Key 加密保存失败」/网络异常），保留输入。
- 离开拦截：有未保存修改时切换 tab 或离开路由 → 轻确认弹窗「放弃未保存的修改？」[继续编辑] [放弃修改]（可选增强，标注为设计建议）。
- 无检索参数、无系统 Prompt 区块、无「连接正常 · 延迟 142ms」假状态——一切状态来自真实保存/测试响应。

**状态**：已配置 / 未配置（提示条 + 空表单 + 状态胶囊「未配置」）；测试中/成功/失败；保存中/失败；字段校验错误；加载中（卡片 + 字段骨架）；加载失败（ErrorState + 重试）；只读不适用（仅管理员可编辑）。

#### 4.9.5 审计日志（ADM-10~11）

**目标**：按时间、操作人、操作类型、关键词筛选并分页查看审计记录；只追加、只读（FR-ADMIN-04、BR-08）。

| 区域 | 字段/元素 | 规格 |
|---|---|---|
| 页头 | 标题「审计日志」；说明「关键操作留痕，可筛选追溯。审计日志只追加，不支持修改或删除。」 | 无右侧主按钮 |
| 筛选卡片 | 白卡（圆角 14，内距 14×18）：第一行网格（4 列 + 按钮区）：**时间范围**（两个 `input[type=date]`：开始日期 至 结束日期，默认近 7 天；结束早于开始时报错「结束日期不能早于开始日期」）；**操作人**（Input，placeholder「姓名或账号」）；**操作类型**（Select：全部类型 + 7 个分组选项，可多选不做——单选分组由后端按组过滤）；**关键词**（Input，placeholder「摘要、目标编号或请求 ID」）；右侧按钮：[查询] `primary sm`、[重置] `ghost sm` | 查询在点击 [查询] 或输入框 Enter 时触发；重置恢复默认（近 7 天、全部类型、空操作人/关键词）并重新查询；筛选变化回到第 1 页；筛选项较多时窄屏换行（两列→单列） |
| 操作类型分组 | 全部类型；认证登录（成功/失败）；账号与角色（启用/停用/角色变更）；Skill 管理（创建/更新/启停）；模型配置（更新）；工作台与消息（回复发送、消息发送、问题/任务创建、个人待办变更、通讯录发起会话）；Agent 与 Tool（运行完成/失败、Tool 确认、Tool 取消）；其他 | 具体枚举值见下表；界面显示中文标签 |
| 表格列 | 时间（`YYYY-MM-DD HH:mm:ss`，等宽 `tnum`，nowrap，宽 156）；操作人（姓名 13/500；系统操作显示「系统」`text.tertiary`）；操作类型（中文标签，12.5 `text.secondary` 或 `tag muted` 轻量样式——取**普通文字**避免满屏彩色标签，hover 显示枚举名）；目标/编号（`EvidenceRef/Plain` 或 code，多个用 `、`；空 `—`）；摘要（12.5，最多 2 行 × 320px，`title` 全量，`overflow-wrap:anywhere`）；结果（tag：`成功` ok / `失败` danger / `拒绝` warn；空 `—`）；请求 ID（等宽 11.5 `text.tertiary`，最大宽 150 截断 + 复制图标按钮 26，点击复制并 Toast「已复制请求 ID」） | 行高≥44；表头 sticky（可选）；不提供行点击展开（摘要已脱敏）；不提供导出/删除按钮 |
| 分页栏 | 左：「共 N 条 · 每页 20 条 · 第 x / y 页」；右：每页条数 Select（20/50）+ 上一页/页码（带省略号）/下一页 | 每页变化回第 1 页；页码规则同 `Pagination` |
| 脚注 | 12 `text.tertiary`：「审计记录只追加、不可修改或删除；业务内容仅保存编号与脱敏摘要，不保存完整消息正文、API Key 或提示词原文。」 | — |

**操作类型与中文标签（枚举参考 `domain-model.md` §3.5，界面按此展示）**

| 分组 | 枚举（参考） | 界面标签 |
|---|---|---|
| 认证登录 | `AUTH_LOGIN` / `AUTH_LOGIN_FAILED` | 登录成功 / 登录失败 |
| 账号与角色 | `ACCOUNT_ENABLED` / `ACCOUNT_DISABLED` / `ACCOUNT_ROLE_CHANGED` | 启用账号 / 停用账号 / 修改角色 |
| Skill 管理 | `SKILL_CREATED` / `SKILL_UPDATED` / `SKILL_TOGGLED` | 新建 Skill / 编辑 Skill / 启停 Skill（或拆为启用 Skill/停用 Skill，由接口枚举为准） |
| 模型配置 | `MODEL_CONFIG_UPDATED` | 修改模型配置 |
| 工作台与消息 | `MESSAGE_SENT` / `WORKBENCH_REPLY_SENT` / `QUESTION_CREATED` / `TASK_CREATED` / `PERSONAL_TODO_UPSERTED` / `DIRECT_CREATED` | 发送消息 / 工作台回复 / 创建问题 / 创建任务 / 保存个人待办 / 发起单聊 |
| Agent 与 Tool | `AGENT_RUN_FINISHED`（按 result 分成功/失败） / `AGENT_TOOL_APPROVED` / `AGENT_TOOL_REJECTED` | AI 回答完成 / AI 回答失败 / 确认写入 / 取消写入 |
| 其他 | 后端补充枚举（如 `DATA_IMPORT` 不纳入 P0 页面） | 按后端字典映射；未识别枚举原样展示 |

> 具体枚举值以接口/后端为准，前端只做「枚举 → 中文标签」字典映射，不硬编码分组外的逻辑。

**状态**

| 状态 | 展示 |
|---|---|
| 加载中 | 筛选卡片保持可用；表格区 6 行骨架（时间/操作人/类型/摘要/结果） |
| 无任何记录 | 表格卡片内 Empty：「暂无审计记录」+「系统产生关键操作后，会自动记录在这里。」 |
| 筛选无结果 | Empty：「没有符合条件的审计记录」+「调整时间范围或筛选条件后重试。」+ [重置筛选] `soft` |
| 加载失败 | ErrorState（表格区）：「审计日志加载失败」+ [重试]；保留筛选值 |
| 日期校验错误 | 开始/结束日期字段下 12px danger「结束日期不能早于开始日期」；不发起请求 |
| 复制成功/失败 | Toast「已复制请求 ID」/「复制失败，请手动选择」 |
| 无权限 | 非管理员不可达（路由 403）；接口 403 显示页面级 ErrorState |

#### 4.9.6 与原型差异（系统管理整体）

| 原型项 | 处置 | 说明 |
|---|---|---|
| 7 个 tab（数据导入 / 用户与权限 / Skill 管理 / 模型与提示词 / 超时与提醒 / 审计日志 / 运行监控） | 【删除】其余 3 个 | P0 仅保留 4 个：用户与权限、Skill 管理、模型配置、审计日志；路由化（`/admin/users` 等） |
| 后台外壳（左侧 tab 栏 + 底部隔离说明） | 【保留】 | 去待审角标；保留隔离提示并强化为清晰 4 行内说明 |
| 用户与权限：统计卡 + 账号表 + 搜索 + 启停 + 内置管理员不可停用 | 【保留】 | 启停加确认弹窗；角色由静态标签改为可修改 + 保护规则；新增本人修改提示 |
| 修改角色 | 【新增】 | 原型无；弹窗 + 单选项 + 最后一个管理员保护 + 本人变更重新登录 |
| Skill 管理：卡片列表（名称/说明/状态/工具/更新）/ 新建编辑（名称/说明/模板/分享/触发意图/审核/测试运行/最近调用/调用次数/版本） | 【保留】核心 + 【删除】P1/N 项 | 仅保留名称、说明、提示词模板、Tool 白名单、启停、更新时间/更新人；新增工具白名单复选；删除分享范围/审核通过/测试运行/最近调用/版本/调用次数/触发意图；停用加确认 |
| 模型与 Prompt：base_url/model/key/温度/max_tokens/超时 + 检索参数 + 系统 Prompt + 假连接状态 + 本地保存 | 【保留】核心 6 字段 + 【删除】检索参数/系统 Prompt/假状态 | 改为真实连通性测试、Key 脱敏与更换、未配置/未测试/成功/失败状态；默认值 0.3 / 2048 / 55 保留；删除「恢复默认 Prompt」；`SAVE` 报错改为行内错误 + Toast |
| 审计日志：5 列表格 + 最多 60 条 + 单关键词过滤 | 【调整】 | 7 列（补目标/编号、结果；操作人/类型/摘要/请求 ID 保留）；筛选：时间范围、操作人、操作类型、关键词；分页（20/50）替代 60 条上限；只读说明保留；不展示正文 |
| 数据导入 / 超时与提醒 / 运行监控 / 失败注入 | 【删除】 | 不纳入 P0（FR-ADMIN-06） |

**需求映射**：FR-ADMIN-01、FR-ADMIN-02、FR-ADMIN-03、FR-ADMIN-04、FR-ADMIN-05、FR-ADMIN-06；FR-AUTH-03、FR-AUTH-05；BR-01、BR-05、BR-08、BR-09、BR-10；UC-08。

---

### 4.10 P1 占位页（仅 IA 与占位，不做详细设计）

#### 4.10.1 工作回顾（P1-01，FR-REVIEW-01/02）

- **画板**：`P1-01 工作回顾-占位 / P1`；路由 `/review`；仅业务管理人员可见（§3.5，假设 A-01）。
- **占位页版式**：白底，居中卡片最大宽 640px，内距 40 24：`review` 图标盒 52 + 标题「工作回顾 · 规划中」20/600 + 说明 13 `text.tertiary`：「按时间范围汇总你参与的问题、答复与待办进展，生成个人工作回顾。该功能将在 P1 阶段开放。」+ `tag muted`「P1」；**无任何可点击的业务按钮**（可保留 [返回工作台] `soft` 作为出口）。
- **IA 占位（仅说明，不画正式 UI）**：
  1. 头部：页面标题 + 时间范围筛选（全部 / 近 30 天 / 近 7 天）。
  2. KPI 概览（5 项）：已完成事项、推进中事项、我提出的需求、我负责的问题、关联事件。
  3. 主体：已完成事项归档、推进中事项（去工作台处理）、事件归档（结论/下一步）。
  4. 侧栏或底部：个人工作报告预览与导出、报告历史快照、我的补充与心得。
  5. 权限：仅统计当前用户可见数据；导出/快照口径待 P1 细化。

#### 4.10.2 数据看板（P1-02，FR-DASH-01~03）

- **画板**：`P1-02 数据看板-占位 / P1`；路由 `/dashboard`；仅业务管理人员可见。
- **占位页版式**：同 §4.10.1（`dash` 图标 + 标题「数据看板 · 规划中」+ 说明「面向业务管理人员的事件与问题处理数据概览，将在 P1 阶段开放。」+ `tag muted`「P1」）。
- **IA 占位（仅说明）**：
  1. 头部筛选：部门、周期（今日 / 7 天 / 30 天）、问题来源（全部/群聊/单聊）、事件类型。
  2. KPI 卡：故障解决率、进行中问题、平均处置时长、AI 辅助次数（口径以 P1 需求为准）。
  3. 图表：问题趋势折线（按日新建 vs 已解决，可点击下钻）、问题状态分布环形（按问题状态分组）、TOP 事件、TOP 问题主题、AI 辅助成效、响应与解决效率。
  4. 最近问题表（≤6 条，点击下钻或进入工作台/会话）。
  5. 下钻弹窗与「另有 N 条已排除」口径说明；仅统计当前用户可见数据（具体范围 P1 确认）。

#### 4.10.3 Agent 增强（P1-03，FR-AGENT-P1-01/02，不进 P0 弹窗）

- **画板**：`P1-03 Agent 增强-预留 / P1`（仅放在 Figma `99 Archive / P1` 页，不进入 P0 交付画板）。
- **P0 处理**：Agent 弹窗（§4.8）**不出现**「个人记忆与偏好」「个人 Skill」「新建个人 Skill」「回答风格」等入口；历史栏底部不放入口；不显示 Share/审核状态。
- **P1 预留位置（仅记录，不实现）**：
  - 弹窗头部右侧在「新建对话」与关闭之间预留 1 个图标按钮位（`user-cog`）作为「个人设置」入口，打开偏好弹窗（回答风格：简洁/详细；个人记忆开关；记忆条目增删，≤80 字）。
  - 历史栏底部预留「个人 Skill」入口（新建个人 Skill：名称/说明/模板/工具白名单/分享范围 仅自己/部门/全员；分享到部门/全员进入管理员审核）。
  - 系统管理 Skill 管理 tab 在 P1 可增加「待审核」筛选与审核操作（P0 无该状态）。
- 以上均不影响 P0 画板与组件交付，评审时确认不纳入本轮。

---

## 5. 组件清单与复用规则

> 所有组件在 Figma 页面 `02 Components` 以组件集（Component Set）维护，命名 `组件/变体`；属性用 Variants + Boolean/Text properties，禁止用样式覆盖代替变体。图标统一 `Icon/<name>`（§2.6）。

### 5.1 基础与表单组件

| 组件（Figma 名） | Variants / 属性 | 交互状态 | 主要使用位置 | 关键规格 |
|---|---|---|---|---|
| `Button` | Style: `Primary/Default/Soft/AI/Ghost/Danger/DangerGhost`；Size: `SM/MD/LG`；Icon: `None/Left/Right` | Default / Hover / Active / Focus / Disabled / Loading | 全局 | 高 28/34/40；圆角 7/8；字号 12/13/14；loading 保持宽度（§2.7.1） |
| `IconButton` | Size: `30/34/40`；Tone: `Default/Danger/AI` | Default / Hover / Focus / Active / Disabled | 弹窗关闭、刷新、历史、新建、@、复制、删除会话 | 圆角 8；hover 底 `#EEF2F8`；必须带 `aria-label` 与 tooltip |
| `LinkButton` | Tone: `Primary/Danger/Muted`；Size: `12.5/13` | Default / Hover（下划线）/ Focus / Disabled | 「引用」「选择该问题」「查看原话」「收起」「复制」 | 12.5px；图标 13；禁用色 `#9AA6B8` |
| `Kbd` | — | — | 「Ctrl K」「Enter」等快捷键提示 | 仅文案提示，不绑定功能 |
| `Avatar` | Size: `XS 22/SM 28/MD 38/LG 44/XL 64/User 36`；Kind: `Person/Group`；Tone: 8 色（按 id 哈希，不在 Figma 手选） | — | 全站 | 圆形；群头像圆角 10；白字 600 首字；不提供图片头像 |
| `Tag` | Tone: `OK/Info/Warn/Danger/Primary/Muted/Violet`；Icon: `None/Left` | 静态 | 状态、分类、计数说明 | 高 21，圆角 999，11.5/500；只表达状态 |
| `RoleTag` | Role: `Frontline/Ops/Manager/Admin` | 静态 | 资料卡、账号表、用户菜单、回答中负责人角色小字 | 高 19，圆角 6，11/600 |
| `Chip` | Style: `Default/Selected`；Icon: `None/Left` | Default / Hover / Selected / Disabled | 成员、共同群聊、「不点名」、上下文只读 chip | 高 26；可点击时 hover/选中见 §2.7.4 |
| `FilterChip` | Selected: `True/False`；Count: Boolean | Default / Hover / Selected | 消息筛选（全部/群聊/单聊/@我） | 高 25；选中 primary 实底白字 |
| `Badge` | Type: `Count/At`；Count: Text（`99+`） | 静态 | 侧栏角标、会话项 `@我` | 高 18 红底白字；不独立表达其他状态 |
| `Switch` | Size: `MD`；Label: Boolean | Off / On / Focus / Disabled | 只看我的任务、Skill 启用状态、模型开关（如有） | 38×22，滑块 18 |
| `Checkbox` / `Radio` | Checked / Indeterminate(可选) / Disabled | Default / Hover / Focus / Checked / Disabled | 引用证据多选、角色单选、Tool 白名单、消息行内多选（无） | 14–16px，`accent` primary；整行可点（含说明） |
| `Field` | Type: `Input/Textarea/Select/Date/Password/Custom`；Required: Boolean；State: `Default/Error/Disabled` | — | 全部表单 | Label 13/500 + 控件 + Hint 11.5 / Error 12；间距 4–6 |
| `Input` | Size: `MD 38/LG 42`；Prefix: `None/Icon`；Suffix: `None/Icon`；State: `Default/Error/Disabled/Readonly` | Default / Hover / Focus / Error / Disabled / Readonly | 登录、搜索、后台表单、日期 | 38px 高（登录 42）；圆角 8；focus ring 3px |
| `Textarea` | Rows: `2/3/8`；Counter: Boolean；AutoGrow: Boolean | 同上 | 回复草稿、Agent 输入、提示词模板、个人待办事项、审计无 | 见 §2.7.2；Agent 专用 `AgentComposer` |
| `Select` | Size: `MD 34/LG 38`；State: 同 Input | Default / Hover / Focus / Error / Disabled | 关联问题、回复到、操作类型筛选、Skill 角色等 | 右侧 chev 14；选项面板可用原生或自定义 listbox |
| `SearchField` | Size: `SM 34/MD 38/LG 42`；Clear: Boolean | Default / Hover / Focus / Filled | 工作台、消息、通讯录、后台、历史搜索 | 左图标 15–16；工作台搜索底 `#F4F5F7`；聚焦变白 + ring |
| `FormGrid` | Cols: `6/4/2/1`；Span: `w6/w3/w2` | — | 后台表单（模型配置、Skill 表单） | 桌面 6 列，≤1120 4 列，≤640 1 列 |

### 5.2 导航与容器组件

| 组件（Figma 名） | Variants / 属性 | 交互状态 | 主要使用位置 | 关键规格 |
|---|---|---|---|---|
| `SideNav` | Role: `Business/Admin`；Size: `Full 212/Collapsed 72/BottomBar` | Item: Default / Hover / Active / Focus | 全局（SHELL-01~03） | 品牌区 + 用户块 + 导航项 + AI 入口；管理端仅 1 项 |
| `UserMenu` | — | Open / Closed | 侧栏用户块（SHELL-04） | 宽 248，含退出登录；无身份切换 |
| `PageHeader` | Actions: `None/Primary/Actions`；WithSub: Boolean | — | P1 占位、错误页、可选页面头 | 高≥54，白底，标题 20/600 + 副标题 12 |
| `Card` | Type: `Default/Admin/Inset`；Padding: `16/18/12` | — | 工作台回复卡、后台卡片、内嵌块 | 默认圆角 12；Admin 圆角 14；Inset 圆角 8–10 浅底 |
| `StatCard` | Icon: Boolean；ValueType: `Number/Text` | — | 用户与权限、P1 看板（视觉参考） | 图标盒 34 + 数值 19/700 + 标签 11.5 |
| `SegmentedTabs` | Tab count 2–4；Size: `SM/MD` | Selected / Hover / Focus | 可选的分段（如审计每页条数切换可用 Select 替代） | 容器 `#E8EDF5`，选中白底 primary 600 |
| `AdminNav` | Active: `Users/Skills/Model/Audit`；Orientation: `Vertical/Horizontal` | Default / Hover / Active / Focus | 系统管理页内（ADM-12） | 212px；底部隔离说明；无角标 |
| `Table` | Density: `Default 42/Compact 36`；Columns: 文本属性 | Row: Hover / Selected（无）；Cell: 文本/标签/操作/空 `—` | 用户与权限、审计日志（P1 看板复用） | 表头 `#FAFBFD` 11.5/600；无竖线；表头 sticky 可选 |
| `Pagination` | Type: `Numbered/Simple+Size`；Pages: 变体演示 1/2/多页省略 | Page: Default / Current / Disabled / Hover | 工作台（每页 6，固定条数）、后台（20/50） | 高 32；左计数文案 + 右按钮；>7 页用省略号 |
| `KVList` | Cols: `1/2`；Dense: Boolean | — | 资料卡、会话信息、审批卡片参数、模型 meta | 标签 `text.tertiary` 12，值 `text.secondary` 12.5–13；标签宽 72–78 |
| `Modal` | Size: `XS 420/SM 580/MD 680/Source 720/Chat 880/XL 940/Agent 860`；Footer: Boolean | Opening / Open / Closing；Body: 默认/滚动 | 所有弹窗 | 头 14×18 / 体 16×18 / 底 12×18；圆角 14（Agent 16）；§2.7.5 |
| `ConfirmDialog` | Tone: `Danger/Primary` | Idle / Submitting | 停用账号、停用 Skill、删除会话、放弃修改（可选） | `Modal/XS` 420 派生；标题 15.5/600；危险主按钮 `danger` |
| `Popover` | Placement: `Bottom-End/Bottom-Start/Top-Start`；Width: `240/248/330/360` | Open / Closed | 会话信息、用户菜单、@ 候选、引用证据浮层 | 圆角 12，`shadow.pop`；点击外部/Esc 关闭 |
| `Banner` | Tone: `Info/OK/Warn/Danger/AI/Neutral`；Dismissible: Boolean；Action: Boolean | — | 关联问题提示、成功条、错误条、只读提示、登录提示条 | 圆角 8–10；内距 8–12；字号 12.5–13 |
| `EmptyState` | Size: `Page/Slim`；Action: `None/Primary/Soft`；Icon: 可选 | — | 列表/分区/页面空态 | 图标盒 52；标题 16/600；说明 13/1.7；Slim 无图标单行 |
| `Skeleton` | Shape: `Line/Circle/Rect/ListRow/TableRow/Card/Message` | Shimmer 1.4s | 各页加载 | 底 `#EEF2F7`，圆角 6；贴合真实内容 |
| `ErrorState` | Variant: `InlineCard/Page`；Retry: Boolean | — | 列表/分区/页面加载失败 | 底 `#FFF8F7` 边框 `#F1C9C4`；[重试] `soft sm` |
| `ToastHost` | Position: `BottomCenter` | Visible 2.8s | 全局单例 | 深色胶囊；`aria-live=polite`；同刻仅一条 |

### 5.3 业务领域组件

| 组件（Figma 名） | Variants / 属性 | 交互状态 | 主要使用位置 | 关键规格 |
|---|---|---|---|---|
| `EvidenceRef` | Type: `Cite 22×22/Id 标签/Plain 文本` | Default / Hover / Focus / Disabled（无权限时降级 Plain 或隐藏） | 当前进展、证据区、问题来源、Agent 来源、审计编号 | Cite `[1]` 22×22 圆角 6 `#EAF0F9`；Id 等宽 11.5 边框 `#D9E1EE`；hover 主色 |
| `ContextChip` | Type: `AtThis Event/Question/Conversation`；Removable: Boolean；Size: `Input 28/History 22` | Default / Hover(仅 Removable) / Disabled(输入禁用时) | Agent 输入区、用户消息展示、历史消息 | `@this` 用 `ai.soft`；问题用 `primarySoft`；可选 ×（仅输入区，且仅非活跃 Run 时） |
| `MessageBubble` | Side: `Other/Me`；Quote: Boolean；AtMe: Boolean；Hovered: Boolean | Default / Hover(显示引用) / Focus / Highlight(定位闪烁) | 消息页消息流 | 对方 `#F4F6FA` 圆角 `4 12 12 12`；己方渐变蓝圆角 `12 4 12 12`；最大宽 78%/620px |
| `ChatBubble`（Agent 用户消息） | WithContext: Boolean；State: `Sending/Sent/Failed`（乐观发送时失败由回答卡承接） | 同上 | Agent 弹窗用户消息 | 渐变蓝圆角 `13 4 13 13`；13.5/1.6 白字；右侧时间 10.5 |
| `MessageCard` | Type: `Normal/Me/Anchor`；Quote: Boolean；Footer: Boolean；BoundTag: Boolean | Hover（显示操作） | `ChatModal`、`SourceMessageModal` | 白底 1px `line` 圆角 10 内距 8×10；anchor 底 `#F0F5FF` 边框 `#709BEE` + 左 3px 主色；footer 含引用/编号/问题答复 tag |
| `MentionPicker` | Mode: `Popover/Inline chips` | Open/Closed；无匹配占位 | 消息页 @ 候选、ChatModal 点名行 | 候选仅活跃成员且排除自己；↑↓/Enter/Esc |
| `MessageComposer` | Surface: `MessagePage/ChatModal`；QuoteBar: Boolean；ReplyTo: Boolean | Empty / Typing / Sending / Disabled(Readonly) | 消息页输入区、ChatModal 回复模式 | 消息页：Textarea+@+发送；ChatModal：发往行+绑定条+点名行+引用条+Textarea+错误条+底栏 |
| `ChatModal` | Mode: `Read/Reply`；Bound: Boolean；State: `Loading/Ready/Restricted` | Read ↔ Reply；Sending；Error | 来自来源弹层/回复成功/Agent 证据 | 880×≤940；头部 meta + 定位消息卡 + 底栏/输入区（§4.6） |
| `SourceMessageModal` | State: `Loading/Ready/Empty/Error` | 加载更早；打开会话 | 工作台、Agent 证据引用 | 720px；消息卡 + anchor + 底部 [打开会话]；z 105 |
| `PersonalTodoModal` | Mode: `Create/Edit` | Idle / Saving / Error | 事件详情任务与待办 | 580px；事项 ≤80 + 期限可选；移除（编辑态） |
| `ProfileModal` | Disabled: Boolean；Self: Boolean | — | 通讯录资料卡 | 580px；头像 XL + KVList + 共同群聊 chips + 发消息 |
| `TraceTimeline` | State: `Running/Done/Failed/Stopped`；Expanded: Boolean；Summary: Text | 展开/折叠；运行中自动展开、完成自动折叠 | Agent 回答卡 | 摘要行「执行过程 · N 步 · M 次工具调用 · 耗时」；展开为编号/状态点时间线；不展示私有推理 |
| `TraceStep`（时间线项） | Type: `RunStarted/Status/ToolRead/ToolResult/Approval/ToolWrite/Error/Finished`；Status: `Running/Done/Failed/Waiting/Cancelled` | 只读（Error 可含重试整条 Run） | TraceTimeline 内部 | 21px 状态圆点 + 连接线 + 标题 12.5/600 + 结果 12.5 + 详情 12 |
| `ApprovalCard` | Tool: `CreateQuestion/CreateTask`；State: `Waiting/Confirming/Success/Failed/Cancelled/Expired` | 按钮：Default / Hover / Loading / Disabled | Agent 时间线内 | 等待态底 `#FFFBF5` 边框 `#F0DCB6`；成功 `#F1FAF5`；失败 `#FDF3F2`；取消 `#F7F8FC`；超时 `#FFF8EC`；参数 KV 行；确认/取消按钮仅等待态出现 |
| `AgentAnswerCard` | RunState: `Running/WaitingApproval/Done/Failed/Stopped/Timeout`；HasTrace: Boolean；HasMissing: Boolean；HasRefs: Boolean；HasObjectLink: Boolean | 折叠/展开执行过程；复制；重试；重新生成 | Agent 弹窗 | 头部（AI 助手 + 状态 tag + 时间/技能）→ Trace → 正文（type.answer，流式光标）→ 信息缺口 → 来源 → 对象链接 → 底栏（免责声明 + 操作） |
| `AgentComposer` | State: `Empty/Typing/Running/WaitingApproval/Disabled`；HasContext: Boolean；OverLimit: Boolean | Send / Stop / Focus | Agent 弹窗底部 | 圆角 18 输入盒；上下文 chips 行；Enter 发送 / Shift+Enter 换行；500 字计数；运行中变 [停止]；等待确认禁用 |
| `AgentHistoryPane` | Mode: `Inline/Overlay`；State: `Empty/Loading/Error`；ItemState: `Default/Active/Deleting` | 选择/删除/搜索 | Agent 弹窗左栏（可收起） | 宽 232；标题 + 时间 + N 问；删除需确认；运行中禁用切换 |
| `AgentModal` | Layout: `HistoryOpen/HistoryClosed`；RunState: 同上；HasMessages: Boolean | 打开/关闭/最小化（无） | 全局（AG-01~12） | 860×min(86dvh,820)；头 56；点击遮罩不关闭；`aria-modal`；焦点陷阱 |
| `SkillCard` | Enabled: Boolean | Hover；Toggle loading | Skill 管理列表 | 名称 + 状态 tag + 说明 + Tool 代码胶囊 + 编辑/启停 |
| `SkillFormModal` | Mode: `Create/Edit`；ToolCount: 0–5 | Idle / Saving / Error | Skill 管理 | 680px；名称 20 / 说明 100 / 模板 4000；Tool 复选列表（只读/写入·需确认 tag） |
| `ToolOptionRow` | Mode: `Read/Write`；Checked: Boolean | Default / Hover / Checked | Skill 表单 | checkbox + 中文名 + 等宽工具名 + 类型 tag + 一行说明 |
| `RoleFormModal` | Protected: Boolean；Self: Boolean | Idle / Saving / Error | 用户与权限 | 580px；4 个角色单选项卡片 + 保护提示条 |
| `AuditFilterBar` | — | Default / Error(日期) | 审计日志 | 时间范围 ×2 + 操作人 + 操作类型 + 关键词 + 查询/重置 |
| `ConnectionStatusPill` | State: `Unconfigured/Untested/Testing/OK/Failed` | — | 模型配置卡片 1 头部 | 高 28 胶囊；真实状态，禁止写死延迟 |
| `ConnectionTestResult` | Tone: `OK/Failed` | — | 模型配置卡片 1 底部 | 成功含模型名与延迟；失败含可读原因 + 检查建议 |

### 5.4 状态标签文案映射（统一字典）

| 类别 | 枚举/值 | 中文标签 | tone |
|---|---|---|---|
| 问题 | `UNCLAIMED` / `OPEN` / `REPLIED` / `CONFIRMED` / `RESOLVED` / `REOPENED` / `PARTIAL` | 待认领 / 待回复 / 已回复 · 待确认 / 已确认收到 / 已解决 / 重新处理中 / 部分恢复 · 待验证 | warn / info / primary / info / ok / danger / warn |
| 任务 | `UNCONFIRMED` / `ASSIGNED` / `COMPLETED` | 待认领 / 已分配 / 已完成 | warn / info / ok |
| 账号 | `ACTIVE` / `DISABLED` | 启用 / 停用 | ok / muted |
| 待处理标签（事件行） | 派生 | 等我答 / 等对方答 / 我要做（可多个） | primary |
| Agent 运行 | `RUNNING` / `WAITING_APPROVAL` / `SUCCEEDED` / `FAILED` / `CANCELLED` / `TIMEOUT` | 生成中 / 等待你确认 / 已完成 / 未完成（失败）/ 已停止 / 已超时 | primary / warn / ok / danger / muted / warn |
| Tool 调用 | `PROPOSED` / `PENDING_APPROVAL` / `APPROVED` / `REJECTED` / `EXECUTING` / `SUCCEEDED` / `FAILED` / `CANCELLED` | 待调用 / 等待确认 / 已确认 / 已拒绝 / 执行中 / 已完成 / 执行失败 / 已取消 | muted / warn / primary / muted / info / ok / danger / muted |
| 审计结果 | `SUCCESS` / `FAILED` / `DENIED` | 成功 / 失败 / 拒绝 | ok / danger / warn |
| 证据类型 | 普通 / `CONTEXT_ONLY` | （类型名由后端给出） / 只读背景 | muted |
| 问题答复消息 | 回复来自问题答复 | 问题答复 | info |

### 5.5 复用规则与禁止事项

1. **只用 token**：颜色、字号、间距、圆角、阴影、z-index 一律引用 `design-tokens.json` 对应值；禁止在页面层写裸色值/裸阴影。
2. **状态色只走 `statusMap`**：业务状态标签不得手选 tone；新增状态先改 token 文件与本文档再实现。
3. **单一主操作**：同一卡片/弹窗/表单底部最多一个 `primary` 或 `danger` 实心按钮；其余为 `ghost/default`。
4. **弹窗单栈**：同一时刻仅一个主 `Modal`（z 100）；允许的嵌套仅限：Agent(95) 之上开 `SourceMessageModal`/`ChatModal`（z 105），确认对话框 z 110；禁止三层以上业务弹窗叠加。
5. **确认与审批**：破坏性操作（停用账号、停用 Skill、删除会话、放弃修改）一律 `ConfirmDialog`；写入 Tool 一律 `ApprovalCard` 内联确认，不得用浏览器原生 `confirm()` 或 Toast 替代。
6. **错误呈现分层**：字段错误在字段下；表单/弹窗错误在弹窗内 banner；发送失败在输入区上方 banner 且保留草稿；页面加载失败用 `ErrorState`；全局兜底才用 Toast。
7. **空态与加载**：列表/表格首次加载用贴合形状的 `Skeleton`（≥3 行），禁止整页转圈；空态必须含标题 + 引导说明（可选 1 个动作）；搜索空态与数据空态文案区分。
8. **证据引用**：消息编号/引用一律用 `EvidenceRef`，点击统一打开 `SourceMessageModal`（不直接跳转消息页，避免丢失工作台上下文）。
9. **时间与编号**：时间格式与编号等宽由统一工具格式化（§2.3.3）；不在页面内做本地时区换算/相对时间（如“3 分钟前”）。
10. **权限展示**：前端隐藏/禁用入口仅作体验优化，最终由服务端 401/403 裁决（BR-01）；无权限态必须给出原因与出口。
11. **去演示词**：组件默认文案、占位符、tooltip、示例数据中不得出现「模拟/演示/本地规则/时点/工单/样例/预设/试跑/失败注入」等（§8.3）。
12. **禁止伪造状态**：不写死连接延迟/在线状态/未读数/成功率；不显示未由服务端返回的计数或对象编号。
13. **A11y**：所有 icon-only 按钮有 `aria-label`；弹窗焦点陷阱 + Esc 关闭（除说明的例外）+ 焦点归还；流式回答容器 `aria-live="polite"`；颜色不作为唯一状态表达（同时有文字/图标）。
14. **不保留的组件**：不复刻场景独立助手、独立 AI 页面、模拟条、身份切换弹窗或授权申请面板。双栏共用一个 Agent，样式使用正式设计 token。

---

## 6. 关键用户流程（Figma 连线建议）

> 每条流程在 Figma 页面 `10 Flows` 画布放一条横向流程线（上排正常路径、下排异常分支），用 Prototype 连线串联对应画板；标注格式 `步骤 | 屏（画板编号）| 动作 → 结果 | 需求`。实际点击原型连接从 §7.4 的起始画板开始。

### F-01 登录 → 角色落地（UC-01 / FR-AUTH-01~04）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `AUTH-01 登录` | 输入账号、密码 → 点击 [登录] 或 Enter | FR-AUTH-01 |
| 2a | `AUTH-01` → 按钮 Loading「登录中…」 | 成功（业务用户）→ 跳转 `WB-01 工作台-与我相关` | FR-AUTH-02/04 |
| 2b | `AUTH-01` → `SHELL-03 管理员外壳` / `ADM-01 用户与权限-列表` | 成功（管理员）→ 落地系统管理 | FR-AUTH-04 |
| 3a | `AUTH-02 登录-校验与错误` | 空账号/空密码 → 字段下错误；凭据错误 → danger 条「账号或密码错误，请重试。」（不区分账号是否存在） | FR-AUTH-01 |
| 3b | `AUTH-03 登录-过期与停用提示` | 停用账号（凭据正确）→ warn 条「账号已停用，请联系系统管理员。」；`?reason=expired` → info 条「登录已过期，请重新登录。」 | FR-AUTH-03 |
| 4 | 任意页 → 令牌过期（401） | 清除登录态 → `AUTH-03`（过期条）；业务请求被拒 | FR-AUTH-02/03 |
| 5 | 侧栏用户块 → `SHELL-04 用户菜单` | 点击 [退出登录] → 返回 `AUTH-01`（info 条「已退出登录」） | FR-AUTH-02 |
| 6 | `SHELL-05 无权限与 404` | 业务用户访问 `/admin/*` 或管理员访问 `/work` → 403 页（按角色给主按钮） | FR-AUTH-04、BR-09 |

**Figma 连线提示**：`AUTH-01` [登录] → 用两个独立的 On click 热区分别连 `WB-01`（演示业务用户）与 `ADM-01`（演示管理员），在画板说明中写明真实跳转由角色/redirect 决定；`AUTH-01` 右上角放「查看异常态」连线到 `AUTH-02`/`AUTH-03`（仅原型演示，不进入产品界面）。

### F-02 工作台浏览 → 事件详情 → 来源消息 → 会话（UC-04 / UC-02 / FR-WB-01~05/08、FR-MSG-07）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `WB-01 工作台-与我相关` | 默认「与我相关」；切换分类/输入搜索/翻页 → 列表与计数刷新；点行（如 YS-1102） | FR-WB-01~04/11 |
| 1b | `WB-03 工作台-搜索与无结果` | 无匹配 → 空态 + [清空搜索] | FR-WB-03 |
| 2 | `WB-05 事件详情-总览` | 首屏读到 进展/下一步/责任人；浏览 事件进展/问题与协作/任务与待办/消息证据 | FR-WB-05/11 |
| 3 | `WB-05` → 点击任意来源编号（如 `MA000803`）→ `WB-10 事件详情-来源消息弹层` | 定位消息高亮 + 前后各 6 条；[加载更早] 可继续 | FR-WB-08 |
| 4 | `WB-10` → 点击 [打开会话] → `CHAT-01 会话弹窗-阅读模式` | 同一消息定位；可继续浏览会话；[去回复]（可写时）→ `CHAT-02` | FR-MSG-07、FR-WB-08 |
| 5 | `WB-05` 关闭弹层 → 返回 `WB-05` | 保留原页面与滚动位置；焦点回到触发编号 | FR-MSG-07 |
| 异常 | `WB-11 事件详情-只读/无权限/不存在` | 事件不可见/不存在 → 空态 + [返回工作台] | BR-03 |

### F-03 工作台回复 → 问题变为「已回复 · 待确认」（UC-04 / FR-WB-06、FR-MSG-10、BR-14）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `WB-06 事件详情-回复与协作` | 「关联问题」选 `Q-101 剩余高校复测进度 · 待回复` → 提示条「将关联问题 Q-101；发送后问题状态变为「已回复 · 待确认」。」；「回复到」自动/手动选可写会话「高校保障群（群聊 · 12 人）」 | FR-WB-06、BR-14 |
| 2 | `WB-06` | 输入草稿；点 [+ 引用证据] → 浮层仅列目标会话证据 → 勾选 `MA000803` → chip 出现 | FR-WB-06、BR-04 |
| 3 | `WB-06` → 点击 [发送回复]（或 Ctrl+Enter）→ Loading「发送中…」 | 前端禁用控件防重复；服务端校验会话可写 + 证据归属 + 幂等 | FR-WB-06、FR-MSG-11、BR-04/13 |
| 4 | `WB-08 事件详情-回复成功` | ok 提示条「已发送到「高校保障群」· 问题 Q-101 已标记为「已回复 · 待确认」」+ [查看会话]；Q-101 卡片状态 tag 更新为 `primary`「已回复 · 待确认」，答复数 +1；草稿与引用清空 | FR-WB-06、FR-MSG-10、BR-12/14 |
| 4b | `WB-08` → 点 [查看会话] → `CHAT-04 会话弹窗-绑定问题答复成功` | 会话中可见新消息（带引用预览） | FR-MSG-07 |
| 5（异常） | `WB-07 事件详情-回复校验与错误` | 目标会话不可写 / 引用不属于目标会话 / 网络失败 → danger 条「未能发送：{原因}」+ [重试]；草稿保留，问题状态不变 | FR-WB-06、BR-04/14 |
| 6（普通消息） | `WB-06` 关联问题 =「不关联问题（普通消息）」 | 提示条变「普通消息：不会改变任何问题状态。」；发送成功后不出现问题标记 | FR-MSG-10、BR-14 |
| 分支 | `CHAT-02 会话弹窗-回复模式`（从问题绑定会话进入） | 绑定条显示「这是问题 Q-101 的答复：发出后问题将标记为「已回复 · 待确认」。」；发送成功 → `CHAT-04` | FR-MSG-10、FR-WB-06 |

### F-04 工作台 Agent `@this` → 事件分析（UC-05 / FR-WB-09、FR-AGENT-01/03/05/07）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `WB-05 事件详情-总览`（回复区可先选问题 Q-101） | 点击标题行 [用 AI 助手分析] → 打开 Agent 弹窗（新会话） | FR-WB-09、FR-AGENT-01 |
| 2 | `AG-10 Agent 弹窗-@this 事件分析` | 输入框自动填入 `@this 分析当前事件的进展、问题与下一步`；上下文 chips：`@this 事件 YS-1102 · 三所高校…`（+ 可选 `问题 Q-101`）；光标末尾；不自动发送 | FR-WB-09 |
| 3 | `AG-10` → 点击发送（或 Enter）→ `AG-03 Agent 弹窗-流式生成中` | 用户消息上屏（带上下文 chips）；回答卡出现「生成中」；执行过程时间线展开，实时显示步骤 | FR-AGENT-02/03 |
| 4 | `AG-04 Agent 弹窗-只读 Tool 与执行过程` | 时间线出现「调用工具 analyze_event（事件分析）· 参数 eventId=YS-1102」→「工具返回：进展、4 个问题、3 个任务、8 条证据」；随后正文流式输出 | FR-AGENT-03/04/05 |
| 5 | `AG-02 Agent 弹窗-多轮对话与证据引用` | 回答完成：时间线折叠为「执行过程 · 3 步 · 1 次工具调用 · 6.4s」；正文带 `[1][2][3]`；来源行 + 免责声明；继续追问「还缺哪些验证结果？」（仍保持事件上下文） | FR-AGENT-01/03/07 |
| 6 | `AG-02` → 点击引用 `[2]` → `WB-10 来源消息弹层`（叠在 Agent 上，z 105） | 定位原消息；关闭后回到 `AG-02` 且会话不变 | FR-AGENT-07、FR-MSG-07 |
| 7（异常） | `AG-12 Agent 弹窗-异常与权限拒绝` | 上下文事件不可见（伪造/权限变化）→ 错误项「无权访问该事件或内容不存在」+ 失败卡片，不编造回答 | FR-AGENT-07/09、BR-07 |

### F-05 消息 AI 总结 → 同一 Agent 弹窗（UC-06 / FR-AGENT-01/05）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `MSG-01 消息-默认会话`（选中「高校保障群」） | 点击会话头部 [AI 总结] → 打开 Agent 弹窗（新会话） | FR-AGENT-01 |
| 2 | `AG-11 Agent 弹窗-消息 AI 总结` | 上下文 chip「会话 · 高校保障群（群聊）」；输入框预填「总结当前会话的要点、进展与待办」；不自动发送 | FR-AGENT-01、假设 A-04/A-06 |
| 3 | `AG-11` → 发送 → `AG-03` → `AG-04` | 时间线显示 `summarize_conversation` 调用（参数 conversationId，范围由 Tool 默认）与结果摘要；正文流式输出 要点/进展/待跟进/待确认 | FR-AGENT-02/03/05 |
| 4 | `AG-02` | 回答带来源 `[1][2]…` 与信息缺口（如无）；复制；点击引用打开来源消息弹层 | FR-AGENT-03/07 |
| 5 | 关闭弹窗 → 回到 `MSG-01` | 消息页状态不变（不丢草稿/选中会话）；Agent 会话可在 [历史] 中再次打开 | FR-AGENT-01/08 |
| 分支 | `AG-12` | 模型不可用/超时 → 失败卡片 + 可读错误 + [重试]；不阻塞消息页 | FR-AGENT-09 |
| 追问 | `AG-02` | 用户继续问「只看近 30 天」→ 同会话多轮，Agent 可再次调用 `summarize_conversation(timeRange)` | FR-AGENT-05 |

### F-06 Agent 写入 Tool → 确认卡片 → 确认 / 取消（UC-07 / FR-AGENT-04/06/09）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `WB-05` → [用 AI 助手分析] → `AG-10`（或全局入口 `AG-01`） | 用户发送「帮我给 YS-1102 创建一个任务：今晚 22:00 前核对第三所高校复测结果，负责人张涛，期限 12-27」 | FR-AGENT-01/04 |
| 2 | `AG-03` → 时间线出现只读/规划步骤后，出现审批卡片 → `AG-05 Agent 弹窗-写入确认卡片（等待确认）` | 卡片：`create_task · 创建任务` + `写入操作` tag；目标对象 事件 YS-1102；任务说明/负责人 张涛（运维人员）/期限 2026-12-27/来源消息 chips；Run tag「等待你确认」；输入区禁用 | FR-AGENT-06、BR-06 |
| 3a（确认） | 点击 [确认执行] → `AG-06 Agent 弹窗-已确认执行中/成功` | 按钮 loading「已确认，正在执行…」→ 服务端校验权限/参数 → 成功：卡片成功态「已确认 · 已创建任务 TASK-031」+ [在工作台查看]；时间线追加步骤；Run 恢复，模型继续流式给出最终答复 | FR-AGENT-04/06、BR-06/08 |
| 3b（取消） | 点击 [取消] → `AG-07 Agent 弹窗-已取消/已超时` | 卡片取消态「已取消 · 未写入任何数据」；无数据写入；时间线「已取消执行」；模型继续说明未创建（或结束） | FR-AGENT-06、BR-06 |
| 3c（超时） | 审批 TTL 过期（建议 10 分钟）→ `AG-07` | 卡片超时态「确认已超时 · 未执行任何操作」；无按钮；不产生数据 | FR-AGENT-06、假设 A-05 |
| 4（写入失败） | `AG-05` → 点击确认后 → `AG-12` | 负责人已停用 / 事件不可见 / 参数校验失败 → 失败态卡片「执行失败：{原因}」+「未写入任何数据，可重新向 AI 助手发起请求。」；无半成品 | FR-AGENT-09、BR-06 |
| 5 | `AG-06` → [在工作台查看] | 关闭 Agent 弹窗并跳转 `WB-05 事件详情-总览`（任务与待办中出现 TASK-031）；Agent 会话保留在历史 | FR-AGENT-01/06 |
| 6 | 重复点击确认/取消 | 按钮立即禁用；服务端幂等返回已处理结果；不重复写入/重复审批 | BR-06、FR-AGENT-06 |
| 分支（创建问题） | 同 F-06 步骤，卡片为 `create_question · 创建问题单`（问题标题/描述/处理人/来源消息）→ 成功态「已创建问题 Q-131」 | — | FR-AGENT-05/06 |

### F-07 管理员配置模型 / Skill → 审计（UC-08 / FR-ADMIN-02/03/04）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `ADM-01 用户与权限-列表` → 点击 tab「Skill 管理」→ `ADM-04 Skill 管理-列表` | 管理员登录后默认进入用户与权限；切换 tab 更新 URL `/admin/skills` | FR-ADMIN-01/02 |
| 2 | `ADM-04` → 点击 [新建 Skill] 或 [编辑] → `ADM-05 Skill 管理-新建与编辑` | 填写名称/说明/提示词模板；勾选白名单（如 `analyze_event` + `create_task`）；启用开关；保存 → Toast「已创建 Skill」/「已保存 Skill」 | FR-ADMIN-02、BR-05 |
| 2b | `ADM-06 Skill 管理-停用确认与空态` | 点击 [停用] → 确认弹窗 → [确认停用] → 卡片置灰 + 状态「已停用」；空列表显示空态 | FR-ADMIN-02 |
| 3 | 点击 tab「模型配置」→ `ADM-07 模型配置-已配置`（新环境为 `ADM-08 未配置`） | 查看/编辑 base_url、model、api_key（脱敏 + 更换）、temperature/max_tokens/timeout_seconds | FR-ADMIN-03、BR-10 |
| 4 | `ADM-07` → 点击 [测试连通性] → `ADM-09 模型配置-连通性测试` | 按钮「测试中…」+ 状态胶囊「测试中…」→ 结果条「连接成功 · 模型 {model} · 延迟 {N} ms」或「连接失败：{原因}」+ 检查建议 | FR-ADMIN-03 |
| 5 | `ADM-07` → 点击 [保存配置] | 校验失败 → 字段下错误（`ADM-08` 校验态）；成功 → Toast「模型配置已保存」、meta 更新、状态回到「未测试」、api_key 变脱敏展示 | FR-ADMIN-03、BR-10 |
| 6 | 点击 tab「审计日志」→ `ADM-10 审计日志-列表与筛选` | 按时间范围/操作人/操作类型（模型配置、Skill 管理）/关键词筛选项 → 查询 → 分页查看到「修改模型配置」「新建 Skill」等记录；[请求 ID 复制] | FR-ADMIN-04、BR-08 |
| 7（异常） | `ADM-05` / `ADM-08` / `ADM-11` | 表单校验错误内联；接口失败弹窗内/页内错误；审计空态与错误态 | FR-ADMIN-02~04 |

### F-08 通讯录发起单聊（UC-03 / FR-DIR-01~05）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `DIR-01 通讯录-人员列表` | 选部门或搜索姓名/岗位/角色 → 列表过滤并显示计数 | FR-DIR-01/03 |
| 2 | 点击 [查看资料] → `DIR-03 资料卡` | 查看 账号/部门/岗位/主管/角色/状态/共同群聊 | FR-DIR-04 |
| 3 | `DIR-03` → 点击 [发消息] | 后端获取或创建与对方的单聊；按钮 loading | FR-DIR-05 |
| 4 | → `MSG-01 消息-默认会话`（选中该单聊，`?cid=`） | 进入单聊会话；Toast「已打开与 {姓名} 的会话」；可立即输入发送 | FR-DIR-05、FR-MSG-01/04 |
| 分支 | `DIR-02 通讯录-群聊列表` → [打开会话] → `MSG-01`（`?cid=`） | 打开已有群聊 | FR-DIR-02 |
| 异常 | `DIR-04 通讯录-搜索无结果/停用/加载错误` | 停用账号：[发消息] 禁用 + tooltip「账号已停用，无法发起会话」；搜索无结果空态；加载失败 ErrorState | FR-DIR-01/03 |

### F-09 管理员停用账号 / 修改角色（UC-08 / FR-ADMIN-01、FR-AUTH-05）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `ADM-01 用户与权限-列表` | 搜索目标账号；查看统计卡与状态 | FR-ADMIN-01 |
| 2 | 点击 [停用] → `ADM-02 用户与权限-停用确认` | 确认弹窗说明后果 → [确认停用]（danger）→ loading「停用中…」→ Toast「已停用 {姓名}」、行状态变「停用」、统计更新 | FR-ADMIN-01、FR-AUTH-03 |
| 2b | `ADM-01` 点击 [启用] | 无需确认；按钮 loading → Toast「已启用 {姓名}」 | FR-ADMIN-01 |
| 3 | 点击 [修改角色] → `ADM-03 用户与权限-修改角色` | 选新角色 → [保存角色] → Toast「已更新 {姓名} 的角色为 {新角色}」 | FR-ADMIN-01 |
| 4（保护） | `ADM-03` | 目标为唯一启用管理员且新角色≠管理员 → danger 条「至少保留一个系统管理员账号，无法移除最后一个系统管理员。」[保存角色] 禁用；内置管理员行无 [停用]（显示「内置账号 · 不可停用」） | FR-AUTH-05、FR-ADMIN-01 |
| 4b（本人） | `ADM-03` | 修改当前登录账号角色 → warn 条「你正在修改当前登录账号的角色，保存后将按新角色重新登录。」；保存后强制重新登录 | 假设 A-10 |
| 5 | `ADM-10 审计日志-列表与筛选` | 按操作类型「账号与角色」筛选可见「停用账号 / 修改角色」记录 | FR-ADMIN-04、BR-08 |

### F-10 消息页发送与引用回复（UC-02 / FR-MSG-01~06/11）

| 步骤 | 屏（画板） | 动作 → 结果 | 需求 |
|---|---|---|---|
| 1 | `MSG-01 消息-默认会话` | 点击会话项「高校保障群」→ 加载最近 30 条；可 [加载更早] | FR-MSG-01/03 |
| 2 | 输入文本（可点 [@] 或输入 `@` 选成员）→ 点击 [发送] 或 Ctrl+Enter | 发送中「发送中…」→ 成功：消息追加到底部、会话列表摘要更新并置顶、Toast「已发送」；清空输入 | FR-MSG-04/11 |
| 3 | 鼠标移到某条消息 → 点击 [引用] | 输入区上方出现引用条「回复 {姓名}：{摘要} ×」；输入回复并发送 → 新消息气泡内显示引用预览 | FR-MSG-05 |
| 4 | 点击新消息内的引用预览 | 滚动到原消息并高亮 1.2s | FR-MSG-05 |
| 5（异常） | `MSG-05 消息-发送中/失败/草稿保留` | 发送失败 → 输入区上方 danger 条「发送失败，内容已保留，请重试」+ [重试]；草稿、引用、@ 保留 | FR-MSG-04、BR-13 |
| 6（筛选） | `MSG-02 消息-@我筛选与搜索无结果` | 切换「@我」/输入关键词 → 会话列表与计数更新；无结果 slim 空态 | FR-MSG-02/09 |
| 7 | 点击 [会话信息] → `MSG-03 消息-会话信息弹层` | 查看成员 chips 与相关事项；点相关事项 → 跳转 `WB-05 事件详情` | FR-MSG-06 |

---

## 7. Figma 文件组织与交接规范

### 7.1 文件与页面结构

Figma 文件命名：`Astra · 正式版 UI/UX（P0）`；版本号 `v1.0`。页面（Pages）从左到右：

| 页面 | 内容 | 备注 |
|---|---|---|
| `00 Cover & 导读` | 封面（项目/版本/日期/状态）、阅读顺序、画板编号规则、角色与权限速查、假设清单入口、变更记录 | 评审第一屏 |
| `01 Foundations` | Color Variables（按 §2.2 路径）、Text Styles（§2.3.2）、Number Variables（space/radius/size/layout）、Effect Styles（shadow）、Breakpoints 标注、Icons 组件集、Logo/AI 徽标 | 变量发布为团队库，页面内只引用变量 |
| `02 Components` | §5 全部组件集与变体（按 基础/表单/导航容器/业务/弹窗反馈 分区摆放） | 组件说明写在 Description 中，含所有状态与假设标记 |
| `03 Auth & Shell` | AUTH-01~03、SHELL-01~05 | 登录与外壳 |
| `04 Workbench` | WB-01~12 | 工作台列表与详情 |
| `05 Messages & Chat` | MSG-01~06、CHAT-01~05 | 消息页与会话弹窗 |
| `06 Directory` | DIR-01~04 | 通讯录与资料卡 |
| `07 Agent` | AG-01~12 | 全局 Agent 弹窗全部状态 |
| `08 Admin` | ADM-01~12 | 系统管理 4 个 tab 与后台外壳 |
| `09 P1 Placeholder` | P1-01、P1-02（以及仅作归档说明的 P1-03） | 只做占位与 IA 说明 |
| `10 Flows` | F-01~F-10 流程总览板 + 走查入口（Start frame 标记） | 横向流程图 + 原型入口索引 |
| `99 Archive / P1` | 删除项说明（旧 AI 页、身份切换、会签等对照）、P1 预留（个人记忆/个人 Skill）、废弃探索 | 不进入开发交付 |

### 7.2 画板清单与命名（`编号 名称 / 优先级`）

> 页面画板统一 1440×900（1440×900 为基准视口）；标注「长页」的为 1440×1000–1120（真实页面可纵向滚动，Figma 用长画板展示全貌）；弹窗类画板在 1440×900 页面上叠加遮罩展示。组件状态在 `02 Components` 完整维护，画板只展示代表性状态。

| 编号 | 画板名（Figma 图层名） | 尺寸 | 所属页 | 说明 |
|---|---|---|---|---|
| AUTH-01 | `AUTH-01 登录 / P0` | 1440×900 | 03 Auth & Shell | 默认登录页 |
| AUTH-02 | `AUTH-02 登录 - 校验与错误 / P0` | 1440×900 | 03 | 字段校验 + 凭据错误 |
| AUTH-03 | `AUTH-03 登录 - 过期与停用提示 / P0` | 1440×900 | 03 | info 过期条 + warn 停用条 |
| SHELL-01 | `SHELL-01 业务外壳 - 一线员工 / P0` | 1440×900 | 03 | 以工作台列表为内容示例 |
| SHELL-02 | `SHELL-02 业务外壳 - 业务管理人员 / P0` | 1440×900 | 03 | 含 P1 占位入口 |
| SHELL-03 | `SHELL-03 管理员外壳 / P0` | 1440×900 | 03 | 仅系统管理 |
| SHELL-04 | `SHELL-04 用户菜单 / P0` | 1440×900 | 03 | 用户块弹层 + 退出登录 |
| SHELL-05 | `SHELL-05 无权限与 404 / P0` | 1440×900 | 03 | 403（管理员/业务）、404 |
| WB-01 | `WB-01 工作台 - 与我相关（默认）/ P0` | 1440×900 | 04 Workbench | 基准列表页 |
| WB-02 | `WB-02 工作台 - 其他可见与全部 / P0` | 1440×900 | 04 | 分类切换/标题栏状态 |
| WB-03 | `WB-03 工作台 - 搜索与无结果 / P0` | 1440×900 | 04 | 有结果/无结果双态 |
| WB-04 | `WB-04 工作台 - 加载/错误/空态 / P0` | 1440×900 | 04 | 骨架、ErrorState、三类分类空态 |
| WB-05 | `WB-05 事件详情 - 总览 / P0` | 1440×1120 长页 | 04 | 基准详情（进展/回复/四分区） |
| WB-06 | `WB-06 事件详情 - 回复与协作 / P0` | 1440×1120 长页 | 04 | 已选问题/会话/引用证据/草稿 |
| WB-07 | `WB-07 事件详情 - 回复校验与错误 / P0` | 1440×1120 长页 | 04 | 不可写/引用清理/发送失败 |
| WB-08 | `WB-08 事件详情 - 回复成功 / P0` | 1440×1120 长页 | 04 | ok 提示条 + 问题状态更新 |
| WB-09 | `WB-09 事件详情 - 个人待办弹窗 / P0` | 1440×900 | 04 | 新增/编辑 + 移除按钮 |
| WB-10 | `WB-10 事件详情 - 来源消息弹层 / P0` | 1440×900 | 04 | 定位消息 + 加载更早 |
| WB-11 | `WB-11 事件详情 - 只读/无权限/不存在 / P0` | 1440×900 | 04 | 只读回复区、事件不可见、加载失败 |
| WB-12 | `WB-12 事件详情 - 任务与待办（只看我的任务）/ P0` | 1440×1000 长页 | 04 | 过滤态 + 无结果态 |
| MSG-01 | `MSG-01 消息 - 默认会话 / P0` | 1440×900 | 05 Messages & Chat | 两栏满屏基准 |
| MSG-02 | `MSG-02 消息 - @我筛选与搜索无结果 / P0` | 1440×900 | 05 | 筛选 + 搜索空态 |
| MSG-03 | `MSG-03 消息 - 会话信息弹层 / P0` | 1440×900 | 05 | 成员 chips + 相关事项 |
| MSG-04 | `MSG-04 消息 - AI 总结入口 / P0` | 1440×900 | 05 | 悬停/点击态与去 Agent 的入口标注 |
| MSG-05 | `MSG-05 消息 - 发送中/失败/草稿保留 / P0` | 1440×900 | 05 | 发送中、失败 banner + 重试 |
| MSG-06 | `MSG-06 消息 - 只读/无会话/加载错误 / P0` | 1440×900 | 05 | 只读条、空会话、ErrorState |
| CHAT-01 | `CHAT-01 会话弹窗 - 阅读模式 / P0` | 1440×900 | 05 | 定位消息 anchor + 阅读底栏 |
| CHAT-02 | `CHAT-02 会话弹窗 - 回复模式 / P0` | 1440×900 | 05 | 绑定条/点名行/引用条/文本域 |
| CHAT-03 | `CHAT-03 会话弹窗 - 引用@与发送失败 / P0` | 1440×900 | 05 | 引用切换、@ 选中、错误条 |
| CHAT-04 | `CHAT-04 会话弹窗 - 绑定问题答复成功 / P0` | 1440×900 | 05 | 成功条 + 新消息追加 |
| CHAT-05 | `CHAT-05 会话弹窗 - 只读/受限 / P0` | 1440×900 | 05 | 不可写禁用、无权受限块 |
| DIR-01 | `DIR-01 通讯录 - 人员列表 / P0` | 1440×1000 长页 | 06 Directory | 部门 + 人员表格 |
| DIR-02 | `DIR-02 通讯录 - 群聊列表 / P0` | 1440×900 | 06 | 群聊 tab |
| DIR-03 | `DIR-03 资料卡 / P0` | 1440×900 | 06 | 资料弹窗 + 共同群聊 |
| DIR-04 | `DIR-04 通讯录 - 搜索无结果/停用/加载错误 / P0` | 1440×900 | 06 | 空态、停用行、ErrorState |
| AG-01 | `AG-01 Agent 弹窗 - 空态（全局入口）/ P0` | 1440×900 | 07 Agent | 空态说明 + 输入区 |
| AG-02 | `AG-02 Agent 弹窗 - 多轮对话与证据引用 / P0` | 1440×900 | 07 | 多轮 + 来源 chips + 折叠过程 |
| AG-03 | `AG-03 Agent 弹窗 - 流式生成中 / P0` | 1440×900 | 07 | 光标 + 展开时间线 + 停止 |
| AG-04 | `AG-04 Agent 弹窗 - 只读 Tool 与执行过程 / P0` | 1440×900 | 07 | analyze_event 参数/结果摘要 |
| AG-05 | `AG-05 Agent 弹窗 - 写入确认卡片（等待确认）/ P0` | 1440×900 | 07 | create_task 审批卡片等待态 |
| AG-06 | `AG-06 Agent 弹窗 - 已确认执行中/成功 / P0` | 1440×900 | 07 | loading 与成功态两列或同画板两态 |
| AG-07 | `AG-07 Agent 弹窗 - 已取消/已超时 / P0` | 1440×900 | 07 | 取消态 + 超时态 |
| AG-08 | `AG-08 Agent 弹窗 - 失败/停止/重试 / P0` | 1440×900 | 07 | 失败卡片 + 已停止 + 重新生成 |
| AG-09 | `AG-09 Agent 弹窗 - 历史会话 / P0` | 1440×900 | 07 | 历史栏展开 + 删除确认 |
| AG-10 | `AG-10 Agent 弹窗 - @this 事件分析（工作台入口）/ P0` | 1440×900 | 07 | `@this` chip + 预填文本（不自动发送） |
| AG-11 | `AG-11 Agent 弹窗 - 消息 AI 总结（消息入口）/ P0` | 1440×900 | 07 | 会话 chip + 预填文本 |
| AG-12 | `AG-12 Agent 弹窗 - 异常与权限拒绝 / P0` | 1440×900 | 07 | 上下文越权、Tool 失败、SSE 中断 |
| ADM-01 | `ADM-01 用户与权限 - 列表 / P0` | 1440×900 | 08 Admin | 统计卡 + 表格 + 搜索 |
| ADM-02 | `ADM-02 用户与权限 - 停用确认 / P0` | 1440×900 | 08 | 确认弹窗 + Loading |
| ADM-03 | `ADM-03 用户与权限 - 修改角色 / P0` | 1440×900 | 08 | 角色单选 + 保护提示 |
| ADM-04 | `ADM-04 Skill 管理 - 列表 / P0` | 1440×1000 长页 | 08 | 卡片列表 + 脚注 |
| ADM-05 | `ADM-05 Skill 管理 - 新建与编辑 / P0` | 1440×900 | 08 | 表单弹窗 + Tool 白名单 + 校验 |
| ADM-06 | `ADM-06 Skill 管理 - 停用确认与空态 / P0` | 1440×900 | 08 | 确认弹窗 + 空态 |
| ADM-07 | `ADM-07 模型配置 - 已配置 / P0` | 1440×1000 长页 | 08 | 两张卡片 + 页脚操作条（已配置脱敏态） |
| ADM-08 | `ADM-08 模型配置 - 未配置与校验错误 / P0` | 1440×900 | 08 | 未配置提示 + 字段错误 |
| ADM-09 | `ADM-09 模型配置 - 连通性测试 / P0` | 1440×900 | 08 | 测试中 / 成功 / 失败三态 |
| ADM-10 | `ADM-10 审计日志 - 列表与筛选 / P0` | 1440×1000 长页 | 08 | 筛选卡 + 7 列表格 + 分页 |
| ADM-11 | `ADM-11 审计日志 - 空态/加载/错误 / P0` | 1440×900 | 08 | 无记录、筛选空、骨架、错误 |
| ADM-12 | `ADM-12 管理员隔离提示（外壳）/ P0` | 1440×900 | 08 | 后台外壳与 4 tab 规范 |
| P1-01 | `P1-01 工作回顾 - 占位 / P1` | 1440×900 | 09 P1 Placeholder | 占位卡 + IA 说明 |
| P1-02 | `P1-02 数据看板 - 占位 / P1` | 1440×900 | 09 | 占位卡 + IA 说明 |
| P1-03 | `P1-03 Agent 增强 - 预留 / P1` | 1440×900 | 99 Archive / P1 | 仅说明 P1 预留位置，不进 P0 |

**断点示例画板（补充，放在各所属页面末尾或 `10 Flows` 的「适配」区）**

| 画板名 | 尺寸 | 要点 |
|---|---|---|
| `WB-01 工作台列表@1024 / 适配` | 1024×768 | 侧栏保持 212，分类侧栏 224 保持，行 meta 收窄 |
| `WB-05 事件详情@1024 / 适配` | 1024×1000 | 两列字段转单列，四分区顺序不变 |
| `WB-05 事件详情@768 / 适配` | 768×1100 | 图标侧栏 72，分类条转顶部横向 chips，Agent 按钮全宽 |
| `MSG-01 消息@1024 / 适配` | 1024×768 | 列表 240 + 会话区，头部按钮图标+短文案 |
| `MSG-01 消息@768 列表 / 适配`、`MSG-01 消息@768 会话 / 适配` | 768×900 | 单视图切换 + 返回按钮 |
| `DIR-01 通讯录@1024 / 适配` | 1024×900 | 隐藏直属主管列（4 列） |
| `AG-05 Agent 写入确认@1024 / 适配` | 1024×768 | 弹窗 860 适配为视口内；历史栏浮层 |
| `AG-05 Agent 写入确认@768 / 适配` | 768×900 | 全屏弹窗；审批卡片按钮换行 |
| `ADM-07 模型配置@1024 / 适配` | 1024×900 | 表单 4 列→2 列；侧栏 tab 转顶部 |
| `SHELL-01 图标侧栏@768 / 适配` | 768×900 | 72px 图标栏 + tooltip 说明 |
| `AUTH-01 登录@1024 / 适配`、`AUTH-01 登录@768 / 适配` | 1024×768 / 768×900 | 品牌区收窄 → 顶部品牌条 |

### 7.3 组件库与命名

| 项 | 规范 |
|---|---|
| 组件集命名 | `Button`、`Input`、`Tag`、`EvidenceRef`、`ApprovalCard`、`TraceTimeline`、`AgentModal` 等（英文 PascalCase，与 §5 一致） |
| Variant 属性 | `Style`、`Size`、`State`、`Tone`、`Type`、`Mode` 等用 Figma Variant 属性；布尔用 Boolean property（`Icon`、`Dismissible`、`Required`）；文本用 Text property（`Label`、`Title`、`Body`、`Count`）；不允许用覆盖改颜色/字号 |
| 实例命名 | 画板内实例重命名为语义名（如 `Btn/SendReply`、`Card/ReplyCompose`、`Approval/CreateTask`），便于开发对照 |
| Variables | 集合 `Astra/Color`（含 Light 模式单值）、`Astra/Space`、`Astra/Radius`、`Astra/Size`、`Astra/Layout`；命名与 token 路径一致（`color/bg/page`、`space/16`、`size/modal/agent`）。圆角/阴影等 Figma 不支持变量处用同名 Effect Style / Number Variable |
| Text Styles | `Type/Page Title`、`Type/Detail Title`、`Type/Body`…（§2.3.2）；行高用 % 或 px 固定为 token 值 |
| Effect Styles | `Shadow/XS`、`Shadow/SM`、`Shadow/Pop`、`Shadow/Modal`、`Shadow/Agent`、`Shadow/Toast`、`Shadow/Button Primary`、`Shadow/Button Danger`、`Shadow/Rail Active`、`Shadow/Composer` |
| 组件说明（Description） | 写用途、变体选择规则、交互状态、对应 token、假设编号（`【假设 A-xx】`） |

### 7.4 原型连接（Prototype）规则

| 项 | 规则 |
|---|---|
| Start frames | 每个流程在 `10 Flows` 标注 Start：`AUTH-01`（主入口）；其余流程从对应模块基准画板开始（`WB-01`、`WB-05`、`MSG-01`、`AG-01`、`ADM-01`、`DIR-01`） |
| 触发 | 点击热区对应真实控件（按钮、行、链接、chip、编号）；悬停态用 Interactive Components（Hover）；输入类不做真实键入（用「填充后状态」画板跳转或变量切换）；弹窗打开/关闭用 On click |
| 动作 | 跳转：Navigate to（页面级）；弹窗：Open overlay（居中、带遮罩 `rgba(15,23,42,.42)`、关闭时 Return to prior focus 用「Close overlay」）；Agent 弹窗：Open overlay + 遮罩点击不关闭（Figma 中关闭遮罩点击选项）；来源弹层叠在 Agent 上时 `Swap overlay` 或第二层 overlay（Figma 支持嵌套 overlay），标注 z 105 |
| 动效 | 页面切换：Instant 或 Smart Animate 150ms；弹窗/浮层进入：Smart Animate 180ms `ease-out`（位移 8px + 淡入）；Toast：After delay 2800ms 消失；加载：300–500ms 延迟展示；不制作复杂循环动画 |
| 返回 | 画板左上返回链接 → 对应列表画板；`WB-05` 返回 → `WB-01`（保留状态说明写在画板注释）；`CHAT-*` 关闭 → 回 `WB-10` 或 `AG-02`（嵌套返回路径） |
| 滚动 | 长页（WB-05 等）开启 Vertical scrolling；消息页/Agent 对话区/弹窗 body 用内部 Overflow scrolling（Figma 中给滚动区域设置固定高度 + 内容超出）；详情页 sticky 顶栏可选 |
| 流程入口索引 | `10 Flows` 每个流程卡片放 1 个可点击缩略入口（Open overlay 到该流程 Start frame），方便评审时按 F-01~F-10 走查 |
| 原型不覆盖的交互 | 真实 SSE 流式、文件/剪贴板、键盘 Enter/Ctrl+Enter/Esc/↑↓、接口校验与权限拒绝——在画板注释与 §4/§8 文案中说明，由前端按规格实现 |
| 命名标记 | Overlay 设置名称 `OV/PersonalTodo`、`OV/SourceMessage`、`OV/ChatModal`、`OV/Agent`、`OV/Confirm`，便于开发对照 |

### 7.5 自动布局、约束与网格

- 采用 **4px 基础网格、8px 主节奏**（间距一律取 `space.*` token；奇数像素仅 6/10/14/18/22 作为局部微调并已列入 token）。
- 所有容器使用 Auto Layout（Fill container / Hug contents），文本层用 Text Style 而非手调字号；长文本开启自动高度 + 最大行数（Truncation 用 max lines，列表摘要 2 行，标题 1–2 行）。
- 页面级栅格：1440 画板采用 12 列（margin 0，因为主区为满屏布局；模块内部按 token 内距），组件内不依赖栅格，以 Auto Layout 间距为准。
- 约束：侧栏固定宽（212/224/236/212），主区 Fill；弹窗使用 Center + 固定宽 + 最大高；表格列按 §4.9 建议宽度设置 Min/Max width；图标固定尺寸，不随文字拉伸。
- 图标与头像：全部矢量/文本；头像不使用图片素材，按首字 + 8 色板呈现（Figma 中用 Component Property 或文本 + 颜色变体演示）。

### 7.6 设计假设标注与评审

- 画板上凡涉及待确认口径处，在画板右侧放浅黄注释框，标题 `【假设 A-xx】` + 一句取值说明 + 指向 §9；注释框不导出给开发界面文案。
- 删除项（如工作台时点/范围、AI 独立页、会签、身份切换）只在 `99 Archive / P1` 用灰度标注 `【已删除】` 留档，不在 P0 画板出现任何「已删除」的灰色占位。
- 每个 P0 画板在 Description 写：对应 FR/BR 编号、达到的状态清单（对照 §4 状态表）、假设编号。
- 评审流程：Cover 导读 → Foundations 核对 token → 按 §6 流程走查原型 → 逐画板核对 §4 状态 → 确认 §9 假设清单 → 评审通过后冻结 `v1.0-final` 并发布组件库。

### 7.7 图标与资产

| 资产 | 来源/处理 | 交付格式 |
|---|---|---|
| 线性图标 | 原型 `IC` 内联 SVG 直接迁移（24 网格 / stroke 1.7 / round）；新增图标按 §2.6 列表补绘（可参考 Lucide ISC） | Figma `Icon/*` 组件集；开发侧导出 SVG sprite 或 Vue Icon 组件；`currentColor` 着色 |
| 品牌 Logo | 新增：28/40px 圆角方块（渐变 `#1B63E0 → #0E9AA7`）+ 白色 `ai` 星形；字标「Astra」文字样式 | SVG（单色/渐变两版）；登录页用 40px 版 |
| AI 徽标 | 渐变圆角方块 + 白色 `ai` 星形（30/48/28 尺寸，对应头部/空态/回答卡） | Figma 组件 `Brand/AIOrb`；不再使用原型 `assistant.svg` 的卡通机器人插画（P0 统一用抽象星形徽标） |
| 头像 | 首字 + 8 色板（按 id 哈希，不手工挑选）；群头像圆角方形 | 组件变体；无图片素材 |
| 插图/空态 | 仅用线性图标 + 纯色圆角容器（`empty-ic`），不引入外部插画 | 组件 |
| 字体 | 微软雅黑 / 苹方 / Segoe UI 系统字，不打包 Web Font | 文本样式 |
| 导出 | 所有图标 SVG（1x）；位图仅用于评审预览，不进入开发 | `02 Components` 页末「Assets」区 |

### 7.8 断点画板与适配交付

- 交付断点：**1440 基准**（全部画板）、**≥1024 适配**（至少覆盖每个 P0 模块 1 个代表画板，见 §7.2 补充列表；其余按 §2.4.6 规则表实现）、**768 窄屏降级**（关键 5 类：外壳/工作台详情/消息双视图/Agent 全屏/确认弹窗）。
- 开发适配依据优先级：§2.4.6 规则表 > 示例画板；任何规则表未覆盖的新页面，需按同一策略补充并在评审中确认。
- 触控降级（<1024）：可点控件最小 40px（small 按钮 36、chip 34）；表格行高保持；弹窗全宽或全屏（≤768）。

### 7.9 交付清单与验收对照

**交付前自检（Design DoD）**

| 项 | 通过标准 |
|---|---|
| 画板完整性 | §7.2 全部 P0 画板存在且命名规范；无「待定/草稿」遗留图层；状态与 §4 状态表一致 |
| Token 一致性 | 所有颜色/文字/阴影引用 Variables/Styles；无脱离 token 的裸值（评审抽查 10 处） |
| 文案 | 无 §8.3 禁用词（在 Figma 全文搜索「模拟/演示/本地规则/时点/工单/样例」结果为 0）；关键空/错/只读/审批文案与 §8.5 一致 |
| 角色与权限 | 管理员画板无工作台/消息/通讯录/Agent 入口；业务画板无系统管理；移动端/桌面端一致 |
| 状态覆盖 | 每页至少包含：默认、加载、空、错误、只读/禁用、无权限（如适用）六类中的适用项（§4 每页状态表逐项打勾） |
| 原型连线 | F-01~F-10 全部可从 Start frame 走通；弹窗返回路径正确；无死链 |
| 假设标注 | §9 的 10 条假设均在对应画板/组件说明中有引用 |
| A11y | 图标按钮有标签；弹窗焦点/关闭规则标注；流式区域 aria-live 标注；正文对比度符合 §2.2.9 |
| 资产 | SVG/图标导出命名与 `Icon/<name>` 一致；无位图依赖 |
| 评审结论 | 产品/设计/前端/后端四方评审记录与遗留项列表（进入 v1.1） |

**验收对照（与需求）**

| 验收维度 | 检查点 | 通过标准 |
|---|---|---|
| 工作台（UC-04） | 列表默认分类/计数/搜索/分页/详情六区/回复状态联动/个人待办/来源消息/Agent 按钮 | 能按 F-02/F-03/F-04 连线走通；无时点/范围/工单/内嵌助手/模拟文案 |
| 消息（UC-02/06） | 两栏、筛选、引用、@、会话信息、AI 总结入口、发送失败保留草稿 | 走通 F-10 / F-05；无 AI 解读/自动登记/已读模拟/AI 抽屉 |
| 会话弹窗（UC-04） | 阅读定位、回复、绑定问题、无会商/无正式答复开关 | 走通 F-03 分支；绑定条与成功态可见 |
| 通讯录（UC-03） | 部门/群聊/搜索/资料卡/发起单聊/停用禁用 | 走通 F-08 |
| Agent（UC-05/06/07） | 三种入口、`@this` chip、流式、时间线、审批卡片四态、证据引用、错误/重试/停止、历史 | 走通 F-04/F-05/F-06；`AG-01~12` 全覆盖；无个人记忆/个人 Skill 入口 |
| 系统管理（UC-08） | 4 tab、启停、角色修改与保护、Skill 表单与白名单、模型脱敏与连通性测试、审计筛选分页 | 走通 F-07 / F-09；无数据导入/超时/监控/检索参数/全局 Prompt |
| 角色边界 | 管理员/业务导航与 403、禁用按钮 | 对照 §3.5 矩阵逐项核对 |
| 视觉口径 | 双栏迁移按对应图号核对版面和信息层级；手机端仅降级可用 | 对照静态稿和正式页面截图，色值与间距按 token，预览缩放不作为响应式实现 |

### 7.10 开发对接映射（建议命名，不强制代码结构）

| Figma 组件 | 建议前端组件 | 主要 token | 备注 |
|---|---|---|---|
| `Button` | `AButton` / `BaseButton` | `color.brand.*`、`size.button.*`、`radius.semantic.button` | loading 内置 |
| `Tag` / `RoleTag` | `StatusTag` / `RoleTag` | `tone` 表、`color.roleTag.*` | 状态字典集中维护 |
| `EvidenceRef` | `EvidenceRef` | `color.bg.cite`、`color.border.cite` | 点击统一 emit `open-source(mid)` |
| `Modal` | `BaseModal` | `size.modal.*`、`shadow.modal`、`zIndex.modal` | 焦点陷阱、Esc、滚动锁 |
| `TraceTimeline` | `TraceTimeline` | `color.ai.*`、`space.12` | 输入为归一化 trace 事件 |
| `ApprovalCard` | `ApprovalCard` | `color.status.warn/ok/danger` | 状态由服务端审批结果驱动 |
| `AgentModal` | `AgentModal` + `useAgentSession`（SSE） | `size.modal.agent`、`zIndex.agent` | SSE 事件映射 §4.8.7 |
| `ChatModal` | `ChatModal` | `size.modal.lg` | read/reply 双模式 |
| `SourceMessageModal` | `SourceMessageModal` | `size.modal.source` | 可嵌套在 Agent 上 |
| `Pagination` | `BasePagination` | `size.pagination.button`、`dataLimits.*` | 每页条数由页面传入 |
| `Token` | CSS Variables（`--astra-*`）或 UnoCSS/Tailwind theme | `docs/design-tokens.json` | 由 token 文件生成，禁止两套手写值 |

---

## 8. 文案规范

### 8.1 语气与人称

- **语气**：简洁、中性、专业、可执行；陈述事实与下一步，不用感叹号、不卖萌、不夸张、不制造焦虑。
- **人称**：称呼当前用户为「你」；产品自称「Astra」；AI 统一称「AI 助手」（不叫「云网办公」「机器人」「小助手」「Copilot」）；系统管理员称「系统管理员」。
- **按钮**：动词或动宾，2–6 字（「登录」「发送」「发送回复」「确认执行」「保存配置」「新建 Skill」）；一个动作只用一个名字（如统一「发送回复」，不混用「确认回复/提交回复」）；按钮文字末尾不加标点。
- **提示句**：错误/说明用完整句并以「。」结尾；字段级短标签（「请输入密码」）可省略句号；不使用「哦/啦/哈」等语气词。
- **诚实**：不承诺未确认的能力（如「AI 会自动帮你发送」）；不写「已完成」除非服务端已确认；不展示未经证实的数据。
- **技术词**：仅保留必要的 Tool 名（等宽）、`Skill`、`API Key`、`OpenAI`、`ID`；界面不出现内部实现术语（Harness、ToolCall、AgentRun、SSE、traceId 写作「请求 ID」或「请求 ID」）。

### 8.2 术语统一

| 概念 | 统一用词 | 不要使用 |
|---|---|---|
| 工作台协同对象 | 事件（带编号如 YS-1102）/ 问题（编号 Q-101） | 事项、条目、线索、工单 |
| 问题状态「已回复待确认」 | 已回复 · 待确认 | 已答复、待确认回复、已回复待确认（无间隔号） |
| 事件下的待办事项 | 任务（编号 TASK-031） | 待办、工单 |
| 我为任务添加的个人记录 | 个人待办 | 待办、我的待办、备忘 |
| 聊天容器 | 会话（群聊 / 单聊） | 群、房间、聊天室、私聊（单聊的同义词，正文也可用「单聊」） |
| 会话成员身份 | 账号 / 当前账号 | 身份、演示身份、角色账号（「角色」仅指四类角色） |
| 对话中的消息 | 消息（编号 MA000803） | 原文（除链接「查看原话」外）、聊天记录（可用作集合名词） |
| 引用消息 | 引用 | 回复引用（作为功能名时用「引用」） |
| 对问题的回复 | 答复 / 已回复 · 待确认 | 正式答复、仅发消息、非正式答复 |
| 事件来源消息 | 消息证据 / 来源消息 | 原文引用、佐证材料 |
| AI 能力 | AI 助手 / AI 总结 / 用 AI 助手分析 | 云网办公、AI 助手页、智能助手、Agent（界面文案不出现英文 Agent） |
| 一次回答的过程 | 执行过程 | 处理过程、推理过程、思考过程、思维链、Trace |
| 写入前确认 | 确认执行 / 取消 / 等待你确认 | 审批、审核、批准（界面文案不用「审批」；文档内部组件名可用 ApprovalCard） |
| AI 预设配置 | Skill / Skill 管理 | 技能（可括注）、Prompt 模板（界面字段名用「系统提示词模板」） |
| 模型服务配置 | 模型配置 / 模型服务 / 接口地址 / API Key | 大模型参数页、Prompt 配置、检索参数 |
| 管理员 | 系统管理员 | 超管、管理员（在权限说明中可简称「管理员」，唯一指系统管理员） |
| 状态未知/空 | `—` | 无、暂无、N/A（空态说明句除外） |

### 8.3 禁用词与替换（去演示化）

| 禁用词/说法 | 原因 | 替换/处理 |
|---|---|---|
| 模拟、演示、演示环境、演示数据、演示身份 | 正式版无演示壳 | 删除；必要时改为真实状态描述 |
| 本地规则、规则演示、本地保存、C 未接入、未接入 | 旧规则引擎实现细节 | 「AI 助手」/删除 |
| 时点、截止时点、快照、时间点回放、时点范围 | 已确认不纳入 P0 | 删除相关控件与文案；只保留真实时间（证据时间/更新时间） |
| 工单、我的工单、工单草稿、办结、改派 | 不建工单模型 | 「任务」/「问题」；删除相关入口 |
| 并发事项演示、范围摘要、预设问句、口径提示 | 原型演示项 | 删除 |
| 身份切换、切换演示身份、切换为 | 改为真实登录/退出 | 「退出登录」 |
| 会商、会商群、另群会商、会商回原群、临时讨论组 | 已确认取消 | 「回复到已有会话」；删除相关按钮与提示 |
| 正式答复、仅发消息、非正式答复、提问人可达性 | 已确认取消开关 | 关联问题后统一提示「发送后问题状态变为已回复 · 待确认」；未关联时「普通消息：不会改变任何问题状态」 |
| 已送达（模拟）、对方已读、已读回执 | 非目标 | 不显示任何送达/已读标记 |
| 已撤回、撤回、模拟到期、授权时间窗、跨部门查阅申请 | 非目标或 N/X | 删除；无权时显示「无权查看」空态 |
| 失败注入、注入一次工具失败、清除注入 | 演示 | 删除；真实错误由错误态展示 |
| 检索参数、topK、向量权重、全文权重、话题间隔、系统 Prompt | 已确认不做 | 仅保留模型配置 6 个字段；提示词在 Skill 模板 |
| 试跑、测试运行（Skill）、审核通过、待审核、分享范围、触发意图、版本 vX | Skill 审核流/个人 Skill 为 P1/N | 删除；Skill 仅管理员维护 + 启停 |
| 个人记忆、个人偏好、新建个人 Skill | P1 | P0 不出现入口 |
| 待审、待审核角标 | 无审核流 | 删除角标 |
| 自动登记问题、系统已自动登记 | 已确认不做 | 删除提示条；问题仅由 AI 助手写入确认后创建 |
| 锁定字段、重新提取、手动改过 | 原型个人待办细节 | 个人待办仅事项 + 期限 |
| 员工/管理员身份模拟试跑 | 非目标 | 删除 |
| 管理端运行监控、数据导入向导、超时扫描、定时提醒 | 不纳入 P0 | 删除 tab 与入口 |

**验收检查**：在 Figma 与前端文案资源中全文检索以上禁用词，命中数必须为 0（文档说明、代码注释与 `99 Archive` 除外）。

### 8.4 格式规范

| 项 | 规范 |
|---|---|
| 标点 | 中文全角标点（，。；：？！）；英文缩写/编号/URL 使用半角；引用界面中的名称用直角引号「」；文档正文可用“”或「」 |
| 省略 | 截断用「…」（单字符）；按钮/菜单不用省略号，除非打开新弹层（如「更多…」不采用，直接用「会话信息」） |
| 时间 | 消息流/会话列表：同日 `HH:mm`，跨日 `MM-DD HH:mm`；工作台证据时间 `MM-DD HH:mm`；详情/弹窗/后台 meta `YYYY-MM-DD HH:mm`；审计 `YYYY-MM-DD HH:mm:ss`；日期输入 `YYYY-MM-DD`；24 小时制；由服务端时间统一格式化（BR-11） |
| 数字 | 计数用阿拉伯数字；千分位用于 ≥10000 的统计数（如 10,122）；百分比 0–100%；耗时 `6.4s` 或 `{N} ms`；`tabular-nums` 对齐 |
| 编号 | 保持原样大写与连字符：`YS-1102`、`Q-101`、`TASK-031`、`MA000803`、`SK-1`、`U011`、`SA01`；等宽字体展示；编号前后不加「#」 |
| 长度 | Toast ≤ 30 字；空态说明 ≤ 60 字；错误标题 ≤ 12 字 + 说明 ≤ 40 字；按钮 ≤ 6 字；弹窗标题 ≤ 16 字；标签 ≤ 8 字 |
| 字段标签 | 名词短语，如「关联问题」「回复到」「接口地址 base_url」「最大输出 tokens」；必填加 `*` 并在提示中说明（不写「(必填)」冗余） |
| 时间/状态标签 | 状态用 `statusMap` 的中文标签（如「已回复 · 待确认」带空格与间隔号） |

### 8.5 关键文案表

**空态**

| 场景 | 标题 | 说明 / 动作 |
|---|---|---|
| 工作台 · 与我相关空 | 「与我相关」暂无事件 | 当有人向你提问、你负责的任务有更新，或你参与的事件有进展时，会出现在这里。 |
| 工作台 · 其他可见空 | 暂无其他可见事件 | 切换「全部」查看你有权查看的所有事件。 |
| 工作台 · 全部空 | 暂无可查看的事件 | 当你有权查看的会话产生进展并被关联到事件后，会出现在这里。 |
| 工作台 · 搜索无结果 | 没有匹配「{关键词}」的结果 | 试试事件编号、问题文本或消息编号，或清空搜索词。 · [清空搜索] |
| 消息 · 无会话 | 还没有可访问的会话 | 当你加入群聊或收到单聊后，会话会显示在这里。 |
| 消息 · 搜索无结果 | 没有匹配的会话 | [清空搜索] |
| 消息 · 筛选无结果 | 暂无 @ 你的会话 / 暂无群聊会话 / 暂无单聊会话 | — |
| 消息 · 会话无消息 | 还没有消息，发第一条消息开始会话吧。 | — |
| 会话信息 · 无相关事项 | 该会话暂无关联的问题 | — |
| 事件详情 · 无进展 / 无证据 | 暂无进展记录 / 暂无消息证据 | — |
| 事件详情 · 无问题 | 暂无问题记录 | 如需新增问题，可在事件详情点击「用 AI 助手分析」，由 AI 助手协助起草并在你确认后创建。 |
| 事件详情 · 无任务 | 暂无任务 | 可在对话中让 AI 助手创建任务（写入前需你确认）。 |
| 事件详情 · 只看我的任务无结果 | 没有分配给你的任务 | [查看全部任务] |
| 事件详情 · 事件不可见 | 无法查看该事件 | 该事件不存在，或你当前无权查看。 · [返回工作台] |
| 通讯录 · 人员无结果 | 没有匹配的成员 | 换个关键词，或选择其他部门。 · [清空搜索] |
| 通讯录 · 群聊无结果 | 没有匹配的群聊 | 清空搜索关键词后重试。 · [清空搜索] |
| 通讯录 · 部门为空 | 该部门暂无成员 | — |
| 审计 · 无记录 | 暂无审计记录 | 系统产生关键操作后，会自动记录在这里。 |
| 审计 · 筛选无结果 | 没有符合条件的审计记录 | 调整时间范围或筛选条件后重试。 · [重置筛选] |
| 用户与权限 · 搜索无结果 | 没有匹配「{关键词}」的账号 | [清空搜索] |
| Skill · 空 | 还没有 Skill | 新建一个 Skill，指定提示词模板与可用 Tool，业务用户即可在 AI 助手中使用。 · [新建 Skill] |
| Agent · 空态 | 有什么可以帮你？ | 我会基于你有权限查看的事件与消息作答，并展示用到的工具与来源。 + 三条使用方式（§4.8.4） |
| Agent · 历史空 | 还没有对话记录 | — |
| Agent · 历史搜索无匹配 | 没有匹配的对话 | — |
| Agent · 来源消息不可见 | 无法查看该消息 | 你当前无权查看该消息，或消息已不存在。 · [关闭] |

**错误**

| 场景 | 文案 |
|---|---|
| 登录 · 字段为空 | 请输入账号 / 请输入密码 |
| 登录 · 凭据错误 | 账号或密码错误，请重试。 |
| 登录 · 停用账号（凭据正确时） | 账号已停用，请联系系统管理员。 |
| 登录 · 过期/被踢 | 登录已过期，请重新登录。 / 账号已停用，请联系系统管理员。 |
| 登录 · 网络/服务异常 | 登录失败，请稍后重试。 |
| 通用 · 列表加载失败 | 加载失败 · 原因（如：网络异常，请稍后重试。） · [重试] |
| 会话 · 无权/不存在 | 无法查看该会话 · 该会话不存在，或你不是会话成员。 · [返回消息首页] |
| 会话弹窗 · 受限 | 无权查看该会话 · 你已不是该会话成员，或会话不存在；原消息内容不会显示。 |
| 消息页 · 发送失败 | 发送失败，内容已保留，请重试（可附原因） · [重试] |
| 消息页 · 空发送 | 请输入消息内容 |
| 消息页 · 引用原文不可见 | 原消息当前不可查看 |
| 会话弹窗 · 空发送 | 请输入回复内容 |
| 会话弹窗 / 回复区 · 发送失败 | 未能发送：{原因}（如：你无权在该会话发送消息 / 引用的证据不属于目标会话 / 网络异常，请稍后重试） · [重试] |
| 回复区 · 引用被清理 | 已移除 {N} 条不属于「{新会话}」的引用证据 |
| 回复区 · 超长 | 内容过长，请精简到 2000 字以内 |
| 个人待办 · 校验 | 请填写待办事项 / 事项不能超过 80 字 |
| 个人待办 · 权限拒绝 | 仅可为负责人是本人且未完成的任务添加个人待办 |
| Agent · 模型不可用 | 模型服务暂时不可用，请稍后重试。 |
| Agent · 模型鉴权失败 | 模型服务鉴权失败，请联系系统管理员。 |
| Agent · 超时 | 本次回答超时，未完成全部步骤。 |
| Agent · 连接中断 | 连接已中断，回答可能不完整。 |
| Agent · 上下文越权/不存在 | 无权访问该事件或会话，或内容不存在。 |
| Agent · 写入失败 | 执行失败：{可读原因} · 未写入任何数据，可重新向 AI 助手发起请求。 |
| Agent · 已有运行中 | 上一条回答仍在进行中，请稍候 |
| Agent · 输入超长 | 内容过长，请精简到 500 字以内 |
| Agent · 空发送 | 先写下要问的内容 |
| 模型配置 · 字段校验 | 接口地址需以 http:// 或 https:// 开头 / 请输入模型名称 / 请输入 API Key / 采样温度需在 0 ~ 2 之间 / 最大输出 tokens 需为 1 ~ 32768 的整数 / 请求超时需在 1 ~ 600 秒之间 |
| 模型配置 · 测试失败 | 连接失败：{可读原因} · 请检查接口地址、模型名称与 API Key 后重试。 |
| 模型配置 · 保存失败 | 保存失败：{可读原因} |
| 审计 · 日期非法 | 结束日期不能早于开始日期 |
| 审计 · 加载失败 | 审计日志加载失败 · [重试] |
| 角色修改 · 保护 | 至少保留一个系统管理员账号，无法移除最后一个系统管理员。 |
| 角色修改 · 本人 | 你正在修改当前登录账号的角色，保存后将按新角色重新登录。 |

**只读 / 禁用 / 权限说明**

| 场景 | 文案 |
|---|---|
| 消息页 · 只读会话 | 当前为只读状态，不能在该会话发送消息。 |
| 会话弹窗 · 只读底栏 | 当前为只读状态，不能在该会话发送消息。 |
| 事件详情 · 无可写会话 | 你当前没有可发送消息的会话，仅可查看此事件。 |
| 关联问题提示 | 将关联问题 Q-101；发送后问题状态变为「已回复 · 待确认」。 |
| 普通消息提示 | 普通消息：不会改变任何问题状态。 |
| 会话弹窗 · 绑定问题条 | 这是问题 Q-101 的答复：发出后问题将标记为「已回复 · 待确认」。 |
| 会话弹窗 · 未绑定条 | 此会话未绑定问题：发送普通消息不会改变任何问题状态。 |
| 通讯录 · 停用账号 | 账号已停用，无法发起会话 |
| 用户与权限 · 内置管理员 | 内置账号 · 不可停用 |
| 用户与权限 · 当前登录管理员 | 不能停用当前登录账号 |
| 用户与权限 · 表格脚注 | 停用后该账号不能登录、不能发送消息；系统管理员账号不参与业务会话与工作台。共 {N} 个账号。 |
| 审计 · 脚注 | 审计记录只追加、不可修改或删除；业务内容仅保存编号与脱敏摘要，不保存完整消息正文、API Key 或提示词原文。 |
| 管理员隔离提示 | 管理员仅查看平台配置与脱敏审计信息，不读取业务消息正文，不能代发消息，也不进入工作台与业务会话。 |
| 403 页面 | 无权访问该页面 · 当前账号（{角色}）无权访问此页面。 · 原因 + 主按钮 |
| 404 页面 | 页面不存在 · 链接可能已失效，或地址有误。 |

**确认 / 审批 / 状态**

| 场景 | 文案 |
|---|---|
| 停用账号确认 | 标题「停用账号「{姓名}」？」· 正文「停用后该账号将立即无法登录和发送消息，历史记录仍按权限保留。此操作会记入审计日志。」· [取消] [确认停用] |
| 停用 Skill 确认 | 标题「停用 Skill「{名称}」？」· 正文「停用后，AI 助手将不再调用此 Skill，直到重新启用。」· [取消] [确认停用] |
| 删除会话确认 | 「删除会话「{标题}」？删除后不可恢复。」· [取消] [删除] |
| Agent 确认卡片 · 等待 | 标题「需要你确认后执行」；标签「写入操作」；工具「`create_task` · 创建任务」；说明「确认后才会写入并记录审计；取消不会产生任何数据。」；按钮 [取消] [确认执行] |
| Agent 确认卡片 · 确认中 | 按钮「已确认，正在执行…」；取消按钮禁用 |
| Agent 确认卡片 · 成功 | 「已确认 · 已创建任务」/「已确认 · 已创建问题」+「已创建 `TASK-031`」+ [在工作台查看] |
| Agent 确认卡片 · 失败 | 「执行失败」+ 原因 + 「未写入任何数据，可重新向 AI 助手发起请求。」 |
| Agent 确认卡片 · 取消 | 「已取消 · 未写入任何数据」 |
| Agent 确认卡片 · 超时 | 「确认已超时 · 未执行任何操作」 |
| Agent 回答状态标签 | 生成中 / 等待你确认 / 已完成 / 未完成 / 已停止 / 已超时 |
| 执行过程摘要 | 执行过程 · {N} 步 · {M} 次工具调用 · {耗时} |
| 执行过程步骤 | 已接收问题 / 调用工具 `analyze_event`（事件分析）/ 工具返回 / 需要你确认：`create_task`（创建任务）/ 正在执行 `create_task` / 已创建任务 `TASK-031` / 已取消执行 / 已停止生成 / 已完成 |

**Toast（成功/轻提示）**

| 动作 | 文案 |
|---|---|
| 退出登录 | 已退出登录（登录页信息条可替代 Toast） |
| 发送消息 | 已发送（或「已发送到「{会话}」」用于会话弹窗） |
| 工作台回复成功 | 已回复，问题 Q-101 已更新为「已回复 · 待确认」；无关联问题时「回复已发送至「{会话}」」 |
| 清空草稿 | 已清空草稿 |
| 保存/移除个人待办 | 已保存个人待办 / 已移除个人待办 |
| 打开单聊 | 已打开与 {姓名} 的会话 |
| 复制回答 | 已复制回答内容；失败「复制失败，请手动选择文本」 |
| 停止生成 | 已停止生成 |
| 复制请求 ID | 已复制请求 ID |
| 停用/启用账号 | 已停用 {姓名} / 已启用 {姓名} |
| 修改角色 | 已更新 {姓名} 的角色为 {新角色} |
| Skill 保存/启停 | 已创建 Skill / 已保存 Skill / 已启用 {名称} / 已停用 {名称} |
| 模型配置保存/恢复 | 模型配置已保存 / 已恢复上次保存的配置 / 已恢复默认配置（未配置时） |

### 8.6 AI 回答免责声明与执行过程口径

**固定文案（不得改写）**

| 位置 | 文案 |
|---|---|
| 回答卡底部免责声明 | 内容由 AI 生成，请结合原始消息核对；不会自动发送或修改数据。 |
| 输入区下方提示 | 回答基于你可查看的范围生成，仅供参考 |
| 历史/空态/入口说明 | AI 助手会基于你有权限查看的事件与消息作答，并展示用到的工具与来源。 |
| 信息缺口标签 | 信息缺口（后接具体缺项：当前可见范围内没有找到「{缺项}」） |

**执行过程口径**

1. 只展示四类信息：**步骤**（开始/状态摘要/结束）、**工具调用**（Tool 名 + 中文名 + 参数摘要）、**工具结果摘要**（数量/关键结论/编号）、**审批**（等待/确认/取消/超时/结果）与**错误**。
2. 状态摘要使用服务端给出的中性短语（「正在理解你的问题」「正在查阅事件数据」「正在整理依据」「正在生成回答」），**不展示模型私有推理过程、内心独白、系统提示词原文或完整 Tool JSON**。
3. 不伪造耗时/步骤；耗时来自服务端运行记录；折叠摘要中的「N 步 / M 次工具调用」由真实 trace 统计。
4. 工具调用显示格式：`调用工具 analyze_event（事件分析）`；写入确认：`需要你确认：create_task（创建任务）`；结果：`已创建任务 TASK-031`。
5. 回答缺少依据时，先给结论与已确认事实，再列「信息缺口」，再说明「需要补充什么」；不得编造消息编号、对象编号或结论。
6. 失败措辞不暴露内部堆栈/密钥/提示词，只说可读原因与下一步动作（重试/联系管理员/重新发起）。
7. 不在回答里模拟“已发送/已创建/已修改”——对象创建成功只在用户确认且服务端返回成功后展示编号与链接。

### 8.7 按钮与成功反馈对照（节选）

| 动作 | 按钮文案（主） | 处理中 | 成功反馈 | 失败反馈 |
|---|---|---|---|---|
| 登录 | 登录 | 登录中… | 跳转落地页 | 登录页 banner |
| 发送消息（消息页） | 发送 | 发送中… | Toast「已发送」+ 气泡上屏 + 会话置顶 | 输入区上方 banner + [重试]，草稿保留 |
| 发送（会话弹窗） | 发送 | 发送中… | Toast「消息已发送」/「已答复，问题 Q-101 已标记为「已回复 · 待确认」」+ 消息追加 | 错误条 + 草稿保留 |
| 发送回复（工作台） | 发送回复 | 发送中… | ok 提示条 + Toast + 问题状态更新 | danger 条 + [重试]，草稿保留 |
| 用 AI 助手分析 | 用 AI 助手分析 | — | 打开 Agent 弹窗并预填 `@this` | — |
| AI 总结 | AI 总结 | — | 打开 Agent 弹窗并带入会话上下文 | — |
| 确认执行（审批卡片） | 确认执行 | 已确认，正在执行… | 卡片成功态 + 对象编号 + [在工作台查看] | 卡片失败态（不产生半成品） |
| 加入个人待办 | 加入个人待办 → 保存 | 保存中… | Toast「已保存个人待办」 | 弹窗内错误，保留输入 |
| 新建 / 保存 Skill | 新建 Skill / 保存 | 保存中… | Toast「已创建 Skill」/「已保存 Skill」 | 字段错误 / 弹窗内错误 |
| 停用 / 启用账号 | 停用 / 启用 | 停用中… / 启用中… | Toast「已停用/已启用 {姓名}」 | 弹窗内错误 / Toast |
| 保存角色 | 保存角色 | 保存中… | Toast「已更新 {姓名} 的角色为 {新角色}」 | 弹窗内错误，保留选择 |
| 测试连通性 | 测试连通性 | 测试中… | 状态胶囊「连接正常 · {N} ms」+ 结果条 | 状态胶囊「连接失败」+ 结果条（原因与建议） |
| 保存配置（模型） | 保存配置 | 保存中… | Toast「模型配置已保存」+ meta 更新 | 字段错误 / 页脚上方错误条 |

---

## 9. 待评审设计假设与问题清单

> 以下 10 条按重要性排序；每条均已给出「最小一致方案」（已体现在 §4 画板与文案中）。评审确认后同步更新 `design-tokens.json` 与对应画板；若需变更，影响范围见列。

| 编号 | 主题 / 待确认问题 | 当前设计取值（最小一致方案） | 影响范围 | 备选或需确认点 |
|---|---|---|---|---|
| A-01 | **P1 入口可见性口径冲突**：权限矩阵写「工作回顾/数据看板仅业务管理人员 ✓」，但 FR-REVIEW-01 写「汇总当前用户…」 | 按权限矩阵执行：仅 `MANAGER` 在侧栏看到「工作回顾」「数据看板」，点击进入占位页；其他角色无入口且直达 403。P1 上线前 `MANAGER` 首页仍为工作台 | §3.1/3.4/3.5、§4.10、SHELL-02、P1-01/02 | 若希望所有业务用户可见「工作回顾」，需改矩阵与 FR-REVIEW 口径 |
| A-02 | **管理员是否开放通讯录**（领域模型 D-09 / 清单 DIR-09） | 管理员**无**通讯录入口；账号管理统一在「系统管理 · 用户与权限」；业务通讯录不展示系统管理员账号（避免出现无法单聊的账号与组织统计噪声） | §3.4、§3.5、§4.7、SHELL-03 | 如需管理员只读查看组织架构，增加「通讯录（只读）」只显示人员/部门，不显示发消息 |
| A-03 | **来源消息的展示载体**（工作台 FR-WB-08、Agent 证据引用） | 先打开轻量 `SourceMessageModal`（720px，前后各 6 条 + 加载更早 + 可见范围提示）；「打开会话」再进入 `ChatModal` 阅读/回复。Agent 内的证据引用以嵌套层（z 105）打开同一来源弹层，关闭回到 Agent 且保留状态。工作台点击来源编号不直接进入消息页 | §4.4.7、§4.6、§4.8.9、WB-10、CHAT-01 | 若希望直接弹 880px 会话弹窗，可去掉来源弹层（但 Agent 证据定位的轻量层仍需保留） |
| A-04 | **场景入口打开 Agent 的会话策略** | 全局「AI 助手」按钮恢复当前/最近会话（无历史则空态）；工作台「用 AI 助手分析」与消息「AI 总结」**总是新建会话**（若当前已是空的新会话则复用），只预填输入框与上下文 chip，**不自动发送**；请求由用户确认后发出 | §4.8.1、§4.4.8、§4.5、AG-10、AG-11、F-04/F-05 | 若希望点「AI 总结」即自动开始生成，可改为自动发送；需确认是否允许完全自动触发 |
| A-05 | **运行/待确认期间的弹窗行为与审批超时**（领域模型 D-06） | 活跃 Run（运行中/待确认）期间：输入区禁用、禁止切换/新建/删除会话；可关闭弹窗（服务端继续执行/由超时兜底），重新打开最近会话恢复展示；审批 TTL 建议 **10 分钟**，界面不显示倒计时，过期后卡片显示「确认已超时 · 未执行任何操作」；待确认时只能确认或取消，不提供“停止”代替 | §4.8.2、§4.8.6、§4.8.8、§4.8.11、AG-03~08 | 需技术方案确认 Run 时长/审批 TTL/断线重连策略；若希望关闭弹窗即取消运行，需调整服务端语义 |
| A-06 | **AI 总结的默认范围与参数呈现** | 消息页只显示上下文 chip「会话 · 会话名（群聊/单聊）」，不提供时间范围/条数/消息选择器；预填「总结当前会话的要点、进展与待办」；默认取多少（建议近 7 天或最近 60 条）由后端 `summarize_conversation` 默认值确定；用户在对话中追问「只看近 30 天」即可调整 | §4.5、§4.8.10、AG-11、FR-AGENT-05 | 需产品确认默认时间窗/条数；若要在输入区显示「最近 7 天」标签，则 chip 增补该文案 |
| A-07 | **Agent 空态与默认 Skill** | 空态只保留徽标 + 「有什么可以帮你？」+ 三条不可点击的「使用方式」说明 + 输入区；**不做**快捷任务卡/示例问题胶囊/换一批/Skill 选择器；默认 Skill 由后端按入口/配置选择，界面不展示选择控件（仅回答卡 meta 在有 Skill 名时显示） | §4.8.4、AG-01、FR-AGENT-01/05 | 是否需要在空态放 2–3 个通用示例提示（如「你能做什么？」）；是否需要显式展示当前 Skill 名称 |
| A-08 | **未读数与实时性** | 不做未读数/在线状态/输入中/已读回执；侧栏「消息」角标与筛选 chip 中 `@我` = 最近 30 条可见消息内被他人 @ 的会话数；打开会话后 `@我` 标记不消失（非未读）；消息更新依赖发送后回包、进入会话/切换会话、手动刷新，实时通道（WebSocket/轮询）由技术方案定（Q-02） | §3.7、§4.5、MSG-01/02、SHELL-01 | 若产品希望有未读数，需要后端补「已读位点」模型并改角标口径；`@我` 计数窗口（30 条）是否合适 |
| A-09 | **个人待办字段与期限形态** | 仅两字段：事项（必填，≤80 字，默认预填任务说明）+ 期限（`YYYY-MM-DD`，可选）；不持久化锁定字段/重新提取；仅任务负责人=本人且任务未完成时可建（每任务 1 条）；不改变任务状态；移除无需二次确认 | §4.4.6、WB-09、FR-WB-07 | 需确认期限是否必填、是否为日期选择器（而非自由文本）；是否需要「加入个人待办」后跳转/高亮 |
| A-10 | **管理员保护与登录失败提示口径** | 内置管理员账号（如 SA01）[停用] 不提供（显示「内置账号 · 不可停用」）；任何账号角色变更为非管理员时若会导致「启用的管理员数为 0」则内联阻断并禁用保存；当前登录管理员修改自己角色 → 警告并保存后强制重新登录；登录失败：凭据错误统一「账号或密码错误，请重试。」，仅当凭据正确但账号停用才提示「账号已停用，请联系系统管理员。」 | §4.1、§4.9.2、ADM-01~03、AUTH-03、FR-AUTH-01/05 | 需确认“最后一个管理员”的计数是否只算启用账号；停用提示是否接受（部分安全规范要求完全不区分）；修改本人角色后是否强制重新登录 |

**已内嵌的小假设（不单列评审，开发直接按此执行；如需调整请评审时一并提出）**

| 项 | 取值 | 出处 |
|---|---|---|
| 工作台每页条数 | 6（固定，无 page-size 选择器） | §4.3、`dataLimits.workbenchPageSize` |
| 消息首屏/每次加载条数 | 30 | §4.5、`dataLimits.messagePageSize` |
| 来源消息弹层上下文 | 前后各 6 条 + 每次「加载更早」12 条 | §4.4.7 |
| 用户表 / Skill 列表 / 审计每页 | 20 / 20 / 20（审计可选 50） | §4.9、`dataLimits.*` |
| Agent 输入长度 | ≤500 字，Enter 发送、Shift+Enter 换行 | §4.8.10 |
| 消息页/会话弹窗发送键 | Ctrl/⌘ + Enter；Enter 换行 | §4.5、§4.6 |
| 回复草稿长度与引用上限 | 草稿 ≤2000 字；单次引用证据最多 5 条（超出提示「最多引用 5 条证据」） | §4.4.3 |
| 个人待办事项长度 | ≤80 字 | §4.4.6 |
| Skill 字段长度 | 名称 2–20；说明 ≤100；提示词模板 ≤4000 | §4.9.3 |
| 工作台分类计数是否随搜索变化 | 随搜索词刷新（与原型一致） | §3.7、§4.3 |
| 独立问题（无事件）在工作台列表 | 与事件同列展示（编号 Q-xxx，按待处理标签排序） | §4.3 |
| 审计操作类型枚举 | 前端只做「枚举 → 中文标签」字典映射，具体枚举以接口为准 | §4.9.5 |
| 管理员修改本人角色 | 保存成功 → 清除登录态 → 跳转登录页并提示「角色已变更，请重新登录。」 | §4.9.2 |
| 复制回答 | 复制纯文本（含 `[1]` 编号与来源编号列表，不含 HTML） | §4.8.5 |
| 运行中关闭弹窗 | 允许；Run 由服务端继续执行/超时，重新打开会话恢复展示 | §4.8.6、A-05 |
| 会话弹窗发送成功后 | 停留在回复模式，清空文本/引用/点名并追加新消息 | §4.6 |

---

## 10. 覆盖检查表

### 10.1 P0 功能需求（FR）覆盖

> 覆盖口径：每条 FR 至少映射到 1 个设计章节与 1 个画板，并包含其交互与状态设计；P1 需求单列于 §10.4。

**AUTH（账号与认证）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-AUTH-01 登录 | §4.1 / AUTH-01、AUTH-02 | 账号+密码；字段校验；提交中；凭据错误统一文案不泄露账号是否存在；Enter 提交 |
| FR-AUTH-02 登录态 | §3.6、§4.1、§4.2 / AUTH-03、SHELL-04 | JWT 过期/失效 → 登录页 info 条；用户菜单退出；未登录重定向 |
| FR-AUTH-03 账号状态 | §4.1、§4.9.2 / AUTH-03、ADM-02 | 停用账号登录被拒（warn 条）；已登录请求被拒 → 清登录态；后台停用确认弹窗 |
| FR-AUTH-04 当前用户信息 | §3.2~3.6 / SHELL-01~03、AUTH-01 | 导航/按钮按角色渲染；用户菜单展示角色/部门/账号；服务端 403 处理 |
| FR-AUTH-05 管理员保护 | §4.9.2 / ADM-01、ADM-03 | 内置管理员「内置账号 · 不可停用」；最后一名管理员保护提示并禁用保存 |

**MSG（消息聊天）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-MSG-01 会话列表 | §4.5 / MSG-01 | 两栏满屏；最近活跃倒序；名称/时间/摘要/`@我`；无消息会话占位；无未读数 |
| FR-MSG-02 会话筛选 | §4.5 / MSG-02 | 全部/群聊/单聊/@我 + 计数；空态区分 |
| FR-MSG-03 消息查看 | §4.5、§4.6 / MSG-01、CHAT-01 | 首屏 30 条 + 加载更早；日期分隔；发言人/职位/时间/引用；骨架/错误态 |
| FR-MSG-04 发送消息 | §4.5 / MSG-01、MSG-05 | 文本发送；Ctrl+Enter；@ 候选浮层；空提示；发送中/失败保留草稿 |
| FR-MSG-05 回复/引用 | §4.5、§4.6 / MSG-01、CHAT-02、CHAT-03 | 引用条 → 引用预览 → 点击定位高亮；同一消息可取消引用 |
| FR-MSG-06 会话信息 | §4.5 / MSG-03 | 类型/成员数/成员 chips/相关事项；无附件、撤回、踢人、追问入口 |
| FR-MSG-07 证据定位 | §4.4.7、§4.6、§4.8.9 / WB-10、CHAT-01、AG-02 | 来源编号 → 来源弹层锚点定位 → 会话弹窗；只读/可写由权限决定 |
| FR-MSG-08 消息可见性 | §3.6、§4.5、§4.6 / MSG-06、CHAT-05 | 非成员 403/404 → 无权空态/受限块；不显示任何正文 |
| FR-MSG-09 会话搜索 | §4.5 / MSG-02 | 会话名称/编号/最近一条消息摘要；防抖；无结果空态；无全文检索承诺 |
| FR-MSG-10 问题答复标记 | §4.4.3、§4.6 / WB-06~08、CHAT-04 | 无正式答复开关；绑定问题答复即置「已回复 · 待确认」；普通消息不变；无提问人可达性判断 |
| FR-MSG-11 发送幂等 | §4.4.3、§4.5、§4.6 | 前端发送中禁用防重复；幂等命中按成功处理不重复追加/置顶；界面不展示幂等细节 |

**DIR（通讯录）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-DIR-01 组织与人员 | §4.7 / DIR-01、DIR-04 | 部门侧栏（含人数）+ 人员表格（姓名/角色/岗位/部门/主管/状态）；停用账号弱化 + tag |
| FR-DIR-02 群组 | §4.7 / DIR-02 | 仅当前用户可查看群聊；群名/编号/成员数/最近摘要/最近时间/打开会话 |
| FR-DIR-03 搜索 | §4.7 / DIR-01、DIR-04 | 姓名/部门/岗位/角色/账号；防抖；清空；无结果空态 |
| FR-DIR-04 资料卡 | §4.7 / DIR-03 | 头像/姓名/岗位/部门/角色/状态/账号编号/主管/共同群聊；关闭与发消息 |
| FR-DIR-05 发起会话 | §4.7、§6 F-08 / DIR-03 → MSG-01 | 获取或创建单聊 → 跳转消息页并选中；停用/本人禁用；记录发起 |

**WB（工作台）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-WB-01 事件列表 | §4.3 / WB-01、WB-02 | 行字段：标题/编号/待处理标签/摘要/下一步/责任人/证据时间；排序；独立问题同样呈现 |
| FR-WB-02 分类筛选 | §4.3、§3.7 / WB-01、WB-02 | 与我相关/其他可见/全部 + 计数；默认「与我相关」；计数随搜索刷新 |
| FR-WB-03 关键词搜索 | §4.3 / WB-03 | 事件编号/标题/问题编号与文本/消息编号等；防抖；清空；无结果空态 |
| FR-WB-04 分页 | §4.3 / WB-01 | 每页 6 条；筛选/搜索变化回第 1 页；页码/上一页/下一页 |
| FR-WB-05 事件详情 | §4.4 / WB-05 | 标题/编号/标签 + 当前进展块（摘要/时间/来源/下一步/责任人）+ 事件进展/问题与协作/任务与待办/消息证据四分区 |
| FR-WB-06 回复与协作 | §4.4.3 / WB-06~08 | 关联问题（可选）+ 回复到已有可写会话 + 草稿 + 引用证据（同会话校验）+ 发送；成功/失败/只读/发送中 |
| FR-WB-07 个人待办 | §4.4.6 / WB-09、WB-12 | 仅负责人=本人且未完成任务；加入/编辑/移除；事项+期限；仅本人可见、不改任务 |
| FR-WB-08 来源消息查看 | §4.4.7 / WB-10 | 来源弹层展示同会话前后消息、锚点高亮、加载更早；不可见时无数据 |
| FR-WB-09 Agent 入口 | §4.4.8 / WB-12 → AG-10 | 事件详情按钮自动填入 `@this`；结构化上下文引用；可附当前问题 |
| FR-WB-10 简化项 | §0.4、§4.3、§4.4.10、§10.5 | 无时点/自定义范围/我的工单/并发演示/模拟分支/内嵌与侧栏助手/本地新增问题提示 |
| FR-WB-11 界面直观性 | §1.1 G-1、§4.4.1、§4.3 | 首屏六要素；单一主操作；分区顺序与计数；渐进披露 |

**AGENT（统一 Agent 助手）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-AGENT-01 弹窗入口 | §4.8.1、§4.8.2、§4.8.3 / AG-01、AG-09、AG-10、AG-11、SHELL-01/02 | 全局侧栏入口 + 工作台 `@this` + 消息 AI 总结；多轮；新建；历史列表；无独立页 |
| FR-AGENT-02 流式输出 | §4.8.6 / AG-03、AG-08 | 用户消息上屏 → 生成中 → 文本流式 + 光标 → 完成；停止生成；已停止态 |
| FR-AGENT-03 执行过程展示 | §4.8.7 / AG-04、AG-05、AG-03 | 时间线摘要/展开；步骤/工具调用/参数摘要/结果/审批/错误/耗时；运行中展开、结束折叠、历史回看；不展示私有推理 |
| FR-AGENT-04 Harness 流程（界面映射） | §4.8.5~4.8.8、§4.8.10 | 上下文 chips 传递 contextRefs；Skill 名仅展示；工具白名单由服务端强制；审批挂起/恢复；步数/超时以状态与错误呈现 |
| FR-AGENT-05 P0 Tool 清单 | §4.9.3 Tool 表、§4.8.7、§4.8.8 / AG-04~AG-07 | 5 个 Tool 的展示名、参数摘要、结果摘要、只读/写入标签；消息页仅「AI 总结」入口（无单条解读/近 N 天按钮） |
| FR-AGENT-06 写入确认 | §4.8.8 / AG-05、AG-06、AG-07 | 确认卡片：工具名、目标对象、参数摘要、后果说明；确认执行/取消；等待/确认中/成功/失败/取消/超时；重复点击禁用；不产生半成品 |
| FR-AGENT-07 安全与真实性 | §4.8.5、§4.8.9、§4.8.10、§4.8.11、§8.6 | 仅基于可见 Tool 结果；信息缺口；证据 chips 可定位；不显示私有推理/系统提示词/Key；上下文仅由入口带入，前端不可伪造；免责声明 |
| FR-AGENT-08 会话与追踪持久化 | §4.8.3、§4.8.7、§4.9.5 / AG-09 | 历史会话列表/删除确认；执行过程回看；审计日志仅脱敏摘要（管理员可见） |
| FR-AGENT-09 错误处理 | §4.8.11 / AG-08、AG-12 | 模型不可用/鉴权失败/超时/连接中断/Tool 失败/参数校验/权限不足/写入失败/已有运行中；可读提示 + 重试/重新生成；页面不崩溃 |

**ADMIN（系统管理，仅系统管理员）**

| 需求 | 设计落点（章节 / 画板） | 关键设计点与状态 |
|---|---|---|
| FR-ADMIN-01 用户与权限 | §4.9.2 / ADM-01、ADM-02、ADM-03 | 统计/搜索/字段/启停（停用确认）/修改角色（4 选项 + 保护 + 本人提示）/内置管理员不可停用 |
| FR-ADMIN-02 Skill 管理 | §4.9.3 / ADM-04、ADM-05、ADM-06 | 列表（名称/说明/Tool/状态/更新时间）；新建/编辑（名称/说明/提示词模板/工具白名单/启用）；停用确认；空态；无审核/试跑/分享/调用次数 |
| FR-ADMIN-03 模型配置 | §4.9.4 / ADM-07、ADM-08、ADM-09 | base_url/model/api_key 脱敏+更换；temperature/max_tokens/timeout 范围；真实连通性测试四态；保存/恢复；未配置提示；无检索参数/无全局 Prompt |
| FR-ADMIN-04 审计日志 | §4.9.5 / ADM-10、ADM-11 | 时间/操作人/操作类型/关键词筛选；7 列表格；分页 20/50；只追加说明；空态/加载/错误；摘要脱敏 |
| FR-ADMIN-05 管理隔离 | §4.9.1、§3.5、§3.6 / ADM-12、SHELL-03、SHELL-05 | 管理员无业务入口；隔离提示常驻；业务路由 403；管理员角色不读消息正文/不代发 |
| FR-ADMIN-06 不纳入 P0 | §0.4、§4.9.6 / 无画板 | 无数据导入、超时与提醒、运行监控、失败注入页面；运行信息通过 Agent 执行过程与审计体现 |

### 10.2 业务规则（BR）覆盖

| 规则 | 设计落点 | 说明 |
|---|---|---|
| BR-01 服务端校验为准 | §3.6、§4.2、§5.5-10 | 前端隐藏/禁用仅体验；403/401 统一处理；无权限页给原因与出口 |
| BR-02 成员关系 / 停用不可发送 | §4.1、§4.6（CHAT-05）、§4.7（DIR-04） | 停用登录拒绝；受限会话不显示正文；停用账号禁发消息/禁发起单聊 |
| BR-03 工作台只聚合可见 | §4.3、§4.4.7、§4.4.9 / WB-11 | 不可见事件空态；来源消息不可见不展示；证据引用仅返回可见 |
| BR-04 回复校验（可写会话 + 证据同会话） | §4.4.3 / WB-06~08 | 回复到仅列可写会话；引用证据浮层只列目标会话证据；切换自动清理；失败提示且草稿保留 |
| BR-05 Tool 白名单与参数校验 | §4.8.7、§4.9.3 | Skill 白名单仅 5 个注册 Tool；参数校验失败在时间线展示错误项；白名单不改变权限 |
| BR-06 写入 Tool 必须确认 | §4.8.8 / AG-05~07 | 确认卡片确认/取消；取消/超时不执行；重复点击禁用；历史卡片只读 |
| BR-07 不编造证据/数据 | §4.8.5、§4.8.11、§8.6 | 信息缺口；来源 chips；越权时明确说明；无来源不编号 |
| BR-08 写操作审计 | §4.9.5 / ADM-10；§4.4.3、§4.6 | 发送成功/角色变更/启停/Skill/模型/审批/创建对象记审计；只追加只读 |
| BR-09 管理员隔离 | §3.5、§3.6、§4.9.1、§4.2 | 管理员无工作台/消息/通讯录/Agent 入口；审计不含正文；不代发 |
| BR-10 模型配置仅服务端生效、Key 不明文 | §4.9.4 / ADM-07~09 | 保存后显示 `sk-****3f9a` 脱敏；更换才可输入新 Key；任何接口不回传明文；界面不显示 Key |
| BR-11 时间由服务端记录 | §2.3.3、§8.4 | 全站统一格式；无本地相对时间；无时点/快照语义 |
| BR-12 派生数据一致 | §4.4.3、§4.5、§3.7 | 发送后问题状态/答复数刷新；会话摘要与置顶更新；发送成功条 |
| BR-13 消息发送幂等 | §4.4.3、§4.5、§4.6 | 发送中禁用；幂等命中按成功不重复追加/置顶；界面不暴露幂等细节 |
| BR-14 回复问题即已回复 | §4.4.3、§4.6 / WB-06~08、CHAT-02/04 | 取消「正式答复」开关；无提问人可达性判断；普通消息不改状态；关联问题提示条 |

### 10.3 验收场景（UC）覆盖

| 验收场景 | 流程（§6） | 画板 | 覆盖 |
|---|---|---|---|
| UC-01 登录与身份识别 | F-01 | AUTH-01~03、WB-01、ADM-01、SHELL-05 | ✅ 正常/失败/停用/过期/无权限 |
| UC-02 会话与消息 | F-10、F-02 | MSG-01~06、CHAT-01~05 | ✅ 加载/发送/引用/会话信息/权限拒绝 |
| UC-03 通讯录 | F-08 | DIR-01~04、MSG-01 | ✅ 浏览/搜索/资料卡/发起单聊/停用 |
| UC-04 工作台浏览与协作 | F-02、F-03 | WB-01~12 | ✅ 分类/搜索/分页/详情/来源消息/回复/个人待办 |
| UC-05 Agent 事件分析（@this） | F-04 | WB-12、AG-10、AG-03、AG-04、AG-02、AG-12 | ✅ 入口/预填/流式/时间线/引用/多轮/异常 |
| UC-06 消息摘要与回复草拟 | F-05 | MSG-04、AG-11、AG-02、AG-04、AG-03 | ✅ AI 总结入口/带入上下文/流式/引用（草拟经统一弹窗 Tool 完成，无独立按钮） |
| UC-07 Agent 创建问题单/任务 | F-06 | AG-05、AG-06、AG-07、AG-12、WB-05 | ✅ 确认/取消/超时/失败/跳转查看 |
| UC-08 系统管理 | F-07、F-09 | ADM-01~12 | ✅ 启停/角色/Skill/模型测试/保存/审计/隔离 |

### 10.4 P1 范围覆盖（仅占位与 IA）

| 需求 | 设计落点 | 说明 |
|---|---|---|
| FR-REVIEW-01/02 工作回顾 | §4.10.1 / P1-01 | 占位页 + IA 要点（时间范围、KPI、归档、推进中、报告/快照、个人补充）；不做可交互界面 |
| FR-DASH-01/02/03 数据看板 | §4.10.2 / P1-02 | 占位页 + IA 要点（筛选、KPI、趋势、状态分布、TOP、最近问题、下钻）；仅业务管理人员可见 |
| FR-AGENT-P1-01/02 个人记忆/个人 Skill | §4.10.3 / P1-03（Archive） | P0 弹窗不出现入口；仅记录 P1 预留位置与范围 |

### 10.5 原型删除项核对（确认 P0 画板与文案中不出现）

| 原型项（清单编号） | 处置 | 核对结果 |
|---|---|---|
| 身份切换 / 演示身份选择器（G-01） | 删除 | ✅ 无入口、无文案；改为登录/退出 |
| 模型状态「本地规则/模型名」占位（G-05） | 删除 | ✅ 侧栏底部不显示；仅在模型配置页展示真实状态 |
| 全局搜索/Ctrl+K（G-04） | P0 不做 | ✅ 无全局搜索框与快捷键提示 |
| 工作台截止时点、检索范围、自定义范围、重置筛选（WB-07/08） | 删除 | ✅ 列表仅有分类/搜索/分页/刷新 |
| 工作台「去消息提问」「我的工单」「范围摘要」「并发事项演示」「本地新增问题提示」（WB-09~13） | 删除 | ✅ 无按钮/弹层/提示条 |
| 事件详情内嵌分析/侧栏助手/填入回复框（WB-19） | 删除 | ✅ 由标题行「用 AI 助手分析」+ 全局 Agent 弹窗替代 |
| 回复区「模拟提交」确认弹窗与提交次数（WB-16/17） | 删除 | ✅ 真实发送 + 提示条/错误条 |
| 问题/任务模拟增量（WB-15） | 删除 | ✅ 四分区无「模拟增量」 |
| 会话弹窗渠道切换 · 会商群 · 会商回原群（CHAT-07） | 删除 | ✅ 无渠道 tab、无会商/回原群文案；工作台回复到仅已有可写会话 |
| 「正式答复/仅发消息」开关 + 提问人可达性警告（CHAT-08） | 删除 | ✅ 改为绑定条与关联提示；答复即置「已回复 · 待确认」 |
| 发送前二次核对面板（CHAT-09） | 删除 | ✅ 服务端校验 + 行内错误；无二次确认面板 |
| 已送达（模拟）/对方已读/已读回执（CHAT-13） | 删除 | ✅ 消息无任何送达/已读标记 |
| 主管查看下属私聊（CHAT-14） | 删除 | ✅ 无标签/无入口 |
| 模拟发送异常/模拟事件/撤权/退群/撤回（CHAT-15/16） | 删除 | ✅ 弹窗无 simrow 与模拟下拉 |
| 消息页 AI 解读、消息选中态、AI 总结抽屉（MSG-10/11、AI 本地规则） | 删除 | ✅ 仅保留 [AI 总结] 按钮打开 Agent 弹窗 |
| 会话内「在云网办公中继续追问」（MSG-12） | 删除 | ✅ 会话信息弹层无该按钮 |
| 跨部门查阅申请（MSG-14） | 删除 | ✅ 无申请面板/时间窗/审批 |
| 群内提问自动登记问题与提示条（MSG-09） | 删除 | ✅ 无提示条，不自动建问题 |
| 独立 AI 页面/三栏布局/角色化示例问题/换一批/快捷任务卡（AI-01/02） | 删除 | ✅ 无独立路由；空态仅 3 条使用方式（不可点） |
| AI 检索范围下拉（AI-03） | 删除 | ✅ 无范围下拉；由上下文 chip 承载 |
| 个人记忆与偏好/个人 Skill/新建个人 Skill（AI-17/18/20） | P1 删除入口 | ✅ P0 弹窗无入口、无文案 |
| 系统管理 7 tab 中的「数据导入」「超时与提醒」「运行监控」及失败注入（ADM-50~72） | 删除 | ✅ 仅 4 个 tab；无导入/超时/监控/失败注入 |
| 模型检索参数（topK/权重/话题间隔等）与系统 Prompt 页（ADM-32/33） | 删除 | ✅ 仅模型服务 6 字段；提示词在 Skill 模板 |
| Skill 审核流/审核通过/分享范围/触发意图/版本/调用次数/测试运行/最近调用（ADM-20~25） | 删除 | ✅ Skill 卡片无这些字段与按钮 |
| 假连接状态「连接正常 · 延迟 142ms」（ADM-31） | 删除 | ✅ 真实测试结果 + 未配置/未测试状态 |
| 管理员通讯录（DIR-09） | 删除 | ✅ 管理员无通讯录入口（假设 A-02） |
| 本地规则旧助手/旧规则引擎/工单/导入批次等演示态（DATA-08/09/10/12） | 删除 | ✅ 界面无任何对应入口或文案 |

### 10.6 交付自检

- [x] 10 个规定章节齐全（目标原则 / Token / IA 与导航 / 逐页规格 / 组件清单 / 流程 / Figma 交接 / 文案 / 假设 / 覆盖检查）。
- [x] `docs/design-tokens.json` 与 §2 对应且为合法 JSON（颜色、字体、文本样式、间距、圆角、尺寸、布局、阴影、动效、层级、断点、状态映射、数据上限）。
- [x] P0 全部 FR（AUTH 5 / MSG 11 / DIR 5 / WB 11 / AGENT 9 / ADMIN 6）均已映射到章节与画板，无遗漏。
- [x] 每页均给出 目标、入口/路由、布局、字段、交互、状态、与原型差异、FR/BR 映射。
- [x] Agent 弹窗覆盖入口、历史、上下文 chip、流式、执行过程时间线、写入确认卡片、审批后继续/取消/超时/失败、证据、错误/重试/停止、空态；无个人记忆/个人 Skill 入口。
- [x] 系统管理 4 tab 完整；管理员隔离提示贯穿导航、403、后台外壳与审计口径。
- [x] §9 恰好 10 条待评审假设，按重要性排序；其余小假设单列并标注。
- [x] 仅新增 `docs/ui-design.md` 与 `docs/design-tokens.json`；未改动 `requirements.md`、`prototype-inventory.md`、`domain-model.md` 及任何原型文件；未写业务代码、未建前端工程、未写接口/数据库文档。
