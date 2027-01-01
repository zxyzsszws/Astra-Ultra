# PR #10 · M4 收尾（B1–B4）真实联调

2026-12-30（北京时间），PR #10，`dev/frontend`。实测代码 SHA **`cf63fb2`**，公共基线 **`8cc0146`**。首批 M4 A1–A12 与 M0–M3 记录见 [main-8cc0146](../main-8cc0146/README.md)；本目录保留第二批证据。

## 本轮改动

- `src/views/ModelView.vue`：未配置判断从 `!updatedAt` 改为 `!hasApiKey`。契约的 `ModelConfigView.updatedAt` 为必填，Core/Agent 未配置时仍返回当前时间，旧条件会导致「尚未配置模型服务」提示、状态「未配置」和「尚未配置」元信息永远不出现；实际首轮 B3 已验证该缺口。
- `src/views/ModelView.test.ts`：新增“服务端默认 `updatedAt` 时仍识别未配置视图”的回归测试。
- `scripts/live/m4extra.mjs`：B1 管理隔离与审计边界、B2 Skill 管理/运行时白名单、B3 模型配置真实联调；使用合成夹具并在 finally 清理用户夹具。
- `scripts/live/llm.mjs`：仅测试 Stub 增加 `M4越权演练` 探针，让模型在 Skill 只允许只读 Tool 时仍提出 `create_task`，用于验证运行时白名单拒绝。
- `scripts/live/run.mjs`：允许 `m4extra` 作为管理员流程独立运行。

## 环境

- Chrome 159.0.8154.113，1440×900、1024×900；Node v24.22.1；Vite 14173。
- 公共基线 `8cc0146` 的 Spring `prod`（JDK 17）、隔离 MySQL 8.4.6（13316，空库 `astra_live`）、Stub LLM 18481；未接 Nginx/Redis，未使用外部模型。
- 合成账号 LIVE011(OPS)/LIVE012(FRONTLINE)/LIVE013(ADMIN)；本批额外用户夹具 `LIVEM4xx`、`LIVEAMB1/2` 仅存在于本轮隔离库，脚本结束后删除。
- 本地产物目录 `frontend/playwright-report/issue-16/main-8cc0146-20261230-182250/`（Git 忽略）；未提交凭据、原始数据库或完整提示词。

## B1 · 用户、审计与管理隔离收尾

| 项 | 结果与证据 |
| --- | --- |
| 管理员访问业务 | 通过。管理员 UI 访问 `/work`、`/messages` 均被路由守卫送到 `/403?area=business`；管理员令牌访问 `GET /api/conversations`、会话消息、`GET /api/chat/stream`、工作台列表/事件项、Agent 会话均为 403 `FORBIDDEN`；`POST /api/conversations/4/messages` 为 403，合成标记消息在库中 0 条，业务消息总数不变。见 [1440 m4-api-checks](1440x900-m4-api-checks.json)、[1024 m4-api-checks](1024x900-m4-api-checks.json)。 |
| 业务账号访问管理 | 通过。业务账号正常 `GET /api/conversations` 为 200；其令牌访问 Skill/模型管理 GET/POST 均 403 `FORBIDDEN`。见同一 API 校验日志。 |
| 用户分页边界/重复点击 | 通过。夹具共 45 个启用/停用混合账号，分 3 页；首屏上一页禁用；对下一页快速双击后停在 `2 / 3`，未跳到第 3 页；末页 `3 / 3` 下一页禁用、上一页可用。见 [1440 用户边界](1440x900-m4-users-pagination-boundary.jpg)、[1024 用户边界](1024x900-m4-users-pagination-boundary.jpg)。 |
| 审计请求失败重试 | 通过（故障注入）。首次 `GET /api/admin/audit-logs` 被浏览器拦截返回 503；页面显示加载失败与重试，点击重试走真实请求并成功加载 20 条。见 [1440 请求记录](1440x900-m4-requests.json)、[1024 请求记录](1024x900-m4-requests.json)。 |
| 反向日期 | 通过。结束日期早于开始日期时查询按钮禁用并提示“结束日期不能早于开始日期”，未发写请求或查询。 |
| 操作人多义/不存在 | 通过。两名同名合成账号输入姓名显示“匹配到多个账号，请输入完整账号后查询。”；输入完整账号 `LIVEAMB1` 后解析到 `actorId` 发请求。未找到操作人的提示沿用首批验证。见 [1440 精确操作人](1440x900-m4-audit-actor-exact.jpg)、[1024 精确操作人](1024x900-m4-audit-actor-exact.jpg)。 |
| 审计分页边界 | 通过。`GET /api/admin/audit-logs?page=1&pageSize=20` 返回总量后计算页数；首屏上一页禁用，跳到最后一页后下一页禁用，返回第 1 页。见 [1440 审计边界](1440x900-m4-audit-pagination-boundary.jpg)、[1024 审计边界](1024x900-m4-audit-pagination-boundary.jpg)。 |

## B2 · Skill 管理（FR-ADMIN-02）

| 项 | 结果与证据 |
| --- | --- |
| 新建与必填校验 | 通过。`/admin/skills` 新建合成 Skill；空表单保存只产生字段错误，无 POST；取消不写；填写名称、说明、合成提示词与 Tool 白名单后创建成功，刷新后仍存在。见 [1440 新建](1440x900-m4-skills-created.jpg)、[1024 新建](1024x900-m4-skills-created.jpg)。 |
| 编辑/取消/重名/非法 Tool | 通过。编辑说明与合成提示词保存后持久化；打开编辑后取消不产生 PUT；同名再次创建返回 409 并在弹窗提示“已存在同名 Skill”；直接 API 提交未注册 Tool 返回 400 `VALIDATION_ERROR`，Skill 白名单不变。见 [1440 请求/校验](1440x900-m4-requests.json)、[1024 请求/校验](1024x900-m4-requests.json)。 |
| 停用/启用 | 通过。停用确认弹窗支持取消；确认后 `PATCH .../enabled` 200，页面置灰并显示“已停用”；再次启用恢复“启用”。见 [1440 已停用](1440x900-m4-skills-disabled.jpg)、[1024 已停用](1024x900-m4-skills-disabled.jpg)、[1440 最终](1440x900-m4-skills-final.jpg)、[1024 最终](1024x900-m4-skills-final.jpg)。 |
| 运行生效范围 | 通过（业务账号浏览器 API）。P0 Agent 弹窗按 `ui-design.md` 不提供 Skill 选择器，前端不新增该入口；运行时通过业务账号已认证 API 显式传 `skillId` 验证。白名单含 `create_task` 时真实运行进入 `WAITING_APPROVAL`，拒绝审批后 Tool 为 `REJECTED`、任务数不变；将白名单裁剪为仅 `analyze_event` 后，用 Stub 强制提出 `create_task`，运行记录该 Tool `FAILED`，错误含“工具不在当前 Skill 允许列表内”，任务数不变。停用 Skill 或 `skillId=999999` 的运行创建均返回 400 `VALIDATION_ERROR`。见 API 校验与请求记录。 |
| 合成 Skill | 1440：id 2 `合成技能90428`，最终 enabled=true，allowedTools `["analyze_event"]`；1024：id 3 `合成技能02813`，最终 enabled=true、allowedTools 同上。仅保留名称/状态/工具/编号，未上传完整提示词。 |
| 限制/上游 | 前端 Agent 弹窗没有也不应新增 Skill 选择器；默认 Skill 由后端按入口/配置选择的能力本次未在 Agent 后端看到实现，因此“业务账号在弹窗选择或自动命中某 Skill”未执行，需 Agent 后端/总控确认默认 Skill 归属；本轮仅验证显式 `skillId` 的真实运行与白名单边界。 |

## B3 · 模型配置（FR-ADMIN-03）

| 项 | 结果与证据 |
| --- | --- |
| 未配置与首次保存 | 通过（修复后）。隔离库删除模型配置行后，页面显示“尚未配置模型服务”、状态“未配置”、元信息“尚未配置”；填写 Stub 地址/模型/一次性合成 Key 后先测试连通成功，此时库中配置行仍为 0；保存后返回 `hasApiKey=true`、非空掩码且不含明文，库中密文不等于也不包含明文。见 [1440 掩码](1440x900-m4-model-masked.jpg)、[1024 掩码](1024x900-m4-model-masked.jpg)。 |
| 刷新与脱敏 | 通过。刷新后只显示服务端掩码，响应 JSON、页面文本、审计 API、Spring/Stub 日志均未出现两把一次性合成 Key。`api-key-masked` 不渲染明文。 |
| 留空保留旧 Key | 通过。仅修改并保存 temperature，PUT 请求不带 `apiKey`，响应掩码不变、`hasApiKey` 仍 true，库中密文不变。 |
| 替换与测试 | 通过。点击更换后输入第二把合成 Key，保存请求带 `apiKey`（脚本只记录布尔值）；掩码变化、密文变化；随后“测试连通性”不带 `apiKey`，使用已保存 Key 成功。见请求日志中的 `modelRequestFlags`（只含 hasApiKey 布尔、model、temperature/URL，不含 Key）。 |
| 取消/恢复不写 | 通过。修改 temperature 后“恢复上次保存”，以及保存确认弹窗点“继续编辑”，均不产生 PUT，表单恢复原值。 |
| 临时参数与失败 | 通过。临时改模型名测试成功但 GET 保存配置不变；改到未监听的 `127.0.0.1:18482/v1` 测试失败，页面显示连接失败，保存的 baseUrl/model/掩码均保持原值。见 [1440 测试失败](1440x900-m4-model-test-failed.jpg)、[1024 测试失败](1024x900-m4-model-test-failed.jpg)。 |
| 非法参数 | 通过。清空模型名时前端阻止保存且不发 PUT；直接 API 提交 `temperature=5` 返回 400 `VALIDATION_ERROR`，库中配置不变。 |
| 运行时 | 通过。B3 最终保存的 Stub 配置（替换后的合成 Key）随后被真实 Agent 运行时使用：业务账号 API 创建带已启用只读 Skill 的运行，状态 `SUCCEEDED`。加密实现与完整密钥生命周期仍由 Agent 后端/验收负责人验证。 |

## B4 · 双尺寸页面复核与补充证据

- 四个管理页 `users`、`skills`、`model`、`audit` 在 1440×900、1024×900 实测 `documentElement.scrollWidth == innerWidth`，无页面级横向溢出；用户表格按设计使用内部横向滚动。
- 键盘/焦点：Skill 新建弹窗打开后 `#skill-name` 获焦，Escape 关闭并焦点回到“新建 Skill”；模型保存确认弹窗打开后焦点在“继续编辑”，Escape 关闭并可恢复上次保存，未触发保存。
- 截图：[1440 用户 UI](1440x900-m4-ui-users.jpg)、[1440 Skill UI](1440x900-m4-ui-skills.jpg)、[1440 模型 UI](1440x900-m4-ui-model.jpg)、[1440 审计 UI](1440x900-m4-ui-audit.jpg)、[1024 用户 UI](1024x900-m4-ui-users.jpg)、[1024 Skill UI](1024x900-m4-ui-skills.jpg)、[1024 模型 UI](1024x900-m4-ui-model.jpg)、[1024 审计 UI](1024x900-m4-ui-audit.jpg)。
- 机器可读 UI 核查：[ui-check.json](ui-check.json)（全部 `bodyOverflow=false`，三个焦点/键盘布尔均为 true）。

## 命令与实际结果（代码 `cf63fb2`）

| 命令 | 结果 |
| --- | --- |
| `node scripts/tokens.mjs --check` | 退出 0 |
| `npm run verify` | 退出 0；契约、ESLint、36 个测试文件 238 项单测、vue-tsc、Vite 构建通过 |
| `vitest run src/views/ModelView.test.ts` | 11/11 通过（含新增未配置回归） |
| `npm run test:e2e -- --workers=3` | 36/36 通过（Chrome 双尺寸，业务替身） |
| `node --check scripts/live/*.mjs` | 全部退出 0 |
| `node node_modules/eslint/bin/eslint.js scripts/live --max-warnings 0` | 退出 0 |
| `node scripts/live/run.mjs 1440 m4extra` | 退出 0；B1–B3 PASS |
| `node scripts/live/run.mjs 1024 m4extra` | 退出 0；B1–B3 PASS |
| 补充 UI 核查（临时 Playwright 脚本，不入库） | 退出 0；两尺寸四页溢出/焦点/Escape 均通过 |

本轮 `m4extra` 首跑 1440 时在 B3 的未配置提示断言失败，定位为上述 `ModelView` 真实缺陷；修复并补单测后，1440/1024 完整重跑均通过。最终证据来自修复后的 `cf63fb2`。

## 未执行 / 剩余

- 外部模型、`create_question`、Nginx/Redis 本地链路、P1 未执行；未宣告 G5 或整体验收。
- B2 的“Agent 弹窗内自动/手动使用 Skill”因 P0 无 Skill 选择器且后端未见默认 Skill 选择逻辑，仅完成显式 `skillId` 的运行时联调；需 Agent 后端与总控确认默认 Skill 归属与验收方式。
- 首次 1440 m4extra 失败留下的一个合成 Skill（id 1）因接口无删除能力仍在本轮隔离库中，不进入代码或证据；`LIVEM4xx`、`LIVEAMB1/2` 用户夹具已清理。
