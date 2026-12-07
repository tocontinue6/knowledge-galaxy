# AI Research OS —— MVP 验收总结报告

| 项 | 内容 |
|---|---|
| 报告版本 | v1.0 |
| 验收日期 | 2026-12-06 |
| 验收范围 | MVP 切片 0–10（PRD V2.0 §13 验收项） |
| 验收结论 | **通过**（自动化自检与浏览器实测均通过，存在已登记的 MVP 级限制） |
| 依据文档 | [MVP_PLAN.md](./MVP_PLAN.md)（附录 A–K 逐片记录）、[AI_Research_OS_PRD_V2.0.md](../AI_Research_OS_PRD_V2.0.md) |

---

## 1. 验收结论摘要

MVP 的完整业务闭环已打通并完成验收：

```
注册登录 → 创建项目 → 上传 PDF → 异步解析（页码/章节/分块）
        → AI 结构化摘要 → 提取候选知识 → 用户审核 → 知识进入检索范围
        → 用户提问 → Agent 意图路由与工具调用 → RAG 双路检索
        → 流式回答 → 引用五条校验 → 引用跳转原文 → 保存为知识
```

- 后端 8080、前端 5173 均以新构建产物运行，健康检查 `UP`。
- 最终自检脚本 25 项全部 PASS；切片 8 检索 17 项、切片 9 对话 22 项回归全部 PASS。
- 前端生产构建成功（1967 modules），后端 jar 可独立启动。
- prod profile 验证：`/v3/api-docs` 返回 404、未加载演示数据、健康检查正常。
- 浏览器实测：检索调试面板、三栏对话与引用跳转、Agent 工具面板、设置四页、管理员审计面板均正常，0 console error。

---

## 2. 验收环境与范围

### 2.1 技术基线

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.1.3、Java 17.0.20.1、MyBatis-Plus 3.5.19（boot4 starter）、Flyway、springdoc 3.2.1、JJWT 0.13、PDFBox 3.0.8 |
| 数据 | MySQL 8.0.46（19 张表）、Redis 7（刷新令牌、黑名单、限流、缓存） |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3.8、Element Plus 2.14.9、Pinia、pdfjs-dist 4.10.38 |
| 模型 | 阿里云百炼 OpenAI 兼容端点；当前 `MODEL_PROVIDER=mock` 离线运行，真实客户端已接线 |
| 部署形态 | 模块化单体 + 进程内异步 Worker/Agent 线程池 |

### 2.2 验收角色与账号

| 角色 | 账号 | 覆盖场景 |
|---|---|---|
| 未登录 | — | 401 统一响应、受限接口拦截 |
| 普通用户 | `demo@research.local` | 全部业务闭环、跨用户越权验证 |
| 系统管理员 | `admin@research.local` | 审计日志查询、跨项目只读诊断 |

> 演示口令仅在本地种子数据与启动日志中出现，不在本报告记录；生产环境不加载演示数据。

### 2.3 验收数据

- 夹具：`database/test-fixtures/{sample.pdf,notext.pdf,corrupt.pdf,note.txt}`（3 页可解析 PDF、无文本层 PDF、损坏 PDF、非 PDF）。
- 演示项目/文献/知识由验收脚本现场创建，覆盖空项目、跨项目、待审核/已审核等边界。

---

## 3. 交付清单（按纵向切片）

| 切片 | 交付内容 | Gate 记录 |
|---|---|---|
| 0 | Boot 4.1 骨架、19 表迁移、Redis/Flyway/MP 连通、统一响应与异常 | 附录 A |
| 1 | 注册/登录/刷新/登出、JWT + 刷新令牌轮换、黑名单 | 附录 B |
| 2 | 项目 CRUD/归档/级联软删、仪表盘计数、项目守卫 | 附录 C |
| 3 | 文件上传与去重、文件夹树、异步任务中心、失败重试 | 附录 D |
| 4 | PDF 解析（页码/元数据/章节/分块）、阅读器与目录 | 附录 E |
| 5 | 文献中心（项目内/全局/关联/收藏/阅读进度） | 附录 F |
| 6 | 模型适配与降级、结构化摘要与版本、多文献比较 | 附录 G |
| 7 | 候选知识抽取、审核（通过/驳回留痕）、来源证据 | 附录 H |
| 8 | RAG：Embedding、向量 BLOB、FULLTEXT/LIKE、双路召回与重排 | 附录 I |
| 9 | 会话、Agent 10 工具、SSE 流式、引用五条校验、停止/重生成/确认写操作 | 附录 J |
| 10 | 设置四页、审计日志、限流、i18n、prod 收口、端到端验收 | 附录 K |

---

## 4. PRD §13 验收项映射

| PRD 验收项 | 覆盖切片 | 结果 | 主要证据 |
|---|---|---|---|
| 注册、登录、退出 | 1 | 通过 | `check-auth.ps1`；刷新令牌一次性轮换、登出拉黑 |
| 创建/编辑/归档/删除项目 | 2 | 通过 | `check-project.ps1`；级联软删与版本冲突 |
| 未授权不能访问项目资料 | 2/3/4/5 | 通过 | 跨用户/跨项目用例全部 `40300`；检索跨项目 `leaked=0` |
| 上传 PDF 并保存元数据 | 3 | 通过 | `check-file.ps1`；3 页 PDF 成功、非 PDF 拒绝 |
| 查看处理状态与失败原因 | 3 | 通过 | 损坏 PDF `FAILED` + 可读原因；任务中心可查 |
| 失败任务可重试 | 3 | 通过 | 重试计数 +1，失败可复现 |
| PDF 正常显示、页码与文本对应 | 4 | 通过 | 阅读器实测；页码统一 PDF 物理页 |
| 生成结构化摘要、提取方法/结果/局限 | 6 | 通过 | 九字段 + 证据来源 ≥3；版本递增 |
| 分析结果关联证据、无法确认明确标记 | 6 | 通过 | `PARTIAL` 降级与证据字段 |
| AI 生成候选知识、默认待审核 | 7 | 通过 | `PENDING` + `source_type=AI_EXTRACTED` |
| 用户可确认/驳回、知识可追溯来源 | 7 | 通过 | 审核留痕；来源可跳阅读器页码 |
| 已确认知识可检索 | 8 | 通过 | `APPROVED` 命中、`PENDING` 不参与 |
| 创建会话、发送问题、检索项目资料 | 9 | 通过 | 会话/消息/Agent Run 落库，工具留痕 |
| 流式回答、展示有效引用、引用定位原文 | 9 | 通过 | SSE 增量；浏览器点击引用跳 `/literature/16/read?page=1` |
| 无证据时明确说明资料不足 | 9 | 通过 | 空项目回答包含「资料不足」，引用 0 条 |
| Agent 识别任务类型、只调授权工具 | 9 | 通过 | 意图路由 + 7 次工具调用留痕 |
| 记录执行状态与工具调用、失败记录原因 | 9 | 通过 | `biz_agent_run` / `biz_agent_tool_call` |
| 重要写操作需确认、不得绕过项目权限 | 9 | 通过 | `WAITING_USER_CONFIRMATION` 确认后知识 +1；越权 `40300` |

---

## 5. 自动化验收证据

### 5.1 自检脚本矩阵

| 脚本 | 覆盖内容 | 结果 |
|---|---|---|
| `scripts/check-auth.ps1` | 认证闭环、令牌轮换、登出 | 通过 |
| `scripts/check-project.ps1` | 项目 CRUD、级联删除、越权 | 通过 |
| `scripts/check-file.ps1` | 上传/去重/解析/重试/下载 | 通过 |
| `scripts/check-literature.ps1` | 文献中心、关联、收藏、阅读进度 | 通过 |
| `scripts/check-library.ps1` | 全局文献与孤儿修复 | 通过 |
| `scripts/check-analysis.ps1` | 摘要字段与版本、比较与排除 | 通过 |
| `scripts/check-knowledge.ps1` | 抽取、审核、来源、筛选 | 通过 |
| `scripts/check-retrieval.ps1` | 双路召回、项目隔离、降级、字段 | 17 项 PASS |
| `scripts/check-assistant.ps1` | 流式、引用、工具、停止、重连、确认 | 22 项 PASS |
| `scripts/check-final.ps1` | 设置、审计、限流、i18n、三角色 E2E | 25 项 PASS |

### 5.2 关键量化结果

| 指标 | 结果 |
|---|---|
| 检索耗时（演示数据，5 次） | 平均 11.8 ms，最大 16 ms |
| 最终自检 | 25/25 PASS |
| 对话回归 | 22/22 PASS |
| 对话回答 | SSE 增量 174 字，引用 3 条（伪造引用被丢弃） |
| 工具调用 | 单次运行 7 个工具，含名称与耗时 |
| 断线重连 | 重放 28 个事件，恢复完整正文 |
| 前端构建 | 1967 modules，33.35 s |
| prod 实例 | 健康 `UP`；`/v3/api-docs` = 404；未加载种子数据 |

### 5.3 浏览器实测

| 场景 | 结果 |
|---|---|
| 检索调试面板（dev） | `Abstract` 命中 3 条，模式「双路召回」，0 console error |
| 三栏对话 | 流式回答、引用 2 条、点击跳 `/literature/16/read?page=1` |
| Agent 面板 | 7 个工具名称与耗时（22–63 ms） |
| 设置页（普通用户） | 账户/AI/数据三页数据正确，0 console error |
| 审计面板（管理员） | 11 条记录，支持用户/资源/日期筛选 |

---

## 6. 安全与数据边界

| 项目 | 实现 |
|---|---|
| 认证 | JWT HS256；刷新令牌一次性轮换；登出访问令牌进 Redis 黑名单 |
| 项目隔离 | 所有业务查询经 `ProjectAccessGuard`；检索 SQL 强制 `JOIN biz_project_paper` 且带 `project_id` |
| 数据边界 | 候选知识 `PENDING` 不进检索；仅 `APPROVED` 参与 RAG |
| 引用可信 | 项目归属、分块存在、页码范围、证据子串、相关度阈值五条校验，伪造引用丢弃 |
| 写操作 | Agent 写工具进入 `WAITING_USER_CONFIRMATION`，用户确认后才落库 |
| 审计 | 登录、项目、知识审核、对话、设置等关键动作写入 `sys_operation_log`，仅 ADMIN 可查 |
| 限流 | 登录 30/分/IP、注册 10/分/IP、发消息 30/分/用户；Redis 故障时放行并告警 |
| 密钥 | `MODEL_API_KEY` 仅服务端环境变量；设置页只读展示，永不下发 |
| 生产收口 | prod 关闭 Swagger、不加载演示数据、日志降为 INFO |

---

## 7. 已知限制与改进建议

| # | 限制 | 影响 | 建议 |
|---|---|---|---|
| 1 | 当前 `MODEL_PROVIDER=mock`，未接真实 Key | 回答为离线模板内容 | 配置百炼 Key 后无需改代码；补充真实模型回归样例 |
| 2 | 向量检索为应用层暴力扫描 | 超 5 万 chunk 性能下降 | 以 `VectorStore` 为边界切 Qdrant |
| 3 | SSE 事件缓冲与取消标记为单实例内存 | 多实例部署不可用 | 改 Redis Stream/PubSub，状态以数据库为准 |
| 4 | 数据导出为占位统计 | 不能下载真实数据包 | 增加异步导出任务与压缩包下载 |
| 5 | 改密不吊销其他设备令牌 | 旧会话仍有效 | 引入用户级令牌版本并强制下线 |
| 6 | 限流为固定窗口 | 边界瞬间可能突刺 | 改滑动窗口或网关限流 |
| 7 | 审计日志无归档策略 | 长期增长 | 按时间分区/冷存储 |
| 8 | 知识图谱、科研小组、资源分享等未做 | 属 PRD 规划的 V1.5+ | 按 PRD 路线图迭代 |
| 9 | 窄屏隐藏右侧引用/Agent 面板 | 小屏看不到明细 | 补抽屉式交互 |

---

## 8. 运行与复验手册

### 8.1 启动

```powershell
# 后端（先构建）
cd backend
mvn -DskipTests package
cd ..
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1 -Foreground

# 前端
cd frontend
$env:VITE_USE_MOCK='false'
npm run dev -- --host 127.0.0.1 --port 5173
```

- 健康检查：`http://127.0.0.1:8080/actuator/health`
- Swagger（非 prod）：`http://127.0.0.1:8080/swagger-ui.html`
- 前端入口：`http://127.0.0.1:5173`

### 8.2 复验

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-final.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-retrieval.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-assistant.ps1
```

### 8.3 prod 启动

```powershell
java -jar backend/target/research-os-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

需先注入 `DB_PASSWORD`、`JWT_SECRET`、`MODEL_API_KEY` 等环境变量；prod 不加载演示数据、不暴露 Swagger。

---

## 9. 验收结论

MVP 的 11 个纵向切片全部交付，PRD §13 验收项逐条通过，核心链路端到端可用，安全隔离、引用可信与写操作确认均有自动化用例覆盖。

建议以当前版本作为 MVP 基线进入试用；真实模型接入与数据导出作为下一阶段优先事项，其余限制已登记在 [MVP_PLAN.md](./MVP_PLAN.md) 附录 K.4。

| 角色 | 姓名 | 结论 | 日期 |
|---|---|---|---|
| 开发自检 | — | 通过 | 2026-12-06 |
| 产品/需求评审 | — | 待签署 | — |
| 最终验收 | — | 待签署 | — |
