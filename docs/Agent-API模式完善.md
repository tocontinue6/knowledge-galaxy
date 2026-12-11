# Agent-API 模式完善（提示词手册）

> 用途：把「模型接入 / 切换 / 调用体验」的改进需求，拆成可直接投喂给 AI 的分模块提示词。
> 使用方式：每条提示词单独发送；先发 **P0 基线**，再按顺序发一个模块，收到方案确认后再允许改代码。
> 约束：一次只做一个模块；每个模块结束都跑 **P8 验收**，防止模型相关改动破坏引用与计费断言。

---

## 目录

- [0. 现状快照（喂给 AI 的事实）](#0-现状快照喂给-ai-的事实)
- [1. 市场对标速览](#1-市场对标速览)
- [2. 使用方法与顺序](#2-使用方法与顺序)
- [3. 通用约束清单](#3-通用约束清单)
- [4. 提示词](#4-提示词)
  - [P0 基线提示词](#p0-基线提示词每次先发这条)
  - [P1 输入区模型切换面板](#p1-输入区模型切换面板对标-chatgpt--豆包)
  - [P2 自定义模型弹窗](#p2-自定义模型弹窗对标-cherry-studio--openrouter)
  - [P3 模型档案管理页](#p3-模型档案管理页对标供应商管理后台)
  - [P4 调用体验与容错](#p4-调用体验与容错对标-cursor-的回退与错误提示)
  - [P5 会话与账号偏好](#p5-会话与账号偏好)
  - [P6 商业化与用量](#p6-商业化与用量对标豆包通义poe)
  - [P7 可观测性与质量](#p7-可观测性与质量)
  - [P8 通用验收提示词](#p8-通用验收提示词每个模块做完发这条)
  - [P9 演示模式与真实模式切换](#p9-演示模式与真实模式切换含自动解除)
  - [P10 新建 Key 后全局生效](#p10-新建-key-后全局生效统一模型解析)
- [5. 补充验收断言](#5-补充验收断言追加到-p8)

---

## 0. 现状快照（喂给 AI 的事实）

技术栈：Vue3 + TypeScript + Element Plus + Vite（5173）；Spring Boot 4 + MyBatis-Plus + MySQL + Flyway（8080）。

后端已有能力：

- 包 `com.researchos.model`：`ModelProfileController` / `ModelProfileService` / `ModelClientFactory` / `ModelClientConfig` / `BailianModelClient` / `MockModelClient`。
- 表 `biz_model_profile`：`name / provider / baseUrl / modelName / embeddingModelName / embeddingDim / useForEmbedding / isDefault / status / apiKeyCipher / apiKeyMask / 价格字段`。
- 接口：
  - `GET/POST /api/v1/ai/model-profiles`
  - `PUT/DELETE /api/v1/ai/model-profiles/{id}`
  - `POST /api/v1/ai/model-profiles/{id}/test`（连通性）
  - `POST /api/v1/ai/model-profiles/{id}/demo`（真实调用演示）
  - `POST /api/v1/ai/model-profiles/{id}/default`、`POST /api/v1/ai/model-profiles/default/clear`
  - `POST /api/v1/ai/model-profiles/{id}/rebuild-vectors`
- 调用入口：
  - 对话：`SendMessageRequest.modelProfileId`（为空走平台默认）
  - 文档动作：`DocumentActionRequest.modelProfileId`（选区提问 / 总结 / 收集链接）
  - 翻译：`DocumentTranslationService` 接收 `modelProfileId` 并写入译文快照
  - 运行详情返回 `usage{billSource, modelName, promptTokens, completionTokens, costMicros}`
- 平台级开关：`MODEL_PROVIDER=mock|bailian|deepseek`（环境变量，启动时装配客户端）。
- 向量来源：`EmbeddingClientResolver` 按用户的 `useForEmbedding` 档案解析，未设置则平台默认。

前端已有能力：

- `src/components/model/ModelPicker.vue`：输入区模型面板（平台默认 + 自有档案、默认/BYOK/向量标签、搜索、设为默认 ★、添加/管理）。
- `src/components/model/ModelProfileDialog.vue`：新增/编辑弹窗（API 格式、请求地址 + 完整 URL、密钥、模型 ID、展示名、高级配置、向量配置）。
- `src/views/settings/AiSettingsView.vue`：平台模型信息、调用演示、BYOK 档案表格（测试/编辑/删除/重建向量）。
- `src/views/assistant/components/ChatWorkspace.vue`：对话页（模型选择、用量徽章、停止生成、引用面板）。
- `src/config/features.ts`：`data-feature` 功能标记登记表。

已知不足：

- 各入口各自传 `modelProfileId`，缺少统一的「当前用户生效模型」。
- 没有用户级「演示模式 / 真实调用」开关；新增真实档案不会自动解除离线。
- 模型面板缺少能力标签、健康状态、最近使用、键盘操作。
- 调用失败提示笼统，没有错误映射、重试与自动回退。
- 缺少模型目录、倍率、用量账单与调用可观测数据。

---

## 1. 市场对标速览

| 产品 | 页面布局 | 功能细节 | 商业模式 |
|---|---|---|---|
| ChatGPT | 顶部模型下拉，分「自动 / 旗舰 / 快速」组 | 模型说明、能力提示、切换即生效 | 订阅分层 |
| Claude | 极简模型选择器 | 显示上下文与用量限制 | 订阅 |
| Cursor | 模型列表带上下文长度、延迟、价格倍率、「Auto」路由 | 失败自动回退、模型健康状态 | 订阅 + 用量转售 |
| OpenRouter | 模型目录页 | 按 token 定价、供应商路由/回退、限流提示、能力标签 | 按量抽成 |
| Poe | Bot 市场 + 点数 | 免费/付费模型分层、积分消耗 | 积分订阅 |
| 豆包 / 通义 | 输入区模型面板 + 能力侧栏 | 免费额度、倍率、限时免费、图片理解/推理/长上下文标签 | 免费引流 + 套餐 |
| Cherry Studio / LobeChat | 设置页「供应商 → 模型」两栏 | 供应商预设一键填充、健康检查、批量测试、模型列表拉取 | 开源 / BYOK |
| Coze / Dify | 凭证与模型配置中心 | 密钥托管、接入校验、用量统计 | 平台订阅 |

---

## 2. 使用方法与顺序

1. 每次发送 **P0 + 一个模块**（例如 `P0 + P2`），不要一次投喂全部。
2. 提示词里已要求「先给方案，确认后再改代码」，请坚持这一点。
3. 推荐实施顺序：

```text
P0 → P10（统一模型解析，地基）
   → P2（弹窗 / 供应商模板）
   → P9（演示模式开关，依赖统一解析）
   → P1（切换面板）
   → P3（档案管理页）
   → P4（容错与回退）
   → P5（会话/项目偏好）
   → P7（可观测）
   → P6（商业化与用量，改动最大）
```

4. 每个模块结束运行 **P8**，并追加第 5 节的补充断言。
5. 涉及新增数据库字段时，明确要求：新增 Flyway 迁移、不改历史脚本、同步 `.env.example` 与 `.trae/rules/规则.md` §11 变更登记。

---

## 3. 通用约束清单

```text
硬性约束（任何模块都必须遵守）：
1. 先输出「方案 + 改动文件 + 影响面」，用户确认后再改代码；一次只做一个模块。
2. 不改既有接口契约与错误码语义；新增字段/接口必须向后兼容。
3. 新增前端入口必须带 data-feature，并在 frontend/src/config/features.ts 登记。
4. 密钥只加密存储、接口只回掩码；日志与响应禁止出现明文 Key。
5. 数据库变更只新增 Flyway 迁移（V{n}__snake_case.sql），禁止修改历史脚本。
6. 完成后必须通过：
   - cd frontend && npm run typecheck && npm run build
   - cd backend && mvn -q compile（必要时 mvn -q -DskipTests package）
7. 文案与注释用中文，风格与现有代码一致；不引入新框架或重复实现。
8. 输出格式：改动清单 → 关键实现说明 → 验证命令与结果 → 未覆盖项与风险。
```

---

## 4. 提示词

### P0 基线提示词（每次先发这条）

```text
你是本仓库的资深全栈工程师。项目：Knowledge Galaxy 科研知识平台。
技术栈：Vue3 + TypeScript + Element Plus + Vite（5173）；Spring Boot 4 + MyBatis-Plus + MySQL + Flyway（8080）。
本次只优化「模型接入 / 切换 / 调用体验」，不改科研业务规则。

现状（实施前必须读代码核对）：
- 后端：com.researchos.model 下 ModelProfileController/Service/ModelClientFactory/ModelClientConfig；表 biz_model_profile。
- 已有接口：GET/POST /api/v1/ai/model-profiles；PUT/DELETE /{id}；POST /{id}/test；POST /{id}/demo；POST /{id}/default；POST /default/clear；POST /{id}/rebuild-vectors；发消息 body 支持 modelProfileId；运行详情返回 usage{billSource,modelName,promptTokens,completionTokens,costMicros}。
- 前端：src/components/model/ModelPicker.vue（输入区切换面板）、ModelProfileDialog.vue（新增/编辑弹窗）、src/views/settings/AiSettingsView.vue（设置页）、src/views/assistant/components/ChatWorkspace.vue（对话页）；功能标记统一登记 src/config/features.ts。

硬性约束：
1. 先输出「方案 + 改动文件 + 影响面」，我确认后再改代码；一次只做一个模块。
2. 不改既有接口契约与错误码语义；新增字段/接口必须向后兼容。
3. 新增前端入口必须带 data-feature 并在 features.ts 登记。
4. 密钥只加密存储、接口只回掩码；日志和响应禁止出现明文。
5. 完成后必须通过：cd frontend && npm run typecheck && npm run build；cd backend && mvn -q compile。
6. 代码注释与文案用中文，风格与现有代码一致，不引入新框架。
输出格式：改动清单 → 关键实现说明 → 验证命令与结果 → 未覆盖项与风险。
```

---

### P1 输入区模型切换面板（对标 ChatGPT / 豆包）

```text
在现有 ModelPicker.vue 上迭代，不改后端契约（仅复用现有 profiles 数据；如确需新字段，先列方案）。

目标：把当前"平铺列表"升级为市场常见的分组式模型面板。
要求：
1. 分组展示：「平台模型」与「我的模型」两组，组标题右侧显示数量；平台模型置顶并带"由平台提供、不扣个人额度"说明。
2. 模型项信息层级：
   - 主行：名称 + 标签（默认 / BYOK / 向量 / 限时免费 或 免费额度）
   - 副行：模型 ID（等宽小字）+ 可选能力标签（推理 / 视觉 / 长上下文）
   - 右侧：当前选中 ✓；悬停出现「设为默认 ★」「测试」「编辑」三个快捷操作。
3. 搜索常驻（不再只在 >6 条时出现），支持按名称 / 模型 ID / 供应商过滤；无结果给空态提示与「添加模型」按钮。
4. 最近使用：记录最近 3 个选择并置顶（localStorage 即可，key 带用户 id），与"默认"并存不冲突。
5. 健康与延迟：若档案有 lastTestedAt 或最近一次调用延迟，显示状态点 + "123ms"；无数据显示"未测试"。
6. 交互：↑↓ 移动、Enter 选中、Esc 关闭；切换后提示"已切换，下一次提问生效（历史上下文将重发）"；生成中切换要先弹确认。
7. 三态齐全：加载中、加载失败（可重试）、空列表引导。
8. 面板宽度 320–360px，最大高度 60vh，列表可滚动；移动端 320px 以下自适应。
验收：键盘可完成全部操作；切换/设默认/添加/管理四条路径都可用；npm run typecheck 与 build 通过。
```

---

### P2 自定义模型弹窗（对标 Cherry Studio / OpenRouter）

```text
在现有 ModelProfileDialog.vue 与后端 ModelProfileRequest 基础上迭代（先列新增字段方案）。

目标：降低配置门槛，让非技术用户 1 分钟内接好一个供应商。
要求：
1. 供应商模板选择（顶部下拉或分段控件）：OpenAI / DeepSeek / 阿里云百炼 / 智谱 / Moonshot / OpenRouter / 自定义。
   选中后自动填充：baseUrl、模型 ID 占位示例、是否需要 workspace/区域、推荐 max_tokens。
2. 模型 ID 支持「拉取列表」：Key 与 baseUrl 有效时请求供应商的 /models（若提供），以下拉选择替代手填；失败给出可读原因并允许继续手填。
3. 能力与规格字段（可选填）：上下文长度（tokens）、输入/输出单价（微分/千 token）、能力标签（推理/视觉/工具调用/长上下文）。
4. 连通性测试升级：按钮点击后行内展示结果卡片——成功显示模型回显 + 延迟 + 建议保存；失败显示 HTTP 状态、供应商原始错误摘要（脱敏）、排查建议（Key/地域/模型 ID/额度）。
5. 保存策略开关：默认"测试通过才允许保存"可关闭；关闭时保存后列表标注"未验证"。
6. 表单校验：URL 协议、完整 URL 必须以 /chat/completions 结尾、新建必填 Key、名称唯一、向量来源必填向量模型名与 1–4096 维度。
7. 安全提示常驻："密钥仅加密存储、任何接口不回显；测试会真实消耗少量 token"。
8. 弹窗内不展示已保存密钥；编辑时 Key 留空表示不修改。
验收：7 种模板均可一键填充并保存；错误提示可指导用户自行修正；build 通过。
```

---

### P3 模型档案管理页（对标供应商管理后台）

```text
迭代 AiSettingsView.vue 的「个人 API 密钥（BYOK）」卡片与后端 ModelProfileService。

目标：把档案列表做成可运营的管理表格。
要求：
1. 列：名称 / 供应商 / 模型 ID / 状态（ACTIVE/DISABLED）/ 默认 / 向量 / 最近测试（时间+延迟）/ 操作。
2. 批量操作：勾选后「批量测试」（并发≤3，结果按失败优先排序）、「批量删除」（二次确认）。
3. 单行操作：测试、编辑、设为默认、重建向量、启用/停用、复制档案、删除。
4. 筛选与排序：按供应商、状态、是否默认、是否向量筛选；支持按最近测试时间排序。
5. 导入 / 导出：导出 JSON 不含密钥（仅 provider/baseUrl/modelName/价格/标签）；导入时逐条校验并展示失败行。
6. 空态：引导「添加第一个模型」+ 说明 BYOK 不扣平台积分。
7. 平台模型单独卡片置顶，只读，显示平台当前 provider/模型/是否降级。
8. 启用/停用需要后端支持（新增 status 切换接口或复用 PUT），停用档案不出现在切换面板。
验收：列表三态齐全；批量测试结果可读；导出文件不含任何密钥字段；回归 check-agent 通过。
```

---

### P4 调用体验与容错（对标 Cursor 的回退与错误提示）

```text
优化 Agent 调用链路的前端提示与后端容错（先给方案）。

要求：
1. 错误映射表（后端→用户可读文案+建议）：
   401/403 密钥无效或无权限；429 触发限流（建议稍后/换模型）；超时（建议重试或换更快的模型）；模型不存在（提示核对模型 ID）；上下文超限（提示切换长上下文模型或缩短输入）；额度不足 42212（引导充值或切 BYOK）。
2. 自动重试：网络错误/5xx 重试 1 次（指数退避 500ms）；429 不自动重试，直接提示。
3. 失败回退：可开关（默认关）——主模型失败时自动切平台默认重跑一次，消息上标注"已自动回退到平台模型"。
4. 首 token 超时提示（如 30s 未出首字显示"响应较慢，可停止或换模型"）；保留停止生成与重新生成。
5. 每次回答展示：模型名、耗时、tokens、费用（已有 usage，补齐 UI 展示）。
6. 可选：同一问题「对比模式」并发两个模型左右对照，需二次确认消耗。
验收：构造 401 / 超时 / 模型不存在三种场景，均出现可读提示且不产生脏数据；回归 check-assistant 通过。
```

---

### P5 会话与账号偏好

```text
在已有「账号默认模型」基础上补齐偏好体系。

要求：
1. 新会话自动使用账号默认模型；无默认时用平台默认（现状保持）。
2. 会话级「锁定模型」：会话设置里可固定模型，锁定后输入区切换需二次确认并提示影响。
3. 项目级默认模型（可选）：项目工作台可指定默认模型，优先级：会话锁定 > 项目默认 > 账号默认 > 平台默认。
4. 最近使用与默认分离：最近使用只影响面板排序，不改变默认。
5. 切换与恢复默认都要有 toast 与失败回滚（接口失败时恢复原选择）。
验收：四级优先级可验证；刷新后选择与默认一致；build 通过。
```

---

### P6 商业化与用量（对标豆包/通义/Poe）

```text
设计并实现「模型目录 + 倍率 + 用量账单」的最小闭环（先给数据模型与接口方案）。

要求：
1. 平台模型目录：管理员维护模型条目（模型 ID、展示名、能力标签、上下文长度、倍率或单价、是否限时免费）。
2. 用户侧展示：模型面板显示倍率 / 免费标签；选模型时提示本次预计消耗。
3. 用量页：按时间、项目、模型维度统计 tokens、费用、次数；区分平台额度与 BYOK。
4. 账单明细：每次运行一行（runId、模型、tokens、费用、billSource）。
5. 免费额度策略：每日/每月免费 token 池（可配置），用尽后提示升级或切 BYOK。
6. 管理端：倍率与价格修改需审计；不得在代码硬编码价格。
7. 明确不加：不做支付网关改造（已有支付宝可复用），不做复杂促销系统。
验收：倍率变化能反映到预估与账单；BYOK 不计费但记用量；导出 CSV 可用。
```

---

### P7 可观测性与质量

```text
为模型调用增加可观测能力（先给表结构与埋点方案）。

要求：
1. 调用日志：requestId/runId、userId、profileId、provider、modelName、latencyMs、status、prompt/completion tokens、errorCode、重试次数。
2. 管理看板：成功率、P95 延迟、错误 Top5、按模型调用量；支持按天筛选。
3. 用户侧"模型状态"：最近 24h 成功率与平均延迟（低样本量标注"样本不足"）。
4. 质量反馈：回答下方点赞/点踩，关联 runId 与模型，可导出。
5. 禁止记录提示词全文与用户输入全文（只记长度与哈希），避免隐私风险。
验收：日志不影响现有事务；看板数据与 check 脚本产生的调用对得上。
```

---

### P8 通用验收提示词（每个模块做完发这条）

```text
请对本次改动做验收并输出证据：
1. 构建：cd frontend && npm run typecheck && npm run build；cd backend && mvn -q -DskipTests package。
2. 后端重启：scripts/run-backend.ps1（先清理 8080），/actuator/health 必须 UP。
3. 回归：scripts/check-agent.ps1（38 项）、scripts/check-assistant.ps1（22 项）全绿。
4. 手工用例：
   - 无 Key（mock）下完整对话；
   - 真实 Key 下连通性测试、调用演示、BYOK 会话（额度不变）；
   - 切换模型后下一条生效；设为默认后新会话自动选中；恢复平台默认；
   - 删除/停用档案后不再出现在面板；
   - 错误场景（错 Key/不存在模型 ID）提示可读。
5. 输出：改动文件、接口变更、截图或接口返回摘要、未覆盖项、回滚方式。
任何一项失败请先修复再汇报，不要跳过。
```

---

### P9 演示模式与真实模式切换（含自动解除）

```text
在现有模型能力上增加「演示模式（离线）/ 真实调用」的用户级切换，先给方案再改代码。

背景与现状（先读代码核对）：
- 后端平台级开关是 MODEL_PROVIDER（环境变量），由 ModelClientConfig 在启动时决定 ModelClient；用户新增 BYOK 档案不会改变它。
- 前端 VITE_USE_MOCK 是构建期变量，不能作为运行时开关，禁止用它实现本需求。
- 现有模型档案已支持 isDefault（账号默认）与测试/演示接口。

需求：
1. 用户级偏好「演示模式」：
   - 存储：新增用户偏好（优先复用现有用户配置表；没有则新增 biz_user_ai_preference 或等价字段，需 Flyway 迁移，禁止改历史脚本）。
   - 行为：开启时，该用户的所有 Agent 调用强制使用离线 MockModelClient（即使选择了真实档案）；关闭时按所选模型真实调用。
   - 默认值：平台 provider=mock 时默认开启，否则默认关闭。
2. 前端入口：
   - 在模型切换面板顶部与 AI 设置页各放一个开关，带状态说明（当前：离线演示 / 真实调用）。
   - 开关使用 data-feature 标记并登记 features.ts。
3. 自动解除规则（关键）：
   - 新建或编辑档案后，若 provider 非 mock 且 Key 有效且连通性测试通过 → 自动关闭演示模式，并提示"已切换为真实调用"。
   - 若用户手动开启演示模式，则保持不变，不自动覆盖用户意图。
4. 状态可见性：
   - 输入区模型按钮旁显示「离线」小标签（演示模式开启时）。
   - 回答消息上标注本次实际使用的模式（离线/真实），避免用户误以为在烧真实 Key。
5. 计费与用量：
   - 演示模式不扣平台额度、不写真实费用；仍可记录 usage（标注 billSource=PLATFORM 但 modelName=mock）。
6. 禁止项：
   - 不允许在业务代码里读取 VITE_USE_MOCK 决定运行期行为；
   - 不允许把 MockModelClient 的选择散落到各业务 Service，必须统一在模型解析层。

验收：
- 开启演示模式后用真实档案提问，日志显示 mock 且额度不变；
- 关闭后同一档案真实调用；
- 新建真实档案并测试通过后，演示模式自动关闭且有提示；
- check-agent.ps1 / check-assistant.ps1 全绿；npm run build 与 mvn compile 通过。
输出：方案（含数据模型与接口）、改动文件、验证结果。
```

---

### P10 新建 Key 后全局生效（统一模型解析）

```text
目标：用户新建/启用一个模型后，当前账号下所有 Agent 功能（对话、选区提问、总结、翻译、收集链接、知识抽取、报告生成）都使用同一个"生效模型"，不再需要每个页面单独选择。

现状：
- 对话：SendMessageRequest.modelProfileId 可为空 → 平台默认；
- 文档动作：DocumentActionRequest.modelProfileId 透传给运行与翻译；
- 翻译：DocumentTranslationService 接收 modelProfileId 并写入译文快照；
- 其余任务（总结、收集链接、知识抽取）目前未显式解析用户偏好。
- 前端各入口各自传参，容易出现"某些入口仍用默认模型"。

要求：
1. 后端新增统一解析器 EffectiveModelResolver：
   优先级：会话锁定 > 项目默认 > 账号默认（isDefault 档案）> 平台默认。
   提供方法 resolve(userId, conversationId?, projectId?, overrideProfileId?)。
2. 改造所有入口：
   - 对话/重新生成：请求体 modelProfileId 视为 override，为空时走解析器；
   - 文档动作（选区/总结/链接）：同上；
   - 翻译：任务创建时写入 model_profile_id 快照，后续续译沿用；
   - 知识抽取、报告生成等后台任务：同样写入快照。
3. 任务与缓存一致性：
   - 总结/翻译/链接的缓存与幂等键需包含 model_profile_id；
   - 任务重试必须使用任务快照里的模型，不允许重新解析成另一个模型。
4. 前端：
   - 模型相关状态收敛到 Pinia store（profiles、默认模型、演示模式），新建/设默认后全局刷新；
   - 各入口不再硬编码 modelProfileId，统一从 store 读取当前会话/账号生效模型；
   - 切换后给出统一提示，并说明影响范围（下一次提问/新任务生效，进行中的任务不变）。
5. 新建第一个真实档案的引导：
   - 保存成功且测试通过后，弹窗询问"是否设为账号默认并立即用于所有新会话"，确认后调用现有 /{id}/default；
   - 已有会话在下次提问时使用新默认，并在界面上提示一次。
6. 兼容性：
   - 所有新增字段/接口向后兼容；未传参数的旧调用行为不变；
   - 不改变既有错误码语义。

验收：
- 新建档案并设为默认后，对话、选区提问、总结、翻译、收集链接、知识抽取六类调用在日志中显示同一 modelName 与 billSource；
- 任务重试使用快照模型，不受后续默认变更影响；
- 未设置默认时行为与现在完全一致；
- check-agent.ps1 / check-assistant.ps1 全绿，npm run build 通过。
输出：解析优先级说明、改动文件、验证证据、未覆盖项。
```

---

## 5. 补充验收断言（追加到 P8）

```text
补充断言：
1. 演示模式：开启 → 真实档案提问仍走 mock 且额度不变；新建真实档案测试通过 → 演示模式自动关闭。
2. 全局生效：设置账号默认后，六类 Agent 入口的调用日志 modelName 一致。
3. 任务快照：总结/翻译任务重试时使用创建时的模型，默认模型变更不影响进行中任务。
4. 回退兼容：不设置任何默认、不开启演示模式时，与改动前行为一致。
```

---

## 6. 版本记录

| 日期 | 内容 |
|---|---|
| 2026-12-11 | 初版：汇总 P0–P8 模型体验提示词，并补充 P9（演示模式切换）与 P10（全局生效） |
