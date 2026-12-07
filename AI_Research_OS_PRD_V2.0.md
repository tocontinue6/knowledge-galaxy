# AI Research OS 智能科研工作平台

## 产品需求与系统设计说明书（PRD + 系统架构设计）

**文档版本：** V2.0\
**产品形态：** Web 科研工作平台\
**技术栈：** Vue 3 + TypeScript + Spring Boot + MySQL\
**配套基础设施：** Redis、消息队列、对象存储、向量数据库、LLM /
Embedding 服务\
**文档用途：** 产品评审、技术评审、研发实施与测试验收

------------------------------------------------------------------------

# 1. 项目概述

## 1.0 项目成员
谭昊祯、钱佳彤

## 1.1 项目背景

科研人员通常需要在学术搜索引擎、PDF
阅读器、笔记工具、文件管理工具、表格软件和不同 AI
产品之间切换，完成文献检索、阅读、知识整理、研究问题分析和科研成果管理。这种工作方式容易造成资料分散、研究上下文断裂、知识难以复用、文献之间缺乏关联，以及
AI 回答缺少可验证证据等问题。

AI Research OS 旨在以科研项目为核心，将项目资料、文献、知识库、AI
对话和科研任务整合到统一工作空间，并通过 Agent 和 RAG
提供智能分析与证据检索能力。

## 1.2 产品定位

AI Research OS 是面向各学科科研人员的 AI
科研工作平台。用户以项目组织科研资料，在项目内完成文献管理、PDF 阅读、AI
文献分析、知识积累和基于项目资料的科研问答。

核心原则：

-   **项目驱动：** 科研资料围绕项目组织。
-   **知识驱动：** 文献内容转化为可检索、可追溯的结构化知识。
-   **Agent 驱动：** Agent 负责理解任务、选择工具和组织分析流程。
-   **证据驱动：** AI 结论尽量提供原文证据和页码。
-   **人机协作：** 重要写操作和自动提取知识由用户确认。

## 1.3 MVP 目标

1.  用户注册、登录和项目管理。
2.  项目文件上传、存储和管理。
3.  PDF 文献解析与在线阅读。
4.  文献元数据识别和结构化摘要。
5.  项目知识库及知识审核。
6.  基于项目资料的 RAG 检索。
7.  AI 科研问答和引用展示。
8.  Agent 基础调度与工具调用。
9.  异步任务状态管理、失败重试和日志追踪。

## 1.4 MVP 范围

**包含：** 用户与项目管理、文件管理、文献管理、PDF 阅读、文献解析、AI
文献分析、知识库、RAG、AI 对话、基础 Agent、任务管理。

**暂不包含：**
自动投稿、实验设备控制、无人值守真实实验、完整科研数据分析平台、复杂机构级协作、完整学术搜索引擎和高度自治的长期
Agent。

------------------------------------------------------------------------

# 2. 用户角色与业务模型

## 2.1 用户角色

### 普通科研用户

-   创建、编辑和管理个人项目。
-   上传和管理科研资料。
-   阅读文献并使用 AI 分析。
-   创建、审核和维护知识条目。
-   使用项目 AI 助手。
-   查看任务和 Agent 执行记录。

### 项目成员（后续版本）

-   查看被授权项目。
-   访问项目资料和知识库。
-   参与文献整理和项目 AI 对话。

### 系统管理员

-   用户和权限管理。
-   模型及 Agent 配置。
-   任务监控和系统运行监控。
-   审计日志管理。

MVP 至少实现普通用户和系统管理员两类角色。

## 2.2 核心业务实体

  实体              说明
  ----------------- ----------------
  User              用户
  Project           科研项目
  ProjectMember     项目成员
  File              项目文件
  Paper             文献元数据
  PaperPage         文献页文本
  PaperChunk        文献分块
  PaperSummary      文献结构化分析
  KnowledgeItem     知识条目
  KnowledgeSource   知识来源证据
  Conversation      AI 会话
  Message           会话消息
  Citation          回答引用
  AgentRun          Agent 执行记录
  Task              异步业务任务

## 2.3 核心关系

-   一个用户拥有多个项目。
-   一个项目包含多个文件、知识条目、会话和任务。
-   一篇文献可以通过 `project_papers` 关联多个项目。
-   一篇文献包含多个页面和文本分块。
-   一个知识条目可以关联多个来源证据。
-   一个会话包含多条消息。
-   一条 AI 消息可以包含多条引用。
-   一个 Agent Run 可以调用多个工具。
-   一个 Task 可以关联业务对象及 Agent Run。

## 2.4 项目隔离原则

项目是核心业务容器。项目内 AI
默认只检索当前项目中用户有权限访问的资料。跨项目检索必须由用户明确发起，并逐项目校验权限。所有文件下载、文献读取、知识检索和
Agent Tool 调用均须执行服务端权限检查。

------------------------------------------------------------------------

# 3. 信息架构与页面分级

页面采用三级结构：

-   **一级：** 全局业务模块。
-   **二级：** 业务工作区或列表。
-   **三级：** 详情、编辑、弹窗、抽屉和操作面板。

## 3.1 一级导航

  一级模块              路由            功能             优先级
  --------------------- --------------- ---------------- --------
  Dashboard 首页        `/dashboard`    全局科研概览     P0
  Projects 我的项目     `/projects`     项目管理         P0
  Literature 文献中心   `/literature`   全局文献管理     P1
  Knowledge 知识库      `/knowledge`    全局知识管理     P1
  Assistant 科研助手    `/assistant`    独立 AI 对话     P0
  Tasks 任务中心        `/tasks`        异步任务管理     P0
  Settings 系统设置     `/settings`     账户和系统配置   P1

## 3.2 二级、三级页面

### Dashboard

-   二级：科研概览、最近项目、最近文献、最近对话、待处理任务。
-   三级：创建项目弹窗、快捷 AI 面板、任务详情抽屉、文献详情跳转。

### Projects

-   二级：项目列表、项目工作台。
-   三级：创建/编辑/删除/归档项目弹窗。
-   项目工作台二级导航：项目概览、项目资料、项目文献、项目知识库、项目
    AI 对话、项目任务。
-   三级：文件上传弹窗、文件详情、文献详情、PDF
    阅读器、知识详情与审核、会话详情、Agent 任务详情。

### Literature

-   二级：全部文献、最近阅读、收藏文献、文献分类。
-   三级：文献详情、PDF 阅读器、元数据编辑、项目关联、AI
    总结、文献比较结果。

### Knowledge

-   二级：全部知识、按项目查看、按类型查看、待审核知识、知识来源。
-   三级：知识详情、知识编辑、来源文献、原文证据定位、知识审核、知识关联。

### Assistant

-   二级：新建对话、历史对话、项目 AI 对话、跨文献分析。
-   三级：对话详情、引用证据面板、Agent
    执行状态、保存知识、导出结果、重新生成。

### Tasks

-   二级：全部任务、运行中、已完成、失败任务。
-   三级：任务详情、执行日志、任务结果、失败原因、重试和取消。

### Settings

-   二级：账户、安全、AI 模型、数据管理、系统偏好。
-   三级：修改密码、模型参数、默认项目、数据导出、账户注销。

## 3.3 主要页面功能

### Dashboard

展示项目数、文献数、知识数、待处理任务、最近项目、最近阅读和最近对话。统计仅针对当前用户有权访问的数据。点击卡片进入对应详情。

### 项目列表

支持创建、搜索、筛选、编辑、归档和删除。项目名称必填。删除需二次确认，并按数据保留策略处理关联资料。

### 项目概览

展示项目名称、研究背景、研究目标、关键词、文件数、文献数、知识数、任务状态、最近文献和最近对话。提供上传资料、添加文献、新建对话等快捷入口。

### 项目资料

支持上传、文件夹管理、搜索、类型筛选、预览、下载、删除、重新解析和处理状态查看。显示上传、解析、OCR、索引等状态及失败原因。

### 项目文献

支持文献列表、搜索、筛选、添加、编辑元数据、解除项目关联、摘要查看、AI
分析、多文献比较、阅读状态、收藏和标签。

### PDF 阅读器

采用左侧目录、中间 PDF、右侧 AI
面板布局。支持翻页、缩放、页码跳转、文本搜索、目录导航、文本选择、高亮和笔记。选中文本后可解释、总结、翻译、分析方法或保存为知识。AI
引用应可跳转到对应页码。

### 项目知识库

支持知识搜索、类型和审核状态筛选、新建、编辑、删除、确认、驳回、查看来源和原文定位。AI
自动提取知识默认处于待审核状态，确认后才进入正式知识检索范围。

### AI 科研对话

采用左侧会话列表、中间对话区、右侧引用和 Agent
状态面板。支持新建会话、流式回答、停止生成、重新生成、复制、保存知识、查看引用、跳转原文和导出结果。

### 任务中心

支持查看任务状态、进度、执行日志、结果、失败原因、重试和取消。

------------------------------------------------------------------------

# 4. 核心业务流程

## 4.1 注册与登录

1.  用户进入登录或注册页面。
2.  输入邮箱和密码。
3.  前端执行格式校验。
4.  调用认证 API。
5.  后端查询用户并校验密码哈希。
6.  生成访问令牌和刷新令牌。
7.  返回用户信息及令牌。
8.  前端建立登录态并跳转 Dashboard。

异常：账户不存在、密码错误、账户禁用、令牌过期、网络异常。密码不得明文存储。

## 4.2 创建项目

1.  用户点击创建项目。
2.  填写名称、研究背景、研究目标、研究领域和关键词。
3.  前端校验并提交。
4.  后端校验身份和参数。
5.  写入 `projects`。
6.  初始化项目资料、文献、知识和任务业务空间。
7.  返回项目 ID 并进入项目工作台。

## 4.3 文件上传与解析

1.  用户在项目资料页选择 PDF。
2.  前端校验类型和大小。
3.  后端校验项目权限和文件内容。
4.  文件写入对象存储。
5.  MySQL 写入文件元数据。
6.  创建解析 Task，并通过消息队列投递。
7.  Worker 提取 PDF 文本和页码。
8.  判断是否需要 OCR。
9.  识别文献元数据和章节。
10. 生成文本 Chunk。
11. 保存页面、分块和文献元数据。
12. 调用 Embedding 模型并写入向量存储。
13. 创建摘要和知识提取任务。
14. 更新任务与文件状态。
15. 前端通过 SSE 或轮询展示处理进度。

文件状态建议：`UPLOADING`、`UPLOADED`、`PROCESSING`、`OCR_PROCESSING`、`INDEXING`、`COMPLETED`、`FAILED`。

异常包括格式不支持、超限、文件损坏、文本提取失败、OCR 失败、Embedding
失败和存储异常。失败记录必须保留错误原因，并支持受控重试。

## 4.4 文献解析与结构化分析

解析流水线：

`文件校验 → PDF 文本提取 → OCR（必要时）→ 页码映射 → 元数据识别 → 章节识别 → Chunk 切分 → 持久化 → Embedding → 向量索引 → AI 结构化摘要`

结构化摘要字段：

-   研究背景和研究问题。
-   研究目标。
-   理论基础。
-   研究方法和数据来源。
-   实验设计。
-   主要结果。
-   创新点。
-   局限性。
-   未来研究方向。

每个字段尽量保留来源页码和证据片段。模型推测不得伪装成原文事实。无法识别的元数据允许人工修改。

## 4.5 PDF 阅读与 AI 辅助

1.  用户打开文献。
2.  前端请求文献信息、PDF 访问地址和解析状态。
3.  后端校验权限并返回受控访问地址。
4.  用户阅读、搜索或选择文本。
5.  用户提交问题、选中文本、页码和文献上下文。
6.  后端构建上下文并路由到对应 Agent/Tool。
7.  Agent 调用文献分析或检索能力。
8.  模型生成回答。
9.  引用服务验证文献、Chunk 和页码。
10. 前端展示回答和证据。
11. 用户可保存为笔记或待审核知识。

## 4.6 知识库构建

知识来源：文献提取、用户手动创建、AI 对话保存、阅读笔记和文献比较结果。

1.  文献解析完成。
2.  Knowledge Agent 提取候选知识。
3.  生成知识类型、内容和证据。
4.  保存为 `PENDING`。
5.  用户查看内容及原文来源。
6.  用户编辑、确认或驳回。
7.  确认后变为 `APPROVED`。
8.  已确认知识进入项目 RAG 检索范围。

知识类型：`CONCEPT`、`METHOD`、`THEORY`、`FINDING`、`DATA`、`FORMULA`、`HYPOTHESIS`、`LIMITATION`、`QUESTION`、`NOTE`。

审核状态：`PENDING`、`APPROVED`、`REJECTED`、`ARCHIVED`。

## 4.7 AI 科研问答

1.  用户选择项目并输入问题。
2.  后端验证用户、项目和会话权限。
3.  保存用户消息并创建 Agent Run。
4.  Orchestrator 判断意图和任务类型。
5.  确定检索范围。
6.  调用关键词检索和向量检索。
7.  合并、去重和重排序候选片段。
8.  构建含来源信息的上下文。
9.  模型生成回答。
10. Citation Service 校验引用。
11. 保存 AI 消息和引用。
12. 通过 SSE 返回内容和状态。
13. 前端展示答案、引用和证据。

回答应区分事实、归纳和推测。无证据时明确说明资料不足；文献结论冲突时展示不同观点。

## 4.8 多文献比较

用户选择至少两篇文献并提交比较任务。后端校验项目权限，读取结构化摘要和证据，Literature
Agent
生成对比结果。比较维度包括研究问题、理论基础、方法、数据集、实验条件、结果、创新点、局限和未来方向。结果应保留各文献证据，不得将模型归纳伪装成原文表述。

------------------------------------------------------------------------

# 5. 前端设计（Vue）

## 5.1 技术栈

  技术                用途
  ------------------- ----------------
  Vue 3               前端框架
  TypeScript          类型系统
  Vite                构建工具
  Vue Router          路由
  Pinia               状态管理
  Element Plus        UI 组件
  Axios               HTTP 请求
  PDF.js              PDF 阅读
  ECharts             数据可视化
  Markdown 渲染组件   AI 回答展示
  SSE / WebSocket     实时状态和消息

## 5.2 目录结构

``` text
src/
├── api/
│   ├── auth.ts
│   ├── project.ts
│   ├── file.ts
│   ├── literature.ts
│   ├── knowledge.ts
│   ├── assistant.ts
│   └── task.ts
├── assets/
├── components/
│   ├── common/
│   ├── layout/
│   ├── ai/
│   ├── literature/
│   ├── knowledge/
│   └── pdf/
├── layouts/
│   ├── MainLayout.vue
│   ├── ProjectLayout.vue
│   └── AuthLayout.vue
├── router/
├── stores/
│   ├── user.ts
│   ├── project.ts
│   ├── conversation.ts
│   └── task.ts
├── views/
│   ├── dashboard/
│   ├── projects/
│   ├── literature/
│   ├── knowledge/
│   ├── assistant/
│   ├── tasks/
│   └── settings/
├── composables/
├── utils/
├── types/
└── main.ts
```

## 5.3 路由设计

``` text
/auth/login
/auth/register
/dashboard
/projects
/projects/:projectId
/projects/:projectId/files
/projects/:projectId/papers
/projects/:projectId/knowledge
/projects/:projectId/assistant
/projects/:projectId/tasks
/literature
/literature/:paperId
/literature/:paperId/read
/literature/compare
/knowledge
/knowledge/:knowledgeId
/assistant
/assistant/:conversationId
/tasks
/tasks/:taskId
/settings/profile
/settings/security
/settings/ai
/settings/data
```

## 5.4 核心组件

-   布局：`AppHeader`、`Sidebar`、`ProjectSelector`、`QuickAssistant`、`NotificationCenter`。
-   文献：`PaperCard`、`PaperTable`、`PDFViewer`、`PDFToolbar`、`PDFOutline`、`PaperSummaryPanel`、`CitationPanel`。
-   知识：`KnowledgeList`、`KnowledgeDetail`、`KnowledgeSourceList`、`KnowledgeReviewPanel`。
-   AI：`ChatWindow`、`ChatMessage`、`ChatInput`、`AgentExecutionPanel`、`CitationReference`、`SourceEvidencePanel`。

## 5.5 Pinia 状态

-   `UserStore`：当前用户、令牌、登录状态和权限。
-   `ProjectStore`：项目列表、当前项目和项目信息。
-   `ConversationStore`：当前会话、消息、生成状态和引用。
-   `TaskStore`：任务列表、任务状态和运行数量。

## 5.6 前端交互规范

1.  异步操作显示加载状态。
2.  上传显示进度。
3.  AI 回答支持流式展示。
4.  Agent 状态显示阶段和工具名称。
5.  失败状态展示可理解的错误和重试入口。
6.  删除操作二次确认。
7.  表单执行前后端双重校验。
8.  页面刷新后恢复合理的项目和会话上下文。
9.  引用点击后定位 PDF 对应页码。
10. 前端不承担最终权限判断。

------------------------------------------------------------------------

# 6. 后端设计（Spring Boot）

## 6.1 技术栈

  技术                         用途
  ---------------------------- ---------------------
  Java                         开发语言
  Spring Boot                  后端框架
  Spring Web                   REST API
  Spring Security              身份认证和授权
  JWT                          访问令牌
  MyBatis-Plus                 ORM / 数据访问
  MySQL                        业务数据库
  Redis                        缓存、状态和协调
  Spring Validation            参数校验
  Spring AI 或自建模型适配层   LLM、Embedding 调用
  MinIO / S3                   对象存储
  RabbitMQ 或 Redis Stream     异步消息
  SSE                          AI 流式输出
  OpenAPI / Swagger            API 文档

建议初期采用模块化单体架构，避免过早微服务化。

## 6.2 分层架构

``` text
Controller
    ↓
Application Service
    ↓
Domain Service
    ↓
Repository / Mapper
    ↓
MySQL / Redis / Object Storage
```

-   **Controller：** 接收请求、参数校验、身份认证、统一响应。
-   **Application Service：** 组织用例、事务边界、任务和 Agent 调度。
-   **Domain Service：** 实现项目、文献、知识、会话和引用业务规则。
-   **Repository：** 数据持久化和查询。
-   **Infrastructure：** 文件存储、消息队列、模型、OCR、向量库等适配。

Controller 不承载复杂业务逻辑。

## 6.3 后端模块

  模块           职责
  -------------- ----------------------
  auth           注册、登录、认证
  user           用户资料
  project        项目管理
  file           文件上传、下载、管理
  literature     文献管理和分析结果
  pdf            PDF 解析、页码和文本
  knowledge      知识条目和审核
  conversation   会话和消息
  agent          Agent 编排和执行
  retrieval      RAG 检索
  citation       引用与证据校验
  task           异步任务
  model          模型配置和适配
  notification   任务和系统通知

## 6.4 目录结构

``` text
com.researchos
├── common/
│   ├── result/
│   ├── exception/
│   ├── security/
│   ├── config/
│   └── util/
├── auth/
├── user/
├── project/
├── file/
├── literature/
├── pdf/
├── knowledge/
├── conversation/
├── agent/
├── retrieval/
├── citation/
├── task/
├── model/
└── notification/
```

每个业务模块可按
`controller/`、`application/`、`domain/`、`infrastructure/`、`mapper/`、`entity/`、`dto/`、`vo/`
划分。

## 6.5 API 规范

统一前缀：`/api/v1`。

普通响应：

``` json
{
  "code": 200,
  "message": "success",
  "data": {},
  "traceId": "request-trace-id"
}
```

分页响应：

``` json
{
  "code": 200,
  "message": "success",
  "data": {
    "records": [],
    "total": 100,
    "pageNum": 1,
    "pageSize": 20
  },
  "traceId": "request-trace-id"
}
```

建议错误码：

  错误码   含义
  -------- ----------------
  40000    请求参数错误
  40001    参数校验失败
  40100    未认证
  40300    无访问权限
  40400    资源不存在
  40900    业务冲突
  42900    请求过于频繁
  50000    系统异常
  50001    模型调用失败
  50002    文件处理失败
  50003    Agent 执行失败

## 6.6 核心 API 清单

### 认证

  方法   接口               说明
  ------ ------------------ ----------
  POST   `/auth/register`   注册
  POST   `/auth/login`      登录
  POST   `/auth/refresh`    刷新令牌
  POST   `/auth/logout`     退出
  GET    `/users/me`        当前用户

### 项目

  方法     接口                        说明
  -------- --------------------------- ----------
  POST     `/projects`                 创建项目
  GET      `/projects`                 项目列表
  GET      `/projects/{id}`            项目详情
  PUT      `/projects/{id}`            修改项目
  DELETE   `/projects/{id}`            删除项目
  GET      `/projects/{id}/overview`   项目概览

### 文件

  方法     接口                     说明
  -------- ------------------------ ----------
  POST     `/projects/{id}/files`   上传文件
  GET      `/projects/{id}/files`   文件列表
  GET      `/files/{id}`            文件详情
  GET      `/files/{id}/download`   下载文件
  DELETE   `/files/{id}`            删除文件
  POST     `/files/{id}/retry`      重新解析

### 文献

  方法   接口                      说明
  ------ ------------------------- --------------
  GET    `/projects/{id}/papers`   项目文献列表
  POST   `/projects/{id}/papers`   关联文献
  GET    `/papers/{id}`            文献详情
  PUT    `/papers/{id}`            修改文献
  GET    `/papers/{id}/summary`    文献摘要
  POST   `/papers/compare`         多文献比较
  GET    `/papers/{id}/analysis`   结构化分析

### 知识

  方法     接口                         说明
  -------- ---------------------------- ----------
  GET      `/projects/{id}/knowledge`   知识列表
  POST     `/projects/{id}/knowledge`   创建知识
  GET      `/knowledge/{id}`            知识详情
  PUT      `/knowledge/{id}`            编辑知识
  DELETE   `/knowledge/{id}`            删除知识
  POST     `/knowledge/{id}/approve`    确认知识
  POST     `/knowledge/{id}/reject`     驳回知识
  GET      `/knowledge/{id}/sources`    知识来源

### 会话与 Agent

  方法   接口                              说明
  ------ --------------------------------- -----------------
  POST   `/conversations`                  创建会话
  GET    `/conversations`                  会话列表
  GET    `/conversations/{id}`             会话详情
  GET    `/conversations/{id}/messages`    消息列表
  POST   `/conversations/{id}/messages`    发送消息
  POST   `/messages/{id}/regenerate`       重新生成
  POST   `/messages/{id}/save-knowledge`   保存为知识
  POST   `/agent/runs`                     创建 Agent 执行
  GET    `/agent/runs/{id}`                Agent 执行详情

### 任务

  方法   接口                   说明
  ------ ---------------------- ----------
  GET    `/tasks`               任务列表
  GET    `/tasks/{id}`          任务详情
  POST   `/tasks/{id}/retry`    重试任务
  POST   `/tasks/{id}/cancel`   取消任务

## 6.7 SSE 流式输出

建议消息创建接口启动执行，并通过独立 SSE 地址订阅：

-   `POST /api/v1/conversations/{id}/messages`
-   `GET /api/v1/agent/runs/{runId}/events`

事件类型：

-   `run_started`
-   `agent_status`
-   `tool_started`
-   `tool_completed`
-   `content_delta`
-   `citation`
-   `run_completed`
-   `run_failed`

任务执行必须独立于浏览器连接生命周期。客户端断线后可通过 `runId`
查询状态并恢复消息。不得向用户暴露模型内部思维链，只展示阶段、工具名称和可公开的执行摘要。

------------------------------------------------------------------------

# 7. MySQL 数据库设计

## 7.1 设计原则

1.  MySQL 保存业务元数据、结构化知识、会话和任务。
2.  文件原件存储在对象存储，不直接写入 MySQL BLOB。
3.  核心表包含创建时间、更新时间和必要的逻辑删除字段。
4.  项目数据保留 `project_id`，并在服务端校验数据归属。
5.  向量数据通过 `vector_id` 与业务记录关联。
6.  重要业务操作保留审计记录。
7.  删除采用逻辑删除和异步物理清理相结合的策略。

## 7.2 核心表结构建议

以下为逻辑字段设计，实际建表时应统一主键类型、字符集、时区、字段默认值和索引策略。

### users 用户表

  字段            类型           说明
  --------------- -------------- ------------
  id              BIGINT         主键
  email           VARCHAR(128)   邮箱，唯一
  password_hash   VARCHAR(255)   密码哈希
  nickname        VARCHAR(64)    昵称
  avatar          VARCHAR(512)   头像
  status          TINYINT        用户状态
  created_at      DATETIME       创建时间
  updated_at      DATETIME       更新时间

### projects 项目表

  字段                  类型           说明
  --------------------- -------------- ----------
  id                    BIGINT         主键
  user_id               BIGINT         所属用户
  name                  VARCHAR(255)   项目名称
  description           TEXT           项目描述
  research_background   TEXT           研究背景
  research_objective    TEXT           研究目标
  research_field        VARCHAR(255)   研究领域
  keywords              JSON           关键词
  status                TINYINT        项目状态
  deleted               TINYINT        逻辑删除
  created_at            DATETIME       创建时间
  updated_at            DATETIME       更新时间

### project_members 项目成员表（预留）

  字段         类型          说明
  ------------ ------------- ----------
  id           BIGINT        主键
  project_id   BIGINT        项目 ID
  user_id      BIGINT        用户 ID
  role         VARCHAR(32)   成员角色
  status       TINYINT       成员状态
  created_at   DATETIME      创建时间

### files 文件表

  字段             类型           说明
  ---------------- -------------- --------------
  id               BIGINT         主键
  project_id       BIGINT         所属项目
  user_id          BIGINT         上传用户
  file_name        VARCHAR(255)   原始文件名
  file_type        VARCHAR(32)    文件类型
  file_size        BIGINT         文件大小
  storage_key      VARCHAR(512)   对象存储 Key
  mime_type        VARCHAR(128)   MIME 类型
  process_status   VARCHAR(32)    处理状态
  error_message    TEXT           错误信息
  created_at       DATETIME       创建时间
  updated_at       DATETIME       更新时间

### papers 文献表

  字段               类型            说明
  ------------------ --------------- ------------
  id                 BIGINT          主键
  title              VARCHAR(1000)   标题
  doi                VARCHAR(255)    DOI
  abstract           MEDIUMTEXT      摘要
  authors            JSON            作者
  journal            VARCHAR(255)    期刊
  publication_year   INT             年份
  keywords           JSON            关键词
  language           VARCHAR(32)     语言
  file_id            BIGINT          关联文件
  metadata_status    VARCHAR(32)     元数据状态
  parse_status       VARCHAR(32)     解析状态
  created_at         DATETIME        创建时间
  updated_at         DATETIME        更新时间

### project_papers 项目文献关联表

  字段             类型          说明
  ---------------- ------------- ------------
  id               BIGINT        主键
  project_id       BIGINT        项目 ID
  paper_id         BIGINT        文献 ID
  reading_status   VARCHAR(32)   阅读状态
  tags             JSON          项目内标签
  created_at       DATETIME      创建时间

建议 `(project_id, paper_id)` 建唯一索引。

### paper_pages 文献页面表

  字段                类型          说明
  ------------------- ------------- ----------
  id                  BIGINT        主键
  paper_id            BIGINT        文献 ID
  page_number         INT           页码
  page_text           MEDIUMTEXT    页面文本
  extraction_method   VARCHAR(32)   提取方式
  created_at          DATETIME      创建时间

### paper_chunks 文献分块表

  字段           类型           说明
  -------------- -------------- -------------
  id             BIGINT         主键
  paper_id       BIGINT         文献 ID
  page_number    INT            页码
  section_name   VARCHAR(255)   章节
  chunk_index    INT            分块序号
  chunk_text     MEDIUMTEXT     分块文本
  token_count    INT            Token 数
  vector_id      VARCHAR(128)   向量记录 ID
  created_at     DATETIME       创建时间

### paper_summaries 文献摘要表

  字段           类型           说明
  -------------- -------------- ------------
  id             BIGINT         主键
  paper_id       BIGINT         文献 ID
  summary_type   VARCHAR(64)    摘要类型
  content        JSON           结构化摘要
  source_refs    JSON           来源证据
  model_name     VARCHAR(128)   模型名称
  version        INT            版本
  created_at     DATETIME       创建时间

### knowledge_items 知识条目表

  字段             类型           说明
  ---------------- -------------- ---------------
  id               BIGINT         主键
  project_id       BIGINT         项目 ID
  user_id          BIGINT         创建用户
  title            VARCHAR(500)   标题
  content          MEDIUMTEXT     内容
  knowledge_type   VARCHAR(64)    知识类型
  review_status    VARCHAR(32)    审核状态
  confidence       DECIMAL(5,4)   质量/置信评分
  created_by       VARCHAR(32)    创建来源
  created_at       DATETIME       创建时间
  updated_at       DATETIME       更新时间

### knowledge_sources 知识来源表

  字段            类型          说明
  --------------- ------------- ----------
  id              BIGINT        主键
  knowledge_id    BIGINT        知识 ID
  paper_id        BIGINT        来源文献
  chunk_id        BIGINT        来源分块
  page_number     INT           来源页码
  evidence_text   TEXT          证据内容
  source_type     VARCHAR(32)   来源类型
  created_at      DATETIME      创建时间

### conversations 会话表

  字段                类型           说明
  ------------------- -------------- -----------------
  id                  BIGINT         主键
  user_id             BIGINT         用户 ID
  project_id          BIGINT         项目 ID，可为空
  title               VARCHAR(255)   会话标题
  conversation_type   VARCHAR(32)    会话类型
  created_at          DATETIME       创建时间
  updated_at          DATETIME       更新时间

### messages 消息表

  字段              类型          说明
  ----------------- ------------- ---------------------------
  id                BIGINT        主键
  conversation_id   BIGINT        会话 ID
  role              VARCHAR(32)   USER / ASSISTANT / SYSTEM
  content           MEDIUMTEXT    消息内容
  status            VARCHAR(32)   消息状态
  agent_run_id      BIGINT        Agent 执行 ID
  created_at        DATETIME      创建时间

### citations 引用证据表

  字段              类型           说明
  ----------------- -------------- ------------
  id                BIGINT         主键
  message_id        BIGINT         消息 ID
  paper_id          BIGINT         文献 ID
  chunk_id          BIGINT         分块 ID
  page_number       INT            页码
  evidence_text     TEXT           证据文本
  relevance_score   DECIMAL(8,6)   相关性评分
  created_at        DATETIME       创建时间

### agent_runs Agent 执行表

  字段              类型          说明
  ----------------- ------------- ------------
  id                BIGINT        主键
  user_id           BIGINT        用户 ID
  project_id        BIGINT        项目 ID
  conversation_id   BIGINT        会话 ID
  agent_type        VARCHAR(64)   Agent 类型
  task_type         VARCHAR(64)   任务类型
  input_data        JSON          输入参数
  output_data       JSON          输出结果
  status            VARCHAR(32)   执行状态
  error_message     TEXT          错误信息
  started_at        DATETIME      开始时间
  finished_at       DATETIME      结束时间
  created_at        DATETIME      创建时间

### tasks 任务表

  字段            类型          说明
  --------------- ------------- --------------
  id              BIGINT        主键
  user_id         BIGINT        用户 ID
  project_id      BIGINT        项目 ID
  task_type       VARCHAR(64)   任务类型
  business_id     BIGINT        业务对象 ID
  status          VARCHAR(32)   任务状态
  progress        INT           进度
  retry_count     INT           已重试次数
  max_retry       INT           最大重试次数
  error_message   TEXT          错误信息
  result_data     JSON          结果摘要
  started_at      DATETIME      开始时间
  finished_at     DATETIME      结束时间
  created_at      DATETIME      创建时间

## 7.3 索引建议

-   `users(email)` 唯一索引。
-   `projects(user_id, status, deleted)`。
-   `files(project_id, process_status)`。
-   `project_papers(project_id, paper_id)` 唯一索引。
-   `paper_pages(paper_id, page_number)`。
-   `paper_chunks(paper_id, chunk_index)`。
-   `knowledge_items(project_id, review_status, knowledge_type)`。
-   `knowledge_sources(knowledge_id, paper_id)`。
-   `conversations(user_id, project_id, updated_at)`。
-   `messages(conversation_id, created_at)`。
-   `citations(message_id, paper_id)`。
-   `tasks(user_id, status, created_at)`。
-   `agent_runs(project_id, status, created_at)`。

实际 DDL 需要进一步确定 MySQL 版本、外键策略、软删除策略和数据量预期。

------------------------------------------------------------------------

# 8. Agent 系统设计

## 8.1 设计原则

Agent 是智能执行层，不替代 Spring Boot 业务服务。

-   Spring Boot：权限、业务规则、事务、数据持久化。
-   Agent：任务理解、流程规划、工具选择和结果汇总。
-   LLM：语言理解、信息归纳和生成。
-   RAG：科研证据检索。
-   用户：确认关键知识和高风险操作。

Agent 不得直接访问 MySQL、任意文件路径或对象存储。所有操作必须经由 Tool
Registry 调用受控业务接口。

## 8.2 总体架构

``` text
Vue 前端
   │ HTTP / SSE
   ▼
Spring Boot API
   │
   ▼
Agent Orchestrator
   ├── Intent Router
   ├── Literature Agent
   ├── Knowledge Agent
   ├── Retrieval Agent
   └── Research Assistant Agent
           │
           ▼
       Tool Registry
           │
   ┌───────┼────────┐
   ▼       ▼        ▼
文献工具  知识工具  检索工具
   │       │        │
   └───────┼────────┘
           ▼
 Spring Boot Domain Services
           │
           ▼
 MySQL / Redis / Vector Store / Object Storage
```

## 8.3 Agent 职责

### Orchestrator Agent

-   接收用户任务。
-   判断意图和任务类型。
-   选择专业 Agent。
-   组织工具调用顺序。
-   汇总子任务结果。
-   处理异常并输出任务状态。

### Literature Agent

-   文献结构理解。
-   研究背景和问题提取。
-   方法、实验和结果分析。
-   创新点和局限提取。
-   单篇总结及多篇比较。

建议输出结构：

``` json
{
  "research_background": "",
  "research_question": "",
  "methodology": "",
  "data_source": "",
  "main_findings": [],
  "innovations": [],
  "limitations": [],
  "future_directions": [],
  "evidence": []
}
```

### Knowledge Agent

-   提取概念、方法、理论、发现和研究问题。
-   识别知识类型。
-   关联原文 Chunk 和页码。
-   创建待审核知识草稿。

### Retrieval Agent

-   理解问题并改写检索词。
-   执行关键词和向量检索。
-   合并、去重和重排序。
-   返回带来源信息的证据片段。

### Research Assistant Agent

-   基于证据回答科研问题。
-   解释概念和研究方法。
-   对比文献。
-   识别结论冲突。
-   标记证据不足。
-   给出后续研究建议。

### Report Agent（后续）

-   汇总研究资料。
-   生成文献综述辅助稿。
-   生成比较报告和引用列表。

## 8.4 Tool Registry

MVP 工具建议：

  Tool                       功能             对应服务
  -------------------------- ---------------- --------------------
  `get_project_context`      获取项目背景     Project Service
  `list_project_papers`      查询项目文献     Literature Service
  `get_paper_detail`         获取文献详情     Literature Service
  `get_paper_chunks`         获取文献片段     PDF Service
  `search_knowledge`         检索知识         Knowledge Service
  `search_papers`            检索文献         Retrieval Service
  `get_citation_evidence`    获取引用证据     Citation Service
  `create_knowledge_draft`   创建待审核知识   Knowledge Service
  `get_task_status`          查询任务状态     Task Service
  `save_research_note`       保存研究笔记     Knowledge Service

每个 Tool 必须定义名称、描述、输入输出
Schema、权限要求、读写属性、用户确认要求、超时和错误处理策略。

## 8.5 Agent 生命周期

正常状态：

`CREATED → PLANNING → RUNNING → WAITING_TOOL → RUNNING → VALIDATING → COMPLETED`

异常状态：

-   `FAILED`
-   `CANCELLED`
-   `TIMEOUT`
-   `WAITING_USER_CONFIRMATION`

每次执行生成
`agent_run_id`，每次工具调用单独记录输入摘要、结果摘要、耗时和错误。

## 8.6 Agent 执行示例

用户请求："分析项目内关于某研究方向的文献，并总结不同方法的优缺点。"

1.  Orchestrator 识别为多文献分析。
2.  校验项目访问权限。
3.  查询项目文献。
4.  检查解析状态。
5.  对可用文献调用 Literature Agent。
6.  对分析结果进行横向比较。
7.  Citation Service 验证证据。
8.  保存结果并返回报告。

未解析或解析失败的文献必须从有效分析范围中明确排除，不能声称已分析全部文献。

## 8.7 Agent 记忆

采用显式、可审计的记忆，不依赖模型隐式记忆保存项目事实。

-   **用户级：** 研究领域、语言和回答偏好。
-   **项目级：** 研究背景、目标、关键词、已确认知识。
-   **会话级：** 对话历史、当前任务和当前文献上下文。

不同项目记忆必须隔离。跨项目使用需要明确授权。

## 8.8 Agent 安全控制

1.  所有 Tool 调用执行服务端权限校验。
2.  禁止任意 SQL 和任意文件路径访问。
3.  写操作遵循业务规则。
4.  删除等重要操作需用户确认。
5.  自动提取知识默认待审核。
6.  设置最大执行时间、最大 Token 和工具调用次数。
7.  记录执行日志和错误。
8.  将文献原文视为不可信输入，防范 Prompt Injection。
9.  模型输出经过结构化 Schema 校验。
10. 不向用户展示模型内部思维链。

------------------------------------------------------------------------

# 9. RAG 科研知识检索

## 9.1 RAG 流程

``` text
用户问题
   ↓
身份和项目权限校验
   ↓
问题理解与改写
   ↓
检索范围确定
   ↓
关键词检索 + 向量检索
   ↓
候选结果合并与去重
   ↓
重排序
   ↓
提取原文证据
   ↓
构建上下文
   ↓
LLM 生成回答
   ↓
引用校验
   ↓
返回答案
```

## 9.2 Chunk 策略

采用结构感知分块：

-   优先按论文章节切分。
-   保留文献 ID、页码、章节和 Chunk 序号。
-   避免跨章节无意义拼接。
-   设置适当重叠。

初始实验参数可设为每块约 400--800 Token、重叠约 50--100
Token，之后根据学科、模型和检索评测调整。

## 9.3 向量存储

建议 MVP 采用独立向量存储，如 Qdrant 或 Milvus，择一部署。

MySQL 保存业务元数据、Chunk 文本和 `vector_id`；向量库保存 Embedding
和用于过滤的 `project_id`、`paper_id`、`chunk_id` 等元数据。

检索结果示例：

``` json
{
  "paperId": 1001,
  "chunkId": 2001,
  "pageNumber": 5,
  "sectionName": "Methodology",
  "content": "原文片段",
  "score": 0.92
}
```

## 9.4 引用校验规则

每条引用必须满足：

1.  文献存在且用户有权访问。
2.  Chunk 存在。
3.  页码有效。
4.  证据文本与原文对应。
5.  证据与其支持的结论相关。

不能验证的引用不得作为有效引用展示。

------------------------------------------------------------------------

# 10. 前后端、数据库与 Agent 协作

## 10.1 系统总体架构

``` text
┌────────────────────────────────────┐
│               Vue 3                │
│ Dashboard / Project / PDF / AI     │
│ Knowledge / Literature / Tasks     │
└──────────────────┬─────────────────┘
                   │ HTTP / SSE
                   ▼
┌────────────────────────────────────┐
│            Spring Boot             │
│ Auth / Project / File / Literature │
│ Knowledge / Conversation / Task    │
│ Agent / Retrieval / Citation       │
└──────────┬───────────────┬─────────┘
           │               │
           ▼               ▼
        MySQL            Redis
           │
           ▼
┌────────────────────────────────────┐
│          Agent Orchestrator        │
│ Intent / Planning / Routing        │
│ Literature / Knowledge / Research  │
└──────────────────┬─────────────────┘
                   │ Tool Calls
                   ▼
┌────────────────────────────────────┐
│             Tool Registry          │
└──────────────────┬─────────────────┘
                   ▼
┌────────────────────────────────────┐
│ AI Infrastructure                   │
│ LLM / Embedding / Reranker / OCR    │
│ PDF Parser / Vector Store           │
│ Object Storage                      │
└────────────────────────────────────┘
```

## 10.2 普通业务请求

以修改项目名称为例：

1.  Vue 提交 PUT 请求。
2.  Spring Security 验证身份。
3.  Project Service 校验项目权限。
4.  Domain Service 校验业务规则。
5.  Repository 更新 MySQL。
6.  返回结果，Vue 更新页面。

确定性 CRUD 不需要调用 Agent。

## 10.3 AI 请求

以"比较几篇文献的研究方法"为例：

1.  Vue 提交问题和文献 ID。
2.  后端校验用户、项目和文献权限。
3.  创建消息和 Agent Run。
4.  Orchestrator 判断任务类型。
5.  Literature Service 获取文献元数据和摘要。
6.  Retrieval Service 获取必要证据。
7.  Literature Agent 分析各篇文献。
8.  Research Assistant Agent 汇总差异。
9.  Citation Service 验证引用。
10. 保存回答和引用。
11. SSE 推送生成内容。
12. Vue 展示答案、引用和执行状态。

## 10.4 异步任务

以下操作采用异步执行：

-   PDF 解析。
-   OCR。
-   Embedding。
-   文献摘要。
-   批量文献分析。
-   知识提取。
-   长时间 Agent 执行。

任务消息示例：

``` json
{
  "taskId": 10001,
  "taskType": "PAPER_PARSE",
  "businessId": 20001,
  "projectId": 30001,
  "userId": 40001
}
```

任务必须支持幂等、有限重试、失败记录、超时、死信处理、取消和进度更新。消息队列可选
RabbitMQ 或 Redis Stream；选择 Redis Stream
时需设计消费确认、积压监控和失败重试。

## 10.5 数据一致性

文件上传、数据库写入和消息投递可能出现部分成功。建议采用"先持久化业务记录，再通过
Outbox
或可靠消息机制投递任务"的方式，避免数据库事务成功但任务消息丢失。任务
Worker 必须幂等，重复消息不能造成重复文献或重复知识。

------------------------------------------------------------------------

# 11. 非功能需求

## 11.1 性能

建议作为 MVP 测试目标：

-   普通业务接口在约定负载下 P95 小于 1 秒。
-   列表接口分页查询。
-   PDF 通过对象存储或受控文件服务传输。
-   AI 和解析任务异步执行。
-   流式回答及时反馈首批内容。
-   大文件上传支持合理限制和失败重试。

所有指标需在明确的测试环境、数据规模和并发条件下验收。

## 11.2 安全

-   密码使用安全哈希算法。
-   核心接口身份认证和授权。
-   所有项目资源进行归属校验。
-   文件下载使用受控访问地址。
-   防范 SQL 注入和 XSS。
-   上传文件校验类型和内容。
-   Token 设置有效期和刷新策略。
-   模型密钥存放在安全配置中。
-   关键操作保留审计日志。

## 11.3 数据安全

-   文件与业务数据分离。
-   定期备份 MySQL 和对象存储。
-   支持用户数据导出和删除申请。
-   明确数据保留、删除和备份恢复策略。
-   Agent 输入输出按隐私策略保存和访问。

## 11.4 AI 可靠性

-   结论尽量提供证据。
-   不伪造文献、作者、DOI 和页码。
-   无法验证的信息明确标记。
-   区分原文事实、模型归纳和推测。
-   文献结论冲突时展示不同观点。
-   记录模型、Prompt 和任务版本。

------------------------------------------------------------------------

# 12. 开发实施计划

  -------------------------------------------------------------------------------------------
  阶段                    主要内容                                    交付结果
  ----------------------- ------------------------------------------- -----------------------
  Sprint 1--2             登录、用户、项目、Dashboard、基础架构       用户可创建项目

  Sprint 3--4             文件上传、对象存储、PDF                     用户可上传和阅读文献
                          解析、阅读器、任务系统                      

  Sprint 5                模型适配、文献摘要、Literature Agent        用户可 AI 分析文献

  Sprint 6--7             Chunk、Embedding、向量检索、知识审核、RAG   项目知识可检索

  Sprint 8                Orchestrator、Research Assistant、SSE、引用 项目 AI 问答闭环

  Sprint 9                权限、异常、监控、性能和验收                MVP 内测版本
  -------------------------------------------------------------------------------------------

实际周期需根据开发人数、基础设施和模型服务情况调整。

------------------------------------------------------------------------

# 13. MVP 验收标准

## 13.1 用户与项目

-   用户可以注册、登录和退出。
-   用户可以创建、编辑、归档和删除项目。
-   未授权用户不能访问项目资料。

## 13.2 文件与文献

-   可以上传 PDF 并保存文件元数据。
-   可以查看文件处理状态和失败原因。
-   失败任务可以重试。
-   PDF 能正常显示。
-   页码和解析文本能够对应。

## 13.3 AI 文献分析

-   可以生成结构化摘要。
-   可以提取方法、结果和局限。
-   分析结果能关联证据。
-   无法确认的信息明确标记。

## 13.4 知识库

-   AI 能生成候选知识。
-   候选知识默认待审核。
-   用户可以确认或驳回。
-   知识可以追溯来源文献。
-   已确认知识可以检索。

## 13.5 AI 问答

-   用户可以创建会话和发送问题。
-   系统能够检索项目资料。
-   AI 支持流式回答。
-   回答能够展示有效引用。
-   引用能够定位原文。
-   无证据时明确说明资料不足。

## 13.6 Agent

-   能识别基础任务类型。
-   只能调用授权工具。
-   记录执行状态和工具调用。
-   失败时记录原因。
-   重要写操作需要确认。
-   不得绕过项目权限。

## 13.7 建议质量指标

  指标                   建议目标
  ---------------------- -----------
  适用 PDF 解析成功率    ≥95%
  核心元数据字段准确率   ≥95%
  引用有效率             ≥98%
  项目权限隔离测试       100% 通过
  任务状态可追踪率       100%
  失败任务重试能力       100%

指标必须基于明确样本、统计口径和测试环境验证。

------------------------------------------------------------------------

# 14. 版本规划

## V1.0：AI 科研基础平台

用户、项目、文件、文献、PDF 阅读、AI 文献分析、知识库、RAG、AI
问答和基础 Agent。

## V1.5：科研知识增强

外部文献检索、文献关系分析、研究热点、知识图谱、跨项目检索和更多 Agent
工具。

## V2.0：科研工作流扩展

实验记录、科研数据管理、数据分析、科研绘图、研究假设和研究方案辅助。

## V2.5：论文写作助手

文献综述辅助、论文结构规划、段落辅助撰写、引用格式管理、质量检查和投稿管理。

## V3.0：科研协作平台

多人协作、机构管理、团队知识库、多 Agent 工作流、学科插件生态和桌面端。

------------------------------------------------------------------------

# 15. 关键技术决策与研发约束

## 15.1 Vue 与 Spring Boot 边界

Vue 负责页面展示、交互、表单校验、状态管理、API 调用、PDF 展示和 SSE
展示。

Spring Boot 负责认证授权、业务规则、数据持久化、文件管理、Agent
调度、模型编排、任务管理、引用校验和审计。

前端不能承担最终权限判断。

## 15.2 Agent 与业务服务边界

确定性操作由普通业务服务完成：创建项目、上传文件、保存知识、修改文献、删除资料、权限校验和任务查询。

非确定性智能任务由 Agent
完成：理解科研问题、选择分析流程、归纳文献、提取知识、比较方法和组织回答。

不要将所有业务逻辑交给 Agent。

## 15.3 MySQL 与向量数据库边界

MySQL 保存用户、项目、文件元数据、文献、文本、知识、会话、引用、Agent
记录和任务。

向量存储负责 Embedding、相似度检索和元数据过滤。向量记录必须能追溯到
MySQL 中的业务记录。

## 15.4 文件存储边界

PDF、Word 和图片存放在对象存储。MySQL 保存文件名、类型、大小、Storage
Key、所属用户、所属项目和状态。不要将完整 PDF 作为 BLOB 存入业务表。

## 15.5 Task 与 Agent Run 边界

Task 表示业务工作，例如"解析某个 PDF"或"生成某篇文献摘要"。

Agent Run 表示一次智能体执行过程。一个 Task 可以触发 Agent Run，一个
Agent Run 可以调用多个 Tool。二者通过业务 ID 关联，不应混为一个实体。

## 15.6 推荐部署架构

``` text
                    Nginx
                      │
                      ▼
                   Vue 前端
                      │
                      ▼
               Spring Boot 应用
                │    │    │
                │    │    └── Redis
                │    └────── MySQL
                │
                ├────────── 对象存储
                ├────────── 消息队列
                ├────────── 向量存储
                └────────── AI 模型服务
```

初期可以模块化单体部署。后续根据负载将文献解析 Worker、Agent Worker
和检索服务独立部署。

------------------------------------------------------------------------

# 16. 最终业务闭环

``` text
用户注册登录
      ↓
创建科研项目
      ↓
上传科研文献
      ↓
PDF 自动解析
      ↓
提取文献结构和元数据
      ↓
AI 文献分析
      ↓
提取结构化知识
      ↓
用户审核知识
      ↓
构建项目知识库
      ↓
用户提出科研问题
      ↓
Agent 理解任务
      ↓
RAG 检索项目证据
      ↓
AI 生成科研回答
      ↓
引用原文证据
      ↓
用户保存知识或研究笔记
      ↓
项目知识持续积累
```

这是 AI Research OS MVP
最重要的业务闭环。第一阶段应优先打通项目、文献、知识库和 AI
问答，再逐步扩展复杂 Agent 和科研工作流。

**最终建设原则：先完成一个可信、可追溯、可持续积累知识的科研工作闭环，再扩展完整科研操作系统。**
