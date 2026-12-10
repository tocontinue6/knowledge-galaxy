# 科研 Agent P0 验收总结报告（S0–S8）

> 报告日期：2026-12-10 ｜ 环境：dev ｜ 范围：项目内科研 Agent（P0）
> 规格：[2026-12-10-research-agent.md](../specs/2026-12-10-research-agent.md) ｜ 计划：[AGENT_PLAN.md](../AGENT_PLAN.md)
> 术语：[CONTEXT.md](../../CONTEXT.md) ｜ ADR：[0001](../../docs/adr/0001-hybrid-agent-orchestration.md) / [0002](../../docs/adr/0002-byok-encrypted-key-billing.md)

## 1. 结论摘要

P0 全部七个纵向切片（S0–S6）与验收加固（S7）已完成，并通过自动化验收：

| 验收项 | 结果 |
|---|---|
| 后端编译与打包（`mvn clean package -DskipTests`） | 通过 |
| 后端全量单元/集成测试（`mvn test`） | 全绿 |
| 前端类型检查与生产构建（`vue-tsc` / `vite build`） | 通过 |
| Agent 全链路自检（`scripts/check-agent.ps1`） | **38/38 通过** |
| 认证回归（`check-auth.ps1`） | 11/11 通过 |
| 项目回归（`check-project.ps1`） | 15/15 通过 |
| 助手/SSE/引用回归（`check-assistant.ps1`） | 22/22 通过 |

结论：功能契约、计费分流、项目隔离、引用校验与后端兼容均达到规格要求，可作为 P0 验收基线。在此基础上已补充市场式模型添加与快速切换（共享「自定义模型」弹窗 + 输入区切换面板，详见 §8）。

## 2. 切片交付清单

### S0 基建（模型档案、密钥、用量与标记）

| 项 | 内容 |
|---|---|
| 数据 | V11 新增 `biz_model_profile`、`biz_project_glossary`、`biz_document_translation(_segment)`、`biz_document_link`、`biz_run_usage`，扩展运行上下文 |
| 安全 | `SecretCipher`（AES-256-GCM，随机 IV + 认证标签）；主密钥 `APP_SECRET_KEY` 仅来自环境变量，缺失启动失败 |
| 接口 | 模型档案 CRUD、`POST /ai/model-profiles/{id}/test`、`POST /agent/usage/estimate` |
| 错误码 | 40004 / 40902 / 42210 / 42211 / 42212 |
| 前端 | `frontend/src/config/features.ts` 功能标记注册表 |

### S1 会话级模型切换与 BYOK 闭环

- 请求体新增可选 `modelProfileId`；会话内切换后历史上下文重发。
- 运行级模型解析：BYOK 不扣平台额度，仅写 `biz_run_usage`；平台模型每次扣 1 次，额度不足返回 42212。
- 运行详情返回 `usage`（tokens / cost / billSource）；前端模型选择器、BYOK 设置页、用量徽章。
- 验收证据：BYOK 额度 185 → 185，平台 185 → 184，`billSource` 分别为 `BYOK` / `PLATFORM`。

### S2 项目术语表与上下文重述

- 术语 CRUD、归一判重（大小写/空白归一）重复创建返回 42200；来源文献归属校验；人工纠正回写并审计。
- 回答前执行重述并把释义注入提示词，重述失败降级为原始问句；结果写入 `context_json`，运行详情返回 `glossaryHits`。
- 前端「术语」页签（`data-feature="glossary.panel"`）+ SSE `glossary_restated` 事件 + 回答内术语标注。

### S3 选区提问（PDF）

- `POST /api/v1/agent/document-actions`，动作 `SELECTION_ASK`；校验顺序：项目归属(40300) → 文献归属(40300) → 动作(40001) → 选区(空/超 4000 字 40001) → 页码区间。
- 与助手页共用会话与运行记录；检索限定所选文献；回答至少一条来自该文献的引用。
- 前端阅读器浮层入口（`data-feature="agent.selectionAsk"`），引用可跳页，支持「在对话中继续」。

### S4 全文总结（后台任务 + 缓存）

- V13：`biz_paper_summary.glossary_version` 缓存键；`biz_agent_run.task_id` 关联后台任务。
- 首次发起返回 `runId + taskId`；任务完成后回写产物、标记运行完成并发送站内通知；同参数再次发起命中缓存。
- 运行详情新增 `artifact`（类型/编号/状态/任务号）。

### S5 全文翻译与文献内链接

- 翻译：按文献分块生成双语段落；后台任务逐段翻译并回写进度；同文献+语言+模型+术语表版本命中缓存；换模型软删重建并保留 `model_profile_id`；`resume` 从断点继续；段落分页单页上限 200。
- 链接：仅从 DOI、参考文献与正文 URL 提取，SHA-256 去重，不联网抓正文；支持类型筛选与分页。
- 验收证据：单篇 84 段全部译出；`pageSize=500` 收敛为 200；重复翻译 `cached=true`；已完成续译返回 40900；链接归档 14 条且重复收集不新增。
- 前端文档产物弹窗（`agent.translate` / `agent.collectLinks`）。

### S6 DOCX 段落级支持

- 解析：Apache POI 抽取段落与标题层级，生成标题路径（如「1 引言 > 1.1 方法」）；一段一块，固定 1 页；不做分页/表格/批注/修订。
- 数据：V14 为分块增加 `heading_path`、`paragraph_index`，为引用增加 `paragraph_index`。
- 上传：PDF / DOCX 双格式（扩展名 + 魔术字节校验）。
- 选区：DOCX 携带标题路径、段落序号与字符偏移；回答引用可回跳到段落。
- 前端段落阅读器（`DocxReaderPanel`），按 `fileType` 自动分流 PDF / DOCX；上传弹窗接受 `.docx`。
- 验收证据：DOCX 解析 `pageCount=1`、5 段带标题路径；段落级引用带 `paragraphIndex`；PDF 引用回归正常（`paragraphIndex` 为空）。

### S7 验收与回归加固

- 新增 [`scripts/check-agent.ps1`](../../scripts/check-agent.ps1)：38 项断言覆盖 S1–S6 全链路（详见第 4 节）。
- README 自检脚本清单登记 `check-agent.ps1`。
- 存量回归 `check-auth` / `check-project` / `check-assistant` 全部通过。

## 3. 契约与数据变更

### 3.1 新增接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET/POST | `/api/v1/ai/model-profiles` | 模型档案列表/新建（只回 `keyMask`） |
| PUT/DELETE | `/api/v1/ai/model-profiles/{id}` | 更新（Key 留空不覆盖）/软删除 |
| POST | `/api/v1/ai/model-profiles/{id}/test` | 连通性测试 |
| POST | `/api/v1/agent/usage/estimate` | token/费用预估与 `requiresConfirm` |
| POST | `/api/v1/agent/document-actions` | 文档动作：`SELECTION_ASK` / `SUMMARIZE` / `TRANSLATE` / `COLLECT_LINKS` |
| GET/POST/PUT/DELETE | `/api/v1/projects/{projectId}/glossary` | 术语表 CRUD |
| POST | `/api/v1/projects/{projectId}/glossary/{id}/corrections` | 人工纠正回写 |
| GET | `/api/v1/papers/{paperId}/translations` | 已译版本 |
| GET | `/api/v1/papers/{paperId}/translations/{id}/segments` | 双语段落（≤200/页） |
| POST | `/api/v1/papers/{paperId}/translations/{id}/resume` | 断点续译 |
| GET | `/api/v1/papers/{paperId}/links` | 文献内链接（类型筛选+分页） |
| GET | `/api/v1/papers/{paperId}/paragraphs` | DOCX 段落与标题路径 |

### 3.2 迁移与环境

- 迁移单一数据源 `database/migration`，本次新增 V11–V14，均已在 dev 库重放成功（Flyway 记录至 v14）。
- 环境隔离：`dev` 用 `research_os_dev` + `database/storage/dev`；`test`/`prod` 为空库首次启动自动迁移，不加载演示种子。
- `prod` 禁止 seed/夹具；`APP_SECRET_KEY` 必须由环境变量提供。

## 4. 验收证据

### 4.1 `check-agent.ps1`（38 项）

| 分组 | 关键断言 | 结果 |
|---|---|---|
| 模型档案 | 新建/列表不含密钥/连通性/空 Key 更新/调用演示/软删除 | 6/6 |
| BYOK 计费 | BYOK 标记且额度不变；平台扣 1 次 | 2/2 |
| 术语表 | 新建、归一判重 42200、纠正回写、软删除 | 4/4 |
| PDF 选区 | 运行完成、引用均来自所选文献且带页码 | 2/2 |
| 总结 | 任务与运行完成、产物回写、站内通知、缓存命中 | 4/4 |
| 翻译 | 全段译出、分页与上限、缓存、续译 40900 | 5/5 |
| 链接 | 任务完成、重复收集不新增 | 2/2 |
| DOCX | 上传解析、段落与标题路径、段落选区、段落引用 | 4/4 |
| 预估 | 预估契约字段完整 | 1/1 |
| 越权/校验 | 40300×3、40001×3、未知动作 | 7/7 |
| 准备项 | 项目与 PDF 文献准备 | 1/1 |

### 4.2 回归脚本

| 脚本 | 覆盖 | 结果 |
|---|---|---|
| `check-auth.ps1` | 401/40101/40001、令牌轮换、登出失效 | 11/11 |
| `check-project.ps1` | 项目 CRUD、版本冲突 40901、级联删除、越权隔离 | 15/15 |
| `check-assistant.ps1` | SSE 增量、引用校验与编造丢弃、工具留痕、停止/重连、写确认、越权 | 22/22 |

### 4.3 构建与服务

- `mvn clean package -DskipTests` 通过，产物 `backend/target/research-os-0.1.0-SNAPSHOT.jar`。
- `npm run typecheck` / `npm run build` 通过。
- 服务：后端 `http://localhost:8080`、前端 `http://localhost:5173`；启动需 `dangerouslyDisableSandbox`（PDFBox 缓存目录限制）。

## 5. 安全与隔离核查

| 项 | 结论 |
|---|---|
| 密钥 | AES-256-GCM 密文入库；接口/日志/审计均不含明文，仅返回掩码 |
| 主密钥 | 仅环境变量 `APP_SECRET_KEY`，未写入代码与仓库 |
| 项目隔离 | 文档动作、术语、翻译、段落、链接接口均校验 `project_id` + `user_id`，越权 40300 |
| 计费 | BYOK 不扣平台额度只记用量；平台模型按次扣减，不足 42212 |
| 引用 | 五条校验保留；DOCX 段落引用复用同一校验链 |
| 写操作 | 仍保持「先确认后落库」，未引入静默写入 |

## 6. 已知限制与遗留

| 项 | 现状 | 建议 |
|---|---|---|
| 平台模型单价 | 默认 0（`MODEL_INPUT_PRICE_MICROS` / `MODEL_OUTPUT_PRICE_MICROS`） | 上线前按实际计费配置 |
| 预算阈值 | 默认 8000 token（`AGENT_USAGE_THRESHOLD_TOKENS`） | 可按用户档位调整；42210 已由单测覆盖，e2e 受夹具长度限制未触发 |
| 离线模式 | `provider=mock` 时翻译/回答为占位内容并标注「离线模拟」 | 接入真实模型 Key 后再做质量验收 |
| 链接导入文献库 | 仅归档与展示，导入动作列为 P1 | 后续实现导入去重与元数据补全 |
| 平台价格管理端 | 仅配置默认值 | P1 提供管理界面 |
| 多模型联动 | 仅保留接口与配置位 | 后续按需落地路由/交叉验证 |
| DOCX 能力 | 不做分页、表格、批注、修订追踪 | 属规格明确不做的范围 |

## 7. 复现步骤

```powershell
# 1. 启动后端（仓库根，自动加载 .env.local 并做健康检查）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1

# 2. 全链路验收
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-agent.ps1

# 3. 存量回归
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-auth.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-project.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-assistant.ps1
```

## 8. 增量更新：市场式模型添加与快速切换（2026-12-10）

在 P0 基线之上补充"配置一次、多处复用、一键切换"的模型管理体验，不改动既有 BYOK 契约与计费分流。

| 项 | 内容 |
|---|---|
| 共享弹窗 | `components/model/ModelProfileDialog.vue`：API 格式、请求地址（含「完整 URL」开关）、API 密钥、模型 ID、展示名称、高级配置（单价 / 设为默认）、连通性测试提示；AI 设置页与对话页共用 |
| 切换面板 | `components/model/ModelPicker.vue`：平台默认 + 自有模型（默认 / BYOK 标识、条目过多时可搜索），底部「＋ 添加模型」「管理模型」 |
| 对话页 | 选择器移到输入区左下角；新建成功后自动刷新并切换到新模型；头部旧下拉与「API 密钥」按钮已移除 |
| 设置页 | 删除内联表单与提交逻辑，改为复用同一弹窗，入口统一挂 `model.add` |
| 后端 | `BailianModelClient` 支持「完整 URL」：地址以 `/chat/completions` 结尾时原样使用，否则自动补齐 |
| 契约 | `POST /api/v1/ai/model-profiles/{id}/demo` 保持"服务端用密文 Key 真实调用、只回回答与耗时" |

验收证据：`npm run typecheck` / `npm run build` 通过；`check-agent.ps1` 38/38 通过（含调用演示）；完整 URL 档案创建 → 列表 → 删除链路验证通过；后端 8080 与前端 5173 均重启后服务正常。

## 9. 验收意见

S0–S8 交付内容与规格一致：混合编排、工具白名单、四类文档动作、模型切换与 BYOK、术语重述、用量预估与分档、项目隔离与引用可追溯均已落地并可复现验证；S8 增量的市场式模型添加与快速切换不改动既有 BYOK 契约与计费分流。建议按 P0 验收通过，进入 P1 需求排期（链接导入、价格管理端、多模型联动）。
