# 规格：统一 AI 助手（科研助手合并与主窗口）

> 日期：2026-12-23 ｜ 来源：grill-with-docs 对齐结论 ｜ 术语：[CONTEXT.md](../../CONTEXT.md)
> 前置规格：[2026-12-10-research-agent.md](./2026-12-10-research-agent.md)

## 1. 问题陈述

当前项目存在两套割裂的 AI 能力：

- **科研助手**（`/assistant`）：走 `biz_conversation` / `biz_message` + Agent 异步运行链路，支持项目会话、模型档案与 BYOK、引用/证据、Agent 轨迹、术语、回答反馈、保存为知识；但只能整页进入，无法在阅读或浏览其他页面时随手使用。
- **阅读器 AI 助手**（`PdfAiPanel`）：仅保存在浏览器 `localStorage`，走同步接口 `/api/v1/papers/{paperId}/assist`，没有项目归属、会话历史、引用/证据、模型切换与用量记录；无法在科研助手中继续，也无法跨设备恢复。

用户需要的是**一个统一的 AI 助手**：

- 任意页面可通过全局快捷键打开右侧抽屉；
- 抽屉可一键放大为页内大窗主窗口，不离开当前页面；
- 导航栏「科研助手」保留为完整页面入口；
- 抽屉、主窗口、科研助手页面读写同一套后端会话与消息；
- 科研助手左侧按「项目区 → 论文 → 会话」三级组织，不选项目时可直接通用提问；
- 点击科研助手时自动载入最近使用的项目、论文和对话。

## 2. 方案概述

### 2.1 形态：一套工作区，三种展示模式

```
AssistantHost（MainLayout 全局挂载）
 ├─ drawer  → 右侧窄抽屉（全站快捷键唤醒）
 ├─ window  → 页内大窗浮层（不改变 URL、不卸载底层页面）
 └─ page    → /assistant 科研助手完整页面（与 Host 共享同一份状态）
```

- 三种形态复用同一个 `AssistantWorkspace` 组件与同一个 Pinia `assistant` store；
- 对话、SSE 订阅、模型选择、输入草稿、当前项目/论文/会话等状态全部收敛到 store，切换形态不中断生成、不丢失草稿；
- 同一时刻只渲染一个可见实例，避免重复订阅 SSE 与重复发送。

### 2.2 后端：统一到会话 + Agent 链路

```
阅读器选区提问 ─┐
主窗口 / 抽屉提问 ─┼→ POST /conversations/{id}/messages（携带可选 selection 上下文）
科研助手页面提问 ─┘        ↓
                    ChatService → AgentRun（context_json 保存 paperId/pageFrom/pageTo/selectionText）
                        ↓
                    AgentOrchestrator（沿用现有选区上下文提示与证据逻辑）
                        ↓
                    SSE 事件 + 引用 / 证据 / 用量 / BYOK / 模型锁定
```

- 自动划词翻译继续走 `POST /api/v1/papers/{paperId}/assist` 的 `TRANSLATE` 同步接口，不进入会话链路；
- `assist` 的 `EXPLAIN / SUMMARIZE / ASK` 不再由新前端调用，保留兼容但不再扩展。

### 2.3 复用接缝

| 接缝 | 复用内容 |
|---|---|
| 会话与消息 | `ConversationController` / `ConversationService` / `ChatService` / `MessageMapper` |
| Agent 运行 | `AgentRunService`、`AgentOrchestrator`、`AgentEventPublisher`、`RunContext` 选区上下文逻辑 |
| 模型与计费 | `EffectiveModelResolver`、`ModelPicker`、`useModelStore`、`RunUsageService`、`QuotaService` |
| 引用与证据 | `CitationService`、`CitationPanel`、`GraphEvidencePanel`、`AgentTracePanel`、`GlossaryPanel` |
| 前端会话 | `ChatWorkspace`、`useChatRun`、`api/conversation.ts`、`types/assistant.ts` |
| 阅读器 | `PaperReaderView`、`PdfFlowView`、`PdfSelectionPanel`、`PdfAiPanel`（改造为抽屉内容） |
| 快捷键 | `useShortcuts.ts` 的 `reader.toggleAssistant` 动作与配置存储 |

## 3. 用户故事

### 3.1 全局抽屉与快捷键

- **US-01** 用户在任意业务页面按 `Alt+A`（可在快捷键设置中修改），右侧打开统一 AI 助手抽屉；再按一次关闭。
- **US-02** 用户在阅读器内按 `Alt+A` 打开抽屉时，抽屉自动携带当前项目、当前论文与当前选区上下文；关闭抽屉后 PDF 阅读位置、缩放与批注状态不变。
- **US-03** 快捷键配置继续使用现有 `kg.shortcuts.settings.v1` 存储与动作 ID `reader.toggleAssistant`；动作名称与说明更新为全局语义，已有用户配置不丢失。
- **US-04** 抽屉顶部提供「展开为主窗口」按钮；点击后切换为页内大窗浮层，URL 不变，底层页面保持挂载。
- **US-05** 主窗口顶部提供「收起回抽屉」与「关闭」按钮；`Esc` 在主窗口内先收起回抽屉，抽屉内再按 `Esc` 关闭。
- **US-06** 主窗口打开时按 `Alt+A` 收起回抽屉；抽屉打开时按 `Alt+A` 关闭；都关闭时按 `Alt+A` 打开抽屉。
- **US-07** 在 `/assistant` 科研助手页面按 `Alt+A` 时聚焦页面输入框，不重复打开全局抽屉。

### 3.2 主窗口布局

- **US-08** 主窗口采用页内大窗浮层：固定覆盖当前页面，四周留边距、圆角面板、半透明遮罩；不调用浏览器 Fullscreen API，不打开新窗口。
- **US-09** 主窗口左侧为三级选择区：顶部项目选择器（含「不选项目 / 通用提问」与「未归属项目论文」）、中间论文列表、下方会话列表；侧栏可折叠。
- **US-10** 主窗口中间为对话记录与输入区，复用科研助手现有能力：模型切换、发送/停止、重新生成、回答反馈、保存为知识、用量预估与预算确认。
- **US-11** 主窗口右侧为引用 / 证据 / Agent / 术语页签，可折叠；内容与科研助手页面一致。
- **US-12** 小屏幕（宽度小于 768px）下主窗口自动铺满视口，左侧与右侧面板改为可开关抽屉。
- **US-13** 主窗口关闭或收起后，焦点回到打开前的页面元素，底层页面滚动位置不变。

### 3.3 科研助手页面与三级侧栏

- **US-14** 导航栏保留「科研助手」入口，进入 `/assistant` 完整页面；页面复用同一工作区组件与 store。
- **US-15** 点击「科研助手」时调用最近会话接口：若存在最近活跃论文会话，自动选中对应项目、论文与会话并加载消息；若不存在论文会话，回落到最近通用会话；都没有时进入未选择项目的空白状态。
- **US-16** 用户显式打开 `/assistant/:conversationId` 或 `/projects/:projectId/assistant` 时，以路由参数为准，不被最近会话覆盖。
- **US-17** 项目选择器选择某个项目后，论文列表展示该项目下的全部实际文献（不依赖是否已有会话），选中论文后展示该论文的会话列表；论文无会话时可直接提问并自动创建绑定该论文的会话。
- **US-18** 项目选择器选择「不选项目 / 通用提问」时，不展示论文列表，直接展示通用对话列表，用户可直接新建通用会话并提问。
- **US-19** 项目选择器选择「未归属项目论文」时，展示 `project_id` 为空但绑定了论文的会话，按论文分组。
- **US-20** 论文列表支持搜索；会话列表支持新建、切换、重命名、删除、置顶、收藏、分类筛选与标题搜索，行为与现有科研助手一致。
- **US-21** 在科研助手中发起提问时，会话归属由当前选择决定：
  - 选中项目 + 论文：`project_id` 与 `paper_id` 均写入会话；
  - 仅选项目未选论文：`project_id` 写入，`paper_id` 为空；
  - 不选项目：`project_id` 与 `paper_id` 均为空；
  - 未归属项目论文：`project_id` 为空，`paper_id` 写入。
- **US-22** 会话标题自动生成逻辑沿用现有规则（首条消息摘要），论文会话标题默认包含论文短标题或首条问题摘要，可手动重命名。

### 3.4 阅读器 AI 抽屉

- **US-23** 阅读器不再内嵌独立的 `PdfAiPanel` 本地对话；改为调用全局 assistant store 打开统一抽屉，并传入当前 `projectId`（若有）、`paperId`、当前页码与选区。
- **US-24** 打开阅读器抽屉时，默认载入当前论文最近一条会话；没有会话时显示空白对话，首次发送消息时自动创建绑定该论文（以及当前项目，若有）的会话。
- **US-25** 抽屉顶部提供「新对话」「切换会话」「在科研助手中打开」入口：
  - 新对话：为当前论文创建新会话；
  - 切换会话：列出当前论文的会话供切换；
  - 在科研助手中打开：跳转 `/assistant/:conversationId`（或 `/assistant` 并定位当前会话），当前会话保持不变。
- **US-26** 阅读器选区变化时，抽屉输入区显示选中文本提示条（沿用现有样式）；点击可填入输入框；发送消息时把选区原文、起始页、结束页作为该条消息上下文提交。
- **US-27** 阅读器选区问答与科研助手走同一会话链路后，回答继续展示引用、证据、Agent 轨迹、模型与用量徽章，并可在科研助手中回看。
- **US-28** 自动划词翻译浮层保持现有行为：选中英文自动请求翻译接口，不写入会话消息，不影响抽屉会话状态。
- **US-29** 阅读器内原来的「翻译 / 总结 / 解释」快捷动作不再作为抽屉按钮展示；用户通过输入问题 + 选区上下文提问。

### 3.5 旧本地历史迁移

- **US-30** 首次为某篇论文打开统一 AI 抽屉（或带该论文上下文的主窗口）时，若浏览器存在旧键 `kg.reader.ai.chat.{paperId}`，前端自动调用迁移接口把历史导入为后端论文会话。
- **US-31** 迁移接口按 `user_id + source_key` 幂等：重复调用或刷新页面不会重复创建会话；已迁移成功后前端删除本地旧键并记录迁移标记。
- **US-32** 迁移后的历史消息按原顺序展示，用户消息保留原引用文本作为上下文；不重新调用模型、不产生用量记录。
- **US-33** 旧本地历史损坏、超限或迁移失败时不影响打开抽屉与新对话，前端静默保留本地数据并提示一次「历史记录迁移失败，可稍后重试」。

### 3.6 后端接口与数据

- **US-34** 会话表新增可空 `paper_id`，用于绑定论文；新增可空 `source_key`，用于本地历史迁移幂等。
- **US-35** 消息表新增可空 `context_json`，用于保存用户消息的选区上下文（`paperId`、`pageFrom`、`pageTo`、`selectionText`）；历史消息缺少该字段时按空处理。
- **US-36** 新建会话接口支持传入 `paperId`；后端校验论文可访问；若同时传入 `projectId`，校验项目归属且论文属于该项目。
- **US-37** 会话列表接口支持按 `projectId`、`paperId`、`scope=GENERAL|UNASSIGNED_PAPER`、`keyword`、`favoriteOnly`、`category` 过滤；响应增加 `paperId` 与 `paperTitle`。
- **US-38** 新增最近会话接口 `GET /api/v1/conversations/recent`：优先返回当前用户最近活跃的带论文会话（按 `last_message_at` 倒序，其次 `created_at`），否则返回最近通用会话；响应包含 `conversationId`、`projectId`、`paperId`、`paperTitle`。
- **US-39** 发送消息接口支持可选 `selection` 字段（`text`、`pageFrom`、`pageTo`）；带 `selection` 时要求会话已绑定论文，后端校验论文权限，并把选区写入用户消息 `context_json` 与本次 `AgentRun.context_json`，供 `AgentOrchestrator` 沿用现有选区提示与证据逻辑。
- **US-40** 发送消息不带 `selection` 时保持现有行为：按会话绑定项目/论文检索并回答；通用会话（不选项目/论文）检索当前用户可访问的全部文献与已审核知识，并附带用户数据概览（项目数、文献数、知识数及标题清单），不再返回固定「项目资料不足」。
- **US-41** 新增本地历史迁移接口 `POST /api/v1/conversations/import-reader-history`：接收 `paperId`、可选 `projectId`、`sourceKey`、标题与消息列表；校验论文权限与消息数量/长度上限；幂等创建论文会话并写入 `COMPLETED` 消息，返回会话与导入条数。
- **US-42** `POST /api/v1/papers/{paperId}/assist` 保留 `TRANSLATE` 行为不变；其余动作保留兼容，但新前端不再调用。

### 3.7 权限与隔离

- **US-43** 所有会话列表、最近会话、迁移、发送消息接口都按当前登录用户过滤；访问他人会话返回 `40300`，会话不存在返回 `40400`。
- **US-44** 论文会话要求论文对当前用户可访问；带项目会话要求项目归属当前用户；不满足返回现有权限错误，不泄露论文或项目是否存在。
- **US-45** 通用会话不携带 `project_id` / `paper_id`，检索范围为当前用户可访问的全部文献与已审核知识（管理员按全局范围），引用仍校验用户访问权限，不能保存为知识（沿用现有规则）。

## 4. 已定决策

| 决策 | 结论 | 理由 |
|---|---|---|
| 阅读器抽屉去留 | 保留，并改为全局统一抽屉 | 阅读上下文不丢失，与科研助手共用会话 |
| 后端链路 | 问答统一走 `conversations/messages + Agent`，翻译保留 `/assist` 同步接口 | 统一模型解析、用量、引用、BYOK、模型锁定，避免双写两套逻辑 |
| 会话归属 | 会话表增加可空 `project_id` + `paper_id` | 支持项目 → 论文 → 会话三级结构，兼容独立论文与通用提问 |
| 独立论文处理 | `project_id` 为空、`paper_id` 非空，归入「未归属项目论文」 | 不在项目中的论文也能保留会话 |
| 纯提问 | 不选项目、不选论文，进入「通用对话」，检索用户全部可访问文献与知识 | 符合参考布局中「可不选项目区」的要求，同时避免固定「资料不足」阻断回答 |
| 侧栏交互 | 顶部项目选择器 + 论文列表 + 会话列表 | 接近经典 LLM 左侧栏，层级清晰且不臃肿 |
| 最近会话恢复 | 后端按 `last_message_at` 推导最近活跃论文会话，否则回落最近通用会话 | 跨设备一致，无需新增用户偏好表 |
| 阅读器会话 | 默认载入当前论文最近会话，提供新对话/切换/在科研助手中打开 | 减少重复创建，保持连续阅读 |
| 旧本地历史 | 首次打开自动迁移到后端论文会话，幂等且不重新生成 | 避免历史丢失，同时清理本地孤岛数据 |
| 全局快捷键 | `Alt+A` 全局监听；阅读器/其他页面统一控制抽屉；主窗口打开时先收起回抽屉；`/assistant` 页面聚焦输入 | 全站一致，不因页面切换失效 |
| 主窗口形态 | 页内大窗浮层，不使用浏览器 Fullscreen API 或 `window.open` | 保留底层页面状态，交互成本最低 |
| 主窗口与页面关系 | 同一 `AssistantWorkspace` 组件 + Pinia store，三种模式共用 | 避免三套对话逻辑与重复 SSE 订阅 |
| 翻译能力 | 自动划词翻译保留原接口与原浮层 | 翻译需要实时、高频、不落会话 |
| 既有路由 | 保留 `/assistant`、`/assistant/:conversationId`、`/projects/:projectId/assistant` | 兼容现有链接与项目入口 |

## 5. 测试决策

### 5.1 测试接缝

1. **后端 HTTP 接口接缝（主接缝）**
   - 迁移 V50 后空库/存量库启动成功；
   - `POST /api/v1/conversations` 带/不带 `paperId`、`projectId` 的权限校验；
   - `GET /api/v1/conversations` 各过滤条件与响应 `paperId/paperTitle`；
   - `GET /api/v1/conversations/recent` 论文会话优先、通用会话回落、无数据返回空；
   - `POST /api/v1/conversations/{id}/messages` 带 `selection` 时消息 `context_json` 与 `AgentRun.context_json` 均落库，Agent 回答可检索到选区上下文；
   - `POST /api/v1/conversations/import-reader-history` 幂等、条数/长度校验、权限校验；
   - `POST /api/v1/papers/{id}/assist` 的 `TRANSLATE` 回归不变。
2. **前端 store 接缝**
   - 单一 store 管理 `mode`、当前项目/论文/会话、草稿、运行状态；
   - 抽屉 → 主窗口 → 抽屉切换时 `runId` 与 SSE 订阅不重建、不丢失流式文本；
   - 最近会话恢复、三级侧栏筛选、旧本地历史迁移触发与清理。
3. **浏览器端到端接缝**
   - 任意页面 `Alt+A` 打开抽屉；阅读器自动带论文/选区；展开主窗口；`Esc` 逐级收起；
   - 阅读器选区提问后切到主窗口与 `/assistant`，同一消息与回答可见；
   - 点击「科研助手」自动恢复最近论文会话；不选项目可发起通用提问；
   - 自动划词翻译浮层仍正常出现且不写入会话。

### 5.2 完成标准

- 后端 `mvn -DskipTests package` 通过，服务启动健康；
- 前端 `npm run build`（含 `vue-tsc`）通过；
- 新增后端自检脚本 `scripts/check-unified-assistant.ps1` 通过；
- 浏览器验证覆盖：全局快捷键、抽屉/主窗口/页面三态切换、阅读器选区提问、最近会话恢复、三级侧栏、本地历史迁移、翻译回归；
- 无重复 SSE 订阅、无重复消息发送、切换形态不中断生成；
- 既有科研助手功能（模型切换、引用/证据、反馈、保存为知识、会话管理）回归通过。

## 6. 明确不做

- 不实现浏览器原生全屏（Fullscreen API）或 `window.open` 独立窗口；
- 不实现跨浏览器窗口/多标签页状态同步；
- 不将自动划词翻译改为会话消息链路，不改造全文翻译/总结等后台文档动作；
- 不删除 `/papers/{paperId}/assist` 接口（仅新前端不再调用除翻译外的动作）；
- 不自动迁移非阅读器来源的历史会话；
- 不在侧栏内创建项目、上传论文或编辑论文元数据；
- 不改变模型档案、BYOK、额度、预算确认、引用校验等既有规则；
- 不实现多模型联动与移动端原生应用。

## 7. 补充说明

### 7.1 数据库迁移（V50，下一可用版本）

- `biz_conversation`：
  - `paper_id` 与索引 `idx_biz_conversation_paper` 已在 V35 存在，V50 不重复加列，直接复用；
  - `source_key VARCHAR(128) NULL`，唯一索引 `uk_biz_conversation_source (user_id, source_key, deleted)`；
  - 历史数据保持 `paper_id = NULL`，不自动回填；原项目会话按项目级会话展示，原通用会话按通用对话展示。
- `biz_message`：
  - `context_json TEXT NULL`，用于选区上下文；历史数据为空。
- 迁移只加列/加索引，不改历史脚本、不删除旧表旧列。

### 7.2 接口契约补充

- `CreateConversationRequest` 增加 `Long paperId`（可选）。
- `ConversationResponse` 增加 `Long paperId`、`String paperTitle`。
- `SendMessageRequest` 增加可选 `SelectionContext selection`：
  ```json
  {
    "text": "选中原文",
    "pageFrom": 3,
    "pageTo": 3
  }
  ```
- `GET /api/v1/conversations` 增加 `paperId`、`scope` 参数；`scope` 取值 `GENERAL`（无项目无论文）、`UNASSIGNED_PAPER`（无论文项目、有论文），为空表示不限制。
- 新增 `GET /api/v1/conversations/recent`。
- 新增 `POST /api/v1/conversations/import-reader-history`。
- 错误码沿用现有 `PARAM_INVALID`、`FORBIDDEN`、`NOT_FOUND`、`RATE_LIMITED`，不新增错误码。

### 7.3 前端组件与状态规划

- 新增 `stores/assistant.ts`：保存模式、上下文、会话列表/消息、当前运行状态与 SSE 句柄，对外暴露打开/关闭/展开/收起/切换会话/发送/停止等方法。
- 新增 `components/assistant/AssistantHost.vue`：挂载于 `MainLayout`，负责全局快捷键、抽屉与主窗口浮层。
- 重构 `views/assistant/components/ChatWorkspace.vue` 为 `AssistantWorkspace`，通过 `mode` 适配抽屉、主窗口、页面；抽屉模式隐藏右侧面板并提供「展开为主窗口」。
- `PaperReaderView.vue` 移除独立 `PdfAiPanel` 本地历史逻辑，改为调用 assistant store；保留拖拽/尺寸偏好可迁移到全局抽屉。
- 快捷键 `reader.toggleAssistant` 的监听从阅读器移到全局 Host；`reader.toggleOutline` 继续留在阅读器。
- 旧 `PdfAiPanel.vue` 若不再被引用则删除，避免重复实现；`PdfFlowPage` 的翻译逻辑保持不变。

### 7.4 风险与缓解

| 风险 | 缓解 |
|---|---|
| 三套形态重复订阅 SSE / 重复发送 | 单一 store 持有运行状态与订阅；Host 与页面按路由互斥渲染可见实例 |
| 切换形态丢失流式回答 | 运行订阅生命周期跟随 store，不随组件卸载断开；重连依赖服务端事件重放 |
| 选区上下文与论文会话错配 | 发送带 `selection` 时后端强制校验会话 `paper_id` 与论文权限；通用会话拒绝 `selection` |
| 旧本地历史迁移重复 | `source_key` 唯一索引 + 前端迁移成功后删除本地键 |
| 侧栏信息过载 | 论文列表只展示有会话的论文并支持搜索；项目选择器默认自动定位最近会话 |
| 小屏体验 | 主窗口自动铺满视口，左右面板改为开关抽屉 |
