# PR #64 · 两项 S1 修复复验

2027-01-01 · [验收意见](https://github.com/zxyzsszws/Astra-Ultra/pull/64#issuecomment-8277142912) · 公共基线 `8365e176c4929e5bab7be2e0fa7456d722222a25` · 修复提交 `6f95d22cb896134661cad0c10fb1132f1544aaba`。

## 失败与通过

先补回归测试，再修复实现。为核对差异，另从 `7171509801c7762f4f006cbeec84fefc49c748ee` 导出独立快照，仅覆盖下表三个测试文件。旧实现 40 项中 11 项失败，修复后同一组 40 项通过。

| 测试文件 | 旧实现失败 | 修复后通过 | 旧行为 |
|---|---:|---:|---|
| [WorkbenchReply.test.ts](../../../src/components/WorkbenchReply.test.ts) | 6 | 21/21 | 无来源、映射不明、跨群或普通消息擅自选群，来源只读时改投群 5，首次手选可能丢正文 |
| [MessagesView.test.ts](../../../src/views/MessagesView.test.ts) | 3 | 5/5 | 撤权后迟到列表、分类计数和仍含旧行的复查结果未被隔离 |
| [MessageComposer.test.ts](../../../src/components/MessageComposer.test.ts) | 2 | 14/14 | 权限缺省和明确只读时，独立编辑器仍可见 |

最初的消息浏览器用例 5 项中 3 项失败。发送遇到 403 或 404 后列表仍有群名和摘要，缺省权限时可编辑。补测快捷键还发现手选提示重复，修复后只出现一条。

## #60 回复目标

[浏览器用例](../../../e2e/context.e2e.ts) 以群 5、群 4 的顺序返回列表，进入事件 11 的问题 9。按 `sourceMessageIds` 逐项匹配 `sources` 并按会话去重。下表记录 `POST /api/workbench/replies` 请求体中的目标。

| 情况 | 初始目标 | 输入后点击及 Ctrl+Enter | 最终提交 |
|---|---|---|---|
| 无来源、跨群、部分来源无法解析 | 空 | 0 次请求 | 手选群 5 后仅 1 次，目标 5 |
| 来源群 4 只读或缺少 canSend | 空 | 0 次请求 | 手选群 5 后仅 1 次，目标 5 |
| 唯一可写来源群 4、同群两条来源 | 4 | 允许发送 | 保留预选，仅 1 次，目标 4 |

首次手选保留刚输入的正文，切换目标清理跨群引用。问题回复携带 `questionId: 9`，事件普通消息须手选且省略 `questionId`。测试直接检查请求体。截图取自手选前的实际页面，均使用合成数据。

[跨群 1440×900](reply-cross-group-1440.png) · [无来源 1024×900](reply-no-source-before-select-1024.png) · [无来源 390×900](reply-no-source-before-select-390.png)

## #55 / #51 会话撤权

[浏览器用例](../../../e2e/conversation-access.e2e.ts) 先在群 5 留草稿，从消息 803 定位群 4，添加引用并输入正文。分别使发送和详情返回 403、404，检查移除群名、预览、定位、引用和草稿。复查列表与分类计数，旧响应不能恢复失权内容。切换群后迟到的拒绝只影响原群。群 5 草稿保留，暂时性发送失败也保留原稿与引用。详情缺少 `canSend` 或值为 `false` 时，历史可读，不能编辑或引用。

[发送 403 后 1440×900](chat-revoked-403.png) · [发送 404 后 1024×900](chat-revoked-404.png)

## 本地全量结果与边界

在 `frontend/` 执行，使用 Chrome 和 Playwright 启动本地 Vue 生产构建。REST、SSE 和模型输出均使用测试替身，未向真实业务服务写入。

| 命令 | 结果 |
|---|---|
| `node scripts/tokens.mjs --check` | 通过 |
| `npm run verify` | 契约检查 46 个操作、116 个模型、418 个引用，ESLint、39 个文件 306 项单测、类型检查与构建全部通过 |
| `npm run test:e2e -- --workers=3` | 81/81 通过，31.9 秒 |

工作台和 Agent 生产联调未执行。待 #52、#56、#62 就绪后，复验批量概览、摘要范围、审批参数与审计。生产代码未增加模拟数据或兜底。最新提交的 GitHub Actions 结果见 PR #64 复验评论。
