# ResearchOS × Zotero 集成设计与实现说明

> 文档用途：作为 ResearchOS 接入 Zotero 的技术研究与实施参考。\
> 当前阶段：方案梳理与代码现状对照阶段，**不是最终建设文档，也不要求直接按本文重构现有项目**。\
> 核心原则：先理解现有代码和数据模型，再确定复用、扩展或替换方案；优先采用渐进式接入，避免
> Zotero 集成破坏 ResearchOS 已有的登录、论文管理、PDF 阅读和批注能力。

------------------------------------------------------------------------

## 1. 文档范围与目标

本文整理 Zotero 相关功能的产品边界、身份认证与授权、文献导入、PDF
与批注处理、数据模型、接口抽象、同步机制、部署安全、测试和分阶段实施流程。

本文**不展开 ResearchOS
的差异化竞争功能设计**。已有科研分析、知识图谱、跨论文分析等能力不在本文建设范围内；但在接口设计上，需要保证
Zotero
接入模块与这些业务模块解耦，避免第三方数据源逻辑渗透到核心业务层。

### 1.1 目标能力

ResearchOS 与 Zotero 集成后，逐步具备以下能力：

1.  用户可以将 Zotero
    作为一种外部身份登录方式（是否在首期开放，需结合现有认证体系评估）。
2.  已登录的 ResearchOS 用户可以单独授权连接 Zotero，不要求必须使用
    Zotero 登录 ResearchOS。
3.  用户授权后，ResearchOS 可以读取 Zotero
    文献库、Collection、条目元数据、附件信息和已有批注。
4.  将 Zotero 文献及可访问的 PDF 附件导入或映射到 ResearchOS。
5.  将 Zotero 已有批注导入 ResearchOS，并在 PDF
    阅读器中尽可能还原其文本、颜色、页码和定位。
6.  ResearchOS 可以创建自己的批注、笔记和 AI 参考记录；这些内容首先由
    ResearchOS 自己管理。
7.  后续可逐步支持将适合映射的 ResearchOS 批注写回
    Zotero，以及更完整的双向同步。
8.  后续可通过 Zotero Desktop Local API 和 ResearchOS Desktop Agent
    扩展本地文件、离线场景及本地 Zotero 数据访问能力。

### 1.2 非目标与范围边界

以下内容不应默认纳入第一阶段：

-   完整复刻 Zotero Desktop 或 Zotero Reader。
-   将 ResearchOS 的全部笔记、AI 对话、长篇分析内容写入 Zotero。
-   首期实现所有类型批注的双向同步。
-   首期实现实时同步、复杂冲突自动合并和离线多端同步。
-   首期开发 Desktop Agent 或把 Zotero Local API 暴露到公网。
-   为接入 Zotero 而大规模重构现有认证、论文管理或阅读器模块。

### 1.3 建议的阶段性演示闭环

在第一版可先验证如下流程：

**ResearchOS 用户登录 → 连接 Zotero → 授权读取 → 获取文献条目 →
导入/映射 PDF → 获取已有批注 → 在 ResearchOS 阅读器中查看和跳转 → 创建
ResearchOS 自有批注。**

该闭环能验证授权、数据读取、附件关联、批注解析和阅读器适配等关键链路。批注写回、双向同步和桌面端桥接应在上述链路稳定后推进。

------------------------------------------------------------------------

## 2. 总体架构建议

### 2.1 分层结构

建议将 Zotero 集成拆分为以下层次：

``` text
ResearchOS 前端
  ├─ 账号与第三方服务连接 UI
  ├─ Zotero 文献库/Collection 浏览与导入 UI
  ├─ PDF 阅读器
  └─ 批注与笔记 UI
          │
          ▼
ResearchOS 后端业务层
  ├─ Authentication（登录认证）
  ├─ User Integration（第三方服务授权管理）
  ├─ Literature Import（文献导入与映射）
  ├─ Annotation Core（统一批注核心模型）
  ├─ Note Service（ResearchOS 自有笔记）
  └─ Sync Orchestrator（同步编排）
          │
          ▼
Zotero Integration Layer
  ├─ ZoteroProvider（统一业务接口）
  │    ├─ WebZoteroProvider（Zotero Web API）
  │    └─ LocalZoteroProvider（未来：Local API）
  ├─ Zotero DTO / Mapper
  ├─ OAuth / API Key 管理
  ├─ 版本与增量同步处理
  └─ 错误、限流、重试处理
          │
          ▼
外部数据源
  ├─ Zotero Web API v3
  └─ Zotero Desktop Local API（未来）
```

### 2.2 架构边界

必须区分以下概念：

-   **ResearchOS 用户身份**：ResearchOS 内部用户及其唯一 `user_id`。
-   **第三方服务连接**：ResearchOS 用户授权访问某个 Zotero
    账号或文献库。
-   **Zotero 条目**：外部文献记录，不等于 ResearchOS 内部论文记录。
-   **ResearchOS 论文**：ResearchOS
    自己管理的论文实体，可以来自本地上传、Zotero 导入或其他来源。
-   **外部批注**：Zotero 中已有的批注，需要映射到 ResearchOS
    统一批注模型。
-   **ResearchOS 自有批注/笔记**：ResearchOS
    自己创建和管理的数据，不应被误认为 Zotero 原生数据。

第三方接入逻辑应集中在 Integration
Layer。论文阅读、批注展示、笔记管理等核心模块应依赖 ResearchOS
内部统一模型，而不是直接依赖 Zotero API 返回的 JSON 结构。

### 2.3 Provider 抽象

建议预留统一接口，避免业务层绑定 Web API：

``` java
public interface ZoteroProvider {

    ZoteroLibrary getLibrary(ZoteroConnection connection);

    List<ZoteroCollection> getCollections(
        ZoteroConnection connection,
        String collectionKey
    );

    List<ZoteroItem> getItems(
        ZoteroConnection connection,
        ZoteroQuery query
    );

    List<ZoteroAnnotation> getAnnotations(
        ZoteroConnection connection,
        String itemKey
    );

    ZoteroItem getItem(
        ZoteroConnection connection,
        String itemKey
    );

    // 后续阶段再开放写操作
    ZoteroWriteResult createAnnotation(
        ZoteroConnection connection,
        ZoteroAnnotationCreateRequest request
    );

    ZoteroWriteResult updateAnnotation(
        ZoteroConnection connection,
        ZoteroAnnotationUpdateRequest request
    );

    ZoteroWriteResult deleteAnnotation(
        ZoteroConnection connection,
        String annotationKey,
        String version
    );
}
```

注意：

1.  以上是接口边界示意，不是要求照搬的方法签名。
2.  Web API 与 Local API
    在认证方式、版本语义、附件可访问性、权限和错误码上可能不同，Provider
    内部应分别处理。
3.  业务服务只依赖统一业务语义，不直接判断 API URL、HTTP Header 或
    Zotero 原始 JSON 字段。
4.  写入接口可以先定义但不开放调用；不要为了接口完整而提前实现未经验证的写入逻辑。
5.  如果现有项目已有外部数据源接口，应优先比较并复用，不要重复建立平行抽象。

------------------------------------------------------------------------

## 3. 登录认证与 Zotero 服务授权必须分离

这是整个接入设计中最重要的边界之一。

### 3.1 两种不同场景

**场景 A：使用 Zotero 登录 ResearchOS**

用户希望通过 Zotero 身份进入 ResearchOS。这属于
Authentication（身份认证）。

**场景 B：在 ResearchOS 中连接 Zotero**

用户已经通过邮箱、Google、GitHub 或其他方式登录 ResearchOS，希望授权
ResearchOS 读取其 Zotero 文献库。这属于 Integration
Authorization（第三方服务授权）。

两者不能混为一谈。用户可以：

-   使用 Google 登录 ResearchOS，再连接 Zotero；
-   使用邮箱登录 ResearchOS，再连接 Zotero；
-   使用 Zotero 登录 ResearchOS，但暂时不授权读取文献库；
-   解除 Zotero 连接，但继续使用 ResearchOS 中已导入的数据。

### 3.2 内部用户身份模型

建议采用统一用户表 + 多身份映射表的模式。

#### `sys_user`

ResearchOS 内部用户主表。所有业务数据统一关联内部 `user_id`。

#### `sys_user_identity`

用于保存登录身份映射。

建议字段：

  字段                  含义
  --------------------- ------------------------------------------
  `id`                  主键
  `user_id`             ResearchOS 内部用户 ID
  `provider`            `EMAIL`、`GOOGLE`、`GITHUB`、`ZOTERO` 等
  `provider_user_id`    第三方稳定用户标识
  `provider_username`   第三方用户名，仅作展示
  `created_at`          创建时间
  `updated_at`          更新时间

建议唯一约束：

``` sql
UNIQUE(provider, provider_user_id)
```

不要将邮箱作为唯一身份关联键。第三方邮箱可能缺失、不可验证或发生变化；相同邮箱也不能成为自动合并
ResearchOS 账号的充分依据。

#### `biz_user_integration`

用于保存已登录用户授权连接的外部服务。

建议字段：

  字段                     含义
  ------------------------ -----------------------------------------
  `id`                     主键
  `user_id`                ResearchOS 用户 ID
  `provider`               `ZOTERO`
  `external_user_id`       Zotero 用户 ID
  `external_username`      Zotero 用户名
  `credential_type`        OAuth/API Key 等凭证类型
  `credential_encrypted`   加密保存的凭证
  `permission_scope`       用户授权范围
  `status`                 `ACTIVE`、`EXPIRED`、`REVOKED`、`ERROR`
  `last_sync_at`           最近同步时间
  `created_at`             创建时间
  `updated_at`             更新时间

建议根据产品策略设置唯一约束，例如
`(user_id, provider, external_user_id)`。如果允许一个 ResearchOS
用户连接多个 Zotero 账号，则不要设置 `(user_id, provider)` 的唯一约束。

### 3.3 账号绑定规则

1.  登录和绑定必须是两个明确操作。
2.  用户必须先登录 ResearchOS，才能从设置页发起连接 Zotero。
3.  如果 Zotero 身份已绑定其他 ResearchOS 账号，不得静默覆盖或自动合并。
4.  同邮箱只能作为提示信息，不可作为自动绑定依据。
5.  解绑第三方登录身份前，应检查用户是否还存在其他可用登录方式，避免账号无法登录。
6.  解除 Zotero 服务连接不等于删除已导入的论文、批注和笔记。
7.  账号合并必须经过用户明确确认和二次身份验证，并记录审计日志。

------------------------------------------------------------------------

## 4. Zotero 授权与凭证管理

### 4.1 OAuth 注意事项

Zotero 的授权流程与常见 Google/GitHub OpenID Connect
登录流程并不完全相同。Zotero OAuth 1.0a 不应被当作标准 OIDC
登录流程处理，也不能假设一定会返回可直接验证的 ID Token。

因此需要区分：

-   用于调用 Zotero API 的授权凭证；
-   用于确认 Zotero 用户身份的用户信息验证；
-   ResearchOS 自己的登录会话与 JWT。

不要将 Zotero API Key 直接当作 ResearchOS 登录 Token。

官方资料： - Zotero
OAuth：<https://www.zotero.org/support/dev/web_api/v3/oauth> - Zotero
Web API：<https://www.zotero.org/support/dev/web_api/v3/start>

### 4.2 建议授权流程

``` text
用户已登录 ResearchOS
       │
       ▼
打开「设置 - 第三方服务 - Zotero」
       │
       ▼
点击「连接 Zotero」
       │
       ▼
ResearchOS 生成授权请求参数与临时状态
       │
       ▼
跳转 Zotero 授权页面
       │
       ▼
用户确认授权
       │
       ▼
Zotero 回调 ResearchOS
       │
       ▼
ResearchOS 校验临时状态并完成凭证交换
       │
       ▼
使用凭证查询 Zotero 用户信息
       │
       ▼
保存 external_user_id、用户名、授权范围和加密凭证
       │
       ▼
显示「已连接」及授权状态
```

### 4.3 OAuth 实施注意事项

-   OAuth 回调必须校验 `state`，防止 CSRF 和授权响应串线。
-   临时请求 Token/Secret 应设置短有效期，并在使用后失效。
-   不要将 Client Secret、Access Token 或 API Key
    写入前端代码、日志、异常堆栈或 URL。
-   生产环境必须使用 HTTPS。
-   OAuth
    凭证应在服务端加密保存；加密密钥应通过环境变量或密钥管理服务注入，不应与密文存放在同一处。
-   需要支持用户主动解除授权。
-   需要处理凭证失效、用户撤销授权、权限不足、API 限流和网络错误。
-   如果 OAuth 应用尚未完成注册，可在开发环境使用手动 API Key
    做联调，但必须将其限定为开发/测试方案，不要将手动填写 API Key
    作为正式用户体验。
-   具体授权参数、签名和凭证交换过程应以 Zotero
    当前官方文档为准，不要凭其他 OAuth Provider 的实现推断。

### 4.4 授权范围与最小权限

根据实际需要请求权限，不要默认索取全部权限。

可按功能拆分：

  功能             建议权限方向
  ---------------- ---------------------------------------
  读取个人文献库   Library Read
  读取批注/笔记    Library Read，并验证相应 API 访问能力
  创建或修改批注   Library Write
  访问群组文献库   Group Library 对应读取/写入权限

首期建议只申请读取权限。写入权限应在产品真正准备支持写回时再申请或引导用户重新授权。

------------------------------------------------------------------------

## 5. Zotero Web API 接入

### 5.1 API 版本

新开发建议以 Zotero Web API v3 为基线。不要从旧版本 API
的示例复制接口路径和字段定义后直接使用。

官方文档： - Web API v3
入门：<https://www.zotero.org/support/dev/web_api/v3/start> - Web API v3
基础：<https://www.zotero.org/support/dev/web_api/v3/basics> -
写入请求：<https://www.zotero.org/support/dev/web_api/v3/write_requests>

### 5.2 建议封装的 API 能力

根据首期需求，优先封装：

1.  获取当前授权用户信息。
2.  获取个人 Library 信息。
3.  获取 Collection 列表及层级关系。
4.  获取条目列表。
5.  获取单个条目详情。
6.  获取条目的子条目/附件。
7.  获取条目关联的 Annotation。
8.  获取附件元数据及可访问信息。
9.  获取条目版本与同步所需响应头。
10. 后续再实现创建、更新、删除 Annotation。

不要一开始就封装所有 Zotero
API。应根据页面和导入流程所需的最小接口逐步实现。

### 5.3 分页与批量读取

文献库可能很大，必须考虑分页：

-   不允许一次性无上限读取整个 Library。
-   前端采用分页或按 Collection 加载。
-   后端对批量导入设置批次大小和并发限制。
-   对 API 响应进行必要的字段裁剪和转换。
-   记录每个批次的进度和失败原因。
-   支持用户取消尚未完成的导入任务。

### 5.4 版本与增量同步

Zotero API
提供版本相关机制，应将其作为增量同步基础，而不是每次都全量拉取。

建议保存：

-   Library 类型及 ID；
-   最近成功同步的版本信息；
-   单条目外部版本；
-   最近一次成功同步时间；
-   同步任务游标/分页信息；
-   失败批次和重试状态。

需要注意：

-   Library 版本与条目版本不是同一个概念。
-   Web API 与 Local API 的版本上下文可能独立，不能简单共用一个版本号。
-   同步失败时不能提前推进已确认成功的同步游标。
-   对部分失败的批次，应支持从失败位置恢复。
-   不应只根据更新时间判断所有变化；应优先采用 Zotero
    官方支持的版本与增量请求机制。

### 5.5 限流、重试与错误处理

封装统一错误类型，例如：

-   `AUTH_INVALID`：凭证无效或已撤销；
-   `PERMISSION_DENIED`：授权范围不足；
-   `RATE_LIMITED`：触发限流；
-   `REMOTE_NOT_FOUND`：远端条目不存在；
-   `REMOTE_CONFLICT`：版本冲突；
-   `REMOTE_UNAVAILABLE`：Zotero 服务暂时不可用；
-   `NETWORK_ERROR`：网络异常；
-   `MAPPING_ERROR`：外部数据无法映射。

注意：

1.  识别 API 返回的限流信息，按服务端要求等待后重试。
2.  对 429、暂时性 5xx 和网络超时采用有限次数的退避重试。
3.  对 401/403 不要无限重试，应提示重新授权或检查权限。
4.  写操作必须谨慎重试，避免重复创建对象；需要结合请求结果、版本和对象键进行幂等控制。
5.  日志中记录请求类型、状态码、耗时和任务
    ID，不记录凭证及完整敏感内容。

------------------------------------------------------------------------

## 6. 文献导入与数据映射

### 6.1 外部条目与内部论文实体分离

不要直接把 Zotero JSON 当作 ResearchOS 论文表结构。建议建立映射关系：

``` text
Zotero Library
    └─ Zotero Item
          ├─ 元数据
          ├─ Collection 关系
          ├─ Attachment
          └─ Annotation
                │
                ▼
ResearchOS Import / Mapper
                │
                ▼
ResearchOS Paper
    ├─ Paper Metadata
    ├─ Paper Source Mapping
    ├─ Local/Cloud File Reference
    └─ Unified Annotation
```

### 6.2 外部 ID 映射表

建议建立外部资源映射表，避免将 Zotero 的 Key 直接当作 ResearchOS 主键。

例如 `biz_external_resource_mapping`：

  字段                      含义
  ------------------------- ---------------------------------
  `id`                      ResearchOS 主键
  `user_id`                 所属用户
  `provider`                `ZOTERO`
  `external_library_id`     Zotero Library ID
  `external_library_type`   USER / GROUP 等
  `external_key`            Zotero Item Key
  `external_version`        Zotero 条目版本
  `internal_type`           PAPER / ATTACHMENT / ANNOTATION
  `internal_id`             ResearchOS 对应实体 ID
  `sync_status`             同步状态
  `last_synced_at`          最近同步时间

建议唯一约束覆盖 Provider、Library 类型/ID、外部 Key
和资源类型。具体索引应结合现有数据库规范确定。

### 6.3 文献元数据映射

建立独立 Mapper，将 Zotero 字段转换成 ResearchOS 现有论文模型：

-   标题；
-   作者；
-   摘要；
-   DOI、ISBN、PMID 等标识；
-   期刊/会议；
-   出版年份；
-   卷、期、页码；
-   URL；
-   标签；
-   Collection 关系；
-   Zotero 原始条目类型；
-   原始 JSON（必要时保留）。

注意：

-   不同 Zotero Item Type
    的字段差异较大，不能假设每条记录都有作者、年份或 DOI。
-   原始数据可选择性保留，用于后续重新映射和排查问题。
-   元数据导入应尽量幂等，重复导入同一 Zotero 条目不应创建大量重复论文。
-   DOI 等字段可辅助去重，但不能单独作为所有论文的唯一标识。
-   用户可能在 ResearchOS 和 Zotero
    两边分别修改元数据，需要定义字段所有权和后续冲突策略。

### 6.4 Collection、Tag 与分组

建议先保留 Zotero Collection 的层级关系和外部 ID，不要简单将 Collection
名称拼接成 ResearchOS 文件夹路径。

需要明确：

-   一个 Zotero Item 可以属于多个 Collection；
-   Collection 是组织关系，不一定是论文实体的属性；
-   Tag 与 Collection 不是同一种概念；
-   用户在 ResearchOS 中的文件夹、标签和 Zotero Collection 应分别管理；
-   如果将来支持双向同步，必须明确哪些分组变化会写回 Zotero。

### 6.5 导入任务状态

建议采用明确的任务状态：

-   `PENDING`
-   `RUNNING`
-   `PARTIAL_SUCCESS`
-   `SUCCEEDED`
-   `FAILED`
-   `CANCELLED`

导入任务应记录：

-   用户 ID；
-   Zotero 连接 ID；
-   选择的 Library/Collection；
-   计划导入条目数；
-   成功、跳过、失败数量；
-   当前处理阶段；
-   错误摘要；
-   开始/结束时间。

不要把"条目元数据已导入""PDF
文件已下载""批注已导入"混成一个布尔值。建议分别记录子任务状态，便于断点续传。

------------------------------------------------------------------------

## 7. PDF 附件处理

### 7.1 Zotero 附件与 ResearchOS 文件存储的关系

Zotero 条目与附件是不同对象。一个文献条目可能没有
PDF，也可能有多个附件。ResearchOS
必须通过外部映射明确哪个附件对应哪个内部文件。

建议至少区分：

-   Zotero 元数据条目；
-   Zotero PDF 附件条目；
-   ResearchOS 文件记录；
-   实际文件存储位置；
-   PDF 解析结果及 Chunk；
-   文件来源与访问权限。

### 7.2 文件导入策略

首期可采用以下策略：

1.  获取条目和附件元数据。
2.  判断附件类型及可访问状态。
3.  用户选择导入后，下载可访问的 PDF。
4.  校验文件大小、MIME 类型和文件完整性。
5.  计算文件哈希，避免重复存储相同文件。
6.  保存到 ResearchOS 当前文件存储体系。
7.  创建 Zotero Attachment 与 ResearchOS 文件的映射。
8.  触发现有 PDF 解析流程，而不是另造一套解析管线。

### 7.3 需要特别处理的情况

-   附件可能是链接文件（linked file），Web API 不一定能提供可下载文件。
-   Zotero Web API 对附件的访问能力受附件类型、存储方式和权限影响。
-   用户可能尚未同步附件到 Zotero 云存储。
-   Zotero Storage 配额主要与附件文件存储相关，不应把每条 Annotation
    简单等同于一个附件文件。
-   用户可能在 ResearchOS
    中没有可用的云存储空间，或文件体积超过系统限制。
-   PDF 下载链接可能过期，应在需要时重新获取，不要长期保存短期 URL
    作为永久文件地址。
-   需要处理重复文件、文件损坏、下载中断、超大文件和恶意文件风险。
-   不要假设所有 Zotero 条目都能在 Web 环境中获得 PDF。

### 7.4 文件来源与生命周期

建议记录文件来源：

-   `LOCAL_UPLOAD`
-   `ZOTERO_WEB`
-   `ZOTERO_LOCAL`（未来）
-   `OTHER_IMPORT`

同时记录外部附件 ID、导入时间、哈希、文件大小、存储位置、下载状态等。

用户解除 Zotero 授权时，不应默认删除已经导入 ResearchOS 的
PDF。是否删除应由用户明确选择，并遵守 ResearchOS 自己的数据保留规则。

------------------------------------------------------------------------

## 8. 统一批注模型（Annotation Core）

### 8.1 为什么需要独立的 Annotation Core

ResearchOS 不应直接将 Zotero Annotation
数据结构作为系统唯一批注模型。原因包括：

-   ResearchOS 可能同时支持本地上传 PDF 和 Zotero 导入 PDF；
-   批注需要兼容不同 PDF 渲染器；
-   不同来源的批注格式和定位字段可能不同；
-   ResearchOS 未来可能增加 Zotero 以外的数据源；
-   ResearchOS 自有笔记和 AI 参考记录不一定能映射成 Zotero 原生批注。

因此建议建立统一批注模型，再通过 Mapper 转换为 Zotero 格式。

### 8.2 建议的批注类型

基础类型：

-   `HIGHLIGHT`：高亮；
-   `UNDERLINE`：下划线；
-   `NOTE`：便签；
-   `COMMENT`：文字批注；
-   `AREA`：区域框选；
-   `INK`：自由绘制。

ResearchOS 可扩展类型：

-   `AI_REFERENCE`：AI 问答关联的原文引用；
-   `AI_EXPLANATION`：AI 对选中文本的解释记录；
-   `EVIDENCE_REFERENCE`：证据引用；
-   `KNOWLEDGE_LINK`：与内部知识实体的关联。

这些扩展类型不应默认写回 Zotero。尤其是 AI
问答索引，不等于用户主动创建的正式批注。

### 8.3 建议的统一批注字段

示意字段如下：

  字段                    说明
  ----------------------- ------------------------------------------
  `id`                    ResearchOS 批注 ID
  `user_id`               所属用户
  `paper_id`              关联论文
  `file_id`               关联 PDF 文件
  `type`                  批注类型
  `content`               批注文字/便签内容
  `color`                 颜色
  `page_index`            页码索引，需统一 0-based 或 1-based 规范
  `position_json`         PDF 坐标/矩形/路径等定位信息
  `selected_text`         选中的原文
  `text_anchor`           文本锚点
  `context_before`        原文前文
  `context_after`         原文后文
  `source`                LOCAL / ZOTERO / OTHER
  `external_mapping_id`   外部映射 ID
  `external_version`      外部版本
  `sync_status`           同步状态
  `created_at`            创建时间
  `updated_at`            更新时间

定位字段应能支持：

1.  页码；
2.  PDF 页面坐标；
3.  文本选择区域；
4.  原文字符串；
5.  前后文锚点；
6.  必要时保存多个矩形区域；
7.  PDF 文件变化后的定位恢复或降级提示。

**不要只保存选中文本。** 同一段文字可能在 PDF
中重复出现，单纯依赖文本搜索无法可靠定位。

### 8.4 页码与坐标规范

应在 ResearchOS 内部统一坐标规范：

-   页码采用统一索引规则，并在 Zotero Mapper 中转换；
-   明确 PDF 页面坐标系的原点、方向和单位；
-   明确坐标是否基于 PDF 原始页面尺寸；
-   明确渲染缩放、旋转、裁剪后的坐标换算；
-   保存定位所依据的文件版本或文件哈希；
-   前端渲染坐标与后端持久化坐标之间必须有明确转换层。

不要将浏览器视口像素直接持久化为批注坐标，否则缩放、窗口尺寸和设备变化会导致批注错位。

### 8.5 Zotero Annotation 映射

Zotero Annotation Mapper 负责：

-   将 Zotero Annotation JSON 转换为 ResearchOS Annotation；
-   将 ResearchOS 支持的批注类型转换为 Zotero 类型；
-   转换颜色、文本、页码和定位信息；
-   保存外部 Annotation Key；
-   保存外部版本；
-   保留必要的原始 JSON，便于兼容性排查和未来重新映射。

第一阶段建议重点验证：

-   Highlight；
-   Underline；
-   Note / Comment。

Area 和 Ink 的坐标、路径和渲染语义更复杂，必须经过样例测试后再承诺兼容。

### 8.6 AI 提问索引与正式批注分离

如果用户先选中一段文字再向 AI
提问，需要保存可跳转的原文引用索引；如果用户只是自由提问，则不应伪造 PDF
批注。

建议将其建模为不同对象：

-   正式批注：用户明确创建的高亮、下划线、便签或文字批注；
-   AI 原文引用：AI 会话关联的选中文本及定位；
-   自由 AI 对话：没有 PDF 原文锚点的对话记录。

这三者可以在阅读器侧边栏中关联展示，但不应在数据库层混为同一类数据，也不应默认把
AI 原文引用写入 Zotero。

------------------------------------------------------------------------

## 9. Zotero Annotation 的存储与 ResearchOS 笔记体系

### 9.1 Zotero 批注存储的理解

Zotero PDF 批注通常作为 Zotero
数据库中的条目数据管理，而不是每次都直接修改 PDF
文件本身。因此，批注同步和 PDF 附件文件存储是两个不同问题。

需要区分：

-   PDF 等附件文件的云存储配额；
-   Zotero 条目及 Annotation 数据同步；
-   ResearchOS 自己的长篇笔记、AI 对话和分析内容存储。

不要将 Zotero 附件存储额度简单理解为 Annotation 文本额度。实际 API
字段和容量限制仍应以当前官方文档及测试结果为准。

官方说明：<https://www.zotero.org/support/kb/annotations_in_database>

### 9.2 双层笔记模型

建议保留两个层次：

**A. Zotero Annotation Layer**

用于与 Zotero 兼容的轻量阅读痕迹：

-   高亮；
-   下划线；
-   简短文字批注；
-   便签；
-   原文定位。

**B. ResearchOS Knowledge & Notes Layer**

用于 ResearchOS 自己管理的研究内容：

-   长篇论文笔记；
-   结构化阅读总结；
-   AI 分析结果；
-   多轮 AI 对话；
-   实验思路；
-   跨论文总结；
-   个人研究计划；
-   与其他内部业务实体的关联。

一条 Zotero Annotation 可以关联一条或多条 ResearchOS
扩展笔记，但不是所有 ResearchOS 笔记都必须对应 Zotero Annotation。

### 9.3 存储原则

-   ResearchOS 自有笔记应存储在 ResearchOS 自己的数据库/文件存储体系。
-   不应为了"兼容 Zotero"而强行限制 ResearchOS 笔记长度和结构。
-   对需要写回 Zotero 的内容，应设置明确的类型和长度/字段映射规则。
-   外部同步失败不应导致 ResearchOS 本地笔记丢失。
-   用户解绑 Zotero 后，ResearchOS 自有笔记仍应可用。

------------------------------------------------------------------------

## 10. 批注同步策略

### 10.1 首期：只读导入

建议先实现：

1.  获取 Zotero Annotation；
2.  转换为统一 Annotation；
3.  保存外部 ID 和版本；
4.  在 ResearchOS 阅读器中渲染；
5.  点击批注可跳转到对应页面和原文区域；
6.  对不能准确还原的批注给出提示，而不是静默显示错误位置。

首期不必将 ResearchOS 新建批注写回 Zotero。

### 10.2 后续：单向写回

在只读导入稳定后，再开放有限类型写回：

-   Highlight；
-   Underline；
-   Note / Comment。

写回前必须验证：

-   类型映射；
-   坐标转换；
-   文本锚点；
-   文件是否为同一 PDF；
-   外部条目是否仍存在；
-   用户是否拥有写权限；
-   外部版本是否发生变化。

### 10.3 再后续：双向同步

完整双向同步需要明确冲突策略：

  情况                        建议处理
  --------------------------- --------------------------------------
  Zotero 新增批注             导入 ResearchOS
  ResearchOS 新增可映射批注   按用户授权写回
  Zotero 修改批注             更新外部来源副本，保留本地修改历史
  ResearchOS 修改批注         根据版本检查后写回
  两端同时修改                标记冲突，提供用户选择
  Zotero 删除批注             标记远端删除，不直接物理删除本地历史
  ResearchOS 删除批注         先标记待同步删除，确认后再写回

不要采用"最后写入者无条件覆盖"的简单策略。至少需要外部版本、内部更新时间、同步方向和冲突状态。

### 10.4 同步状态建议

可采用：

-   `LOCAL_ONLY`
-   `REMOTE_ONLY`
-   `SYNCED`
-   `PENDING_UPLOAD`
-   `PENDING_DOWNLOAD`
-   `CONFLICT`
-   `REMOTE_DELETED`
-   `SYNC_FAILED`

同步状态应与业务对象状态分离，不要把"批注是否有效"和"是否同步成功"混为一谈。

### 10.5 删除策略

删除操作尤其需要谨慎：

-   外部删除不应立即清除 ResearchOS 本地数据；
-   本地删除是否同步到 Zotero，应要求明确授权和确认；
-   可以先使用软删除/删除标记；
-   记录删除来源、时间和外部版本；
-   需要保留审计记录和必要的恢复能力。

------------------------------------------------------------------------

## 11. PDF 阅读器与批注引擎

### 11.1 推荐方向

建议评估 PDF.js 作为 Web PDF 渲染基础，在其上构建 ResearchOS 自己的
Annotation Core 和交互层。

后端现有 PDFBox 可继续负责 PDF
解析、文本提取等任务。前端渲染与后端解析不必使用同一技术栈。

### 11.2 不建议整体复制 Zotero Reader

Zotero Reader 是成熟的 PDF/EPUB/HTML
阅读与标注实现，但直接复制或深度改造需要考虑：

-   许可证及其传染性要求；
-   内部架构与 ResearchOS 现有前端技术栈是否兼容；
-   后续升级和合并上游改动的维护成本；
-   Zotero 专有数据结构与 ResearchOS 自有模型的耦合；
-   是否会让核心阅读器被某个外部 Provider 锁定。

Zotero
相关仓库及具体文件的许可证必须逐项核对。不能仅因代码公开就直接复制到闭源或商业项目。Zotero
Reader 的相关包信息显示 AGPL-3.0，应在采用代码前进行许可证审查。

参考： - Zotero
源码与许可说明：<https://www.zotero.org/support/dev/client_coding> -
Zotero Reader：<https://github.com/zotero/reader> -
PDF.js：<https://github.com/mozilla/pdf.js>

### 11.3 建议的前端组件边界

``` text
PdfReader
  ├─ PdfDocumentView
  │    ├─ PageLayer
  │    ├─ TextLayer
  │    ├─ AnnotationLayer
  │    └─ SelectionLayer
  ├─ ReaderToolbar
  ├─ OutlinePanel（可折叠）
  ├─ AnnotationPanel（可折叠）
  ├─ NotesPanel（可折叠）
  └─ AiAssistantPanel（可折叠）
```

主 PDF
阅读区应优先占据页面空间。目录/标注面板和辅助面板应能独立折叠，避免第三方同步功能挤占阅读区域。

### 11.4 前端批注交互要求

-   文本选择后可创建高亮、下划线或批注；
-   选中原文后可触发 AI 提问；
-   选中文本提问时保存原文引用及定位；
-   自由提问不创建虚假的原文索引；
-   批注列表可跳转到 PDF 对应页和区域；
-   PDF 缩放、旋转、窗口变化后批注仍应准确定位；
-   批注颜色和类型要能区分；
-   导入批注与本地创建批注应有来源标识；
-   不支持还原的外部批注要有降级提示；
-   阅读器应在没有 Zotero 连接时正常工作。

------------------------------------------------------------------------

## 12. Zotero Desktop Local API 与 Desktop Agent（后续规划）

### 12.1 Local API 的适用场景

Zotero Local API 运行在本机 Zotero Desktop 环境中，适合：

-   读取本机 Zotero 当前登录用户的数据；
-   访问部分本地附件和 linked file；
-   处理 Web API 无法直接获取的本地文件；
-   支持本地优先或离线工作流；
-   本机批量导入和文件校验。

Local API 不是云端 API 的简单替代品。它依赖用户本机 Zotero Desktop
正常运行，且访问范围受本机当前登录状态和本地配置约束。

官方文档： - Local
API：<https://www.zotero.org/support/dev/client_coding/javascript_api> -
Web API v3：<https://www.zotero.org/support/dev/web_api/v3/start>

### 12.2 安全要求

-   Local API 不得直接暴露到公网。
-   不应让云端后端直接访问用户电脑的 localhost。
-   本地访问应由用户主动安装并运行的 Desktop Agent
    或受控本地客户端完成。
-   Agent 与云端通信应采用明确的设备注册、身份认证和权限控制。
-   本地 API 写入操作可能要求用户确认，具体行为应以当前 Zotero
    版本文档为准。
-   不应将 Local API 凭证、设备密钥或本地文件路径泄漏到浏览器端。
-   本地文件路径应视为用户隐私数据，日志中避免输出完整路径。

### 12.3 未来 Desktop Agent 架构

``` text
ResearchOS Web
      │
      ▼
ResearchOS Backend
      ▲
      │ 安全认证的设备连接
      ▼
ResearchOS Desktop Agent
      │
      ├─ Zotero Local API
      ├─ 本地 PDF / Linked Files
      ├─ 本地文件读取与哈希
      └─ 本地任务队列
```

Agent 不应只是一个把 Web API 请求转发到 localhost
的薄代理。它还可能负责本地文件访问、任务队列、断点续传、文件哈希校验、离线任务缓存和设备状态管理。

### 12.4 当前阶段的建议

本阶段只预留 Provider 抽象和必要的数据来源字段，不开发 Desktop
Agent，不将 Local API 作为 Web 版交付前置条件。

------------------------------------------------------------------------

## 13. 数据库设计检查清单

以下是建议检查的实体，不代表必须全部新建。应先与现有表结构比对。

  ---------------------------------------------------------------------------------------
  实体/表                           主要职责                 需要确认
  --------------------------------- ------------------------ ----------------------------
  `sys_user_identity`               多登录身份绑定           现有认证体系是否已有等价表

  `biz_user_integration`            Zotero 等服务授权        是否已有第三方连接模型

  `biz_external_resource_mapping`   外部资源与内部实体映射   是否已有统一外部 ID 映射

  `biz_zotero_sync_task`            导入/同步任务            是否已有通用任务体系

  `biz_zotero_sync_checkpoint`      增量同步游标/版本        是否需要单独表

  `biz_paper`                       ResearchOS 论文          优先复用现有论文表

  `biz_paper_file`                  PDF/附件文件             优先复用现有文件表

  `biz_annotation`                  统一批注                 检查现有批注模型是否足够

  `biz_note`                        ResearchOS 扩展笔记      优先复用现有笔记系统

  `biz_annotation_sync_log`         批注同步记录             可与通用同步日志整合
  ---------------------------------------------------------------------------------------

### 13.1 数据库设计原则

-   所有内部业务表使用 ResearchOS 内部 `user_id`。
-   外部 ID 必须与内部主键分离。
-   凭证加密保存。
-   重要外部数据保留来源和版本。
-   批注定位数据结构应支持扩展，避免频繁改表。
-   同步状态与业务状态分离。
-   删除操作优先软删除并保留必要审计。
-   对外部映射建立唯一约束，保证导入幂等。
-   所有新表都应纳入 Flyway 迁移，不要手工修改生产数据库结构。

------------------------------------------------------------------------

## 14. 后端代码模块建议

建议按现有项目包结构适配，不必机械采用以下命名：

``` text
com.researchos.integration
  └─ zotero
      ├─ config
      │   ├─ ZoteroProperties
      │   └─ ZoteroHttpConfig
      ├─ auth
      │   ├─ ZoteroOAuthService
      │   ├─ ZoteroCredentialService
      │   └─ ZoteroIdentityVerifier
      ├─ client
      │   ├─ ZoteroWebApiClient
      │   └─ ZoteroLocalApiClient        // 后续
      ├─ provider
      │   ├─ ZoteroProvider
      │   ├─ WebZoteroProvider
      │   └─ LocalZoteroProvider         // 后续
      ├─ dto
      │   ├─ request
      │   └─ response
      ├─ mapper
      │   ├─ ZoteroItemMapper
      │   ├─ ZoteroAttachmentMapper
      │   └─ ZoteroAnnotationMapper
      ├─ service
      │   ├─ ZoteroConnectionService
      │   ├─ ZoteroLibraryService
      │   ├─ ZoteroImportService
      │   └─ ZoteroSyncService
      ├─ task
      │   └─ ZoteroImportTask
      └─ controller
          ├─ ZoteroOAuthController
          ├─ ZoteroConnectionController
          └─ ZoteroImportController
```

### 14.1 代码职责

-   `ZoteroWebApiClient`：只负责 HTTP
    请求、Header、分页、响应解析和底层错误。
-   `WebZoteroProvider`：将 Web API 响应转换为统一业务对象。
-   `ZoteroOAuthService`：处理授权流程，不负责论文导入。
-   `ZoteroCredentialService`：加密、解密、轮换和撤销凭证。
-   `ZoteroItemMapper`：将外部文献映射为内部论文元数据。
-   `ZoteroAttachmentMapper`：处理附件映射。
-   `ZoteroAnnotationMapper`：处理批注类型、文本和坐标映射。
-   `ZoteroImportService`：编排文献、附件和批注导入。
-   `ZoteroSyncService`：后续处理增量同步和双向同步。
-   Controller：负责请求校验和返回结果，不应直接调用 Zotero HTTP API。

------------------------------------------------------------------------

## 15. 前端功能与页面流程

### 15.1 Zotero 连接设置

建议页面展示：

-   当前连接状态；
-   Zotero 用户名/用户标识；
-   授权权限范围；
-   最近同步时间；
-   最近同步结果；
-   重新授权；
-   断开连接。

不要展示 API Key 或任何凭证明文。

### 15.2 文献库导入流程

建议流程：

1.  用户进入 Zotero 导入页面。
2.  后端检查当前用户是否已连接 Zotero。
3.  展示可访问的 Library 和 Collection。
4.  用户选择导入范围。
5.  展示预计条目数量（如可获取）。
6.  用户确认导入。
7.  创建导入任务并显示进度。
8.  展示成功、跳过和失败条目。
9.  用户可查看失败原因并重试。

### 15.3 导入后文献展示

文献详情可标识来源：

-   Zotero 导入；
-   本地上传；
-   其他来源。

同时显示 Zotero 关联状态，但不要让用户误以为 ResearchOS 文献必须依赖
Zotero 才能打开。

### 15.4 阅读器批注展示

建议批注面板可筛选：

-   全部；
-   Zotero 导入；
-   ResearchOS 创建；
-   高亮；
-   下划线；
-   便签/文字批注；
-   AI 原文引用。

每条批注可显示来源、同步状态和跳转操作。不要把同步状态作为唯一视觉信息，批注本身的阅读与定位功能优先。

------------------------------------------------------------------------

## 16. 安全、隐私与合规注意事项

### 16.1 凭证安全

-   所有凭证只保存在服务端。
-   使用强加密算法和独立密钥管理。
-   日志、监控、错误追踪中脱敏。
-   前端不保存长期 API Key。
-   解绑时按策略撤销或删除凭证。
-   限制只有当前用户和授权后台任务可以使用对应连接。

### 16.2 用户数据隔离

每次读取或导入都必须校验：

-   当前登录用户；
-   Integration 所属用户；
-   Library 所属外部账号；
-   导入任务所属用户；
-   内部论文、附件和批注的访问权限。

不能仅凭前端传入的 `integration_id` 或 `paper_id` 判断访问权限。

### 16.3 文件安全

-   校验文件类型和大小；
-   防止路径穿越；
-   文件名不能直接作为磁盘路径；
-   下载地址不能直接信任；
-   对 PDF 解析失败、加密 PDF 和异常文件做隔离处理；
-   下载和解析任务设置资源上限。

### 16.4 隐私与授权透明度

-   清晰说明 ResearchOS 会读取哪些 Zotero 数据；
-   清晰说明是否会下载附件；
-   写入权限与读取权限分开；
-   用户可查看和撤销连接；
-   用户解绑后说明哪些数据仍保留在 ResearchOS；
-   避免在未经用户确认时将 ResearchOS 笔记或 AI 内容写回 Zotero。

------------------------------------------------------------------------

## 17. 测试计划

### 17.1 OAuth 与身份测试

-   正常授权；
-   用户拒绝授权；
-   回调 `state` 不匹配；
-   凭证交换失败；
-   凭证失效；
-   用户撤销授权；
-   同一个 Zotero 身份绑定不同 ResearchOS 账号；
-   用户通过不同登录方式登录后连接同一个 Zotero；
-   解绑后重新连接。

### 17.2 文献导入测试

-   空 Library；
-   大型 Library；
-   多 Collection；
-   一个条目属于多个 Collection；
-   无 DOI 条目；
-   缺少作者或年份；
-   不同 Item Type；
-   重复导入；
-   分页中断后恢复；
-   部分条目失败；
-   用户取消任务。

### 17.3 附件测试

-   有 PDF 附件；
-   无 PDF 附件；
-   多个附件；
-   linked file；
-   云端附件不可访问；
-   文件过大；
-   下载中断；
-   文件损坏；
-   重复文件；
-   PDF 加密；
-   用户解绑后文件仍可用。

### 17.4 批注测试

-   Highlight；
-   Underline；
-   Note / Comment；
-   多行选中文本；
-   同页多个批注；
-   跨页选区；
-   PDF 页面旋转；
-   缩放后定位；
-   页面尺寸不同；
-   文本重复；
-   文件版本变化；
-   无法映射的外部批注；
-   导入批注跳转；
-   ResearchOS 新建批注持久化；
-   AI 原文引用与自由提问的区分。

### 17.5 同步测试（后续阶段）

-   远端新增；
-   远端修改；
-   远端删除；
-   本地新增；
-   本地修改；
-   双端并发修改；
-   版本冲突；
-   429 限流；
-   网络中断；
-   重试幂等；
-   重复请求；
-   部分成功后的恢复。

------------------------------------------------------------------------

## 18. 分阶段实施建议

以下阶段用于指导代码研究和排期，不代表必须按固定日期执行。

### 阶段 0：现有项目代码审查

先不要编码。对照项目现有实现确认：

-   登录认证体系是否支持多身份；
-   是否已有第三方服务连接表；
-   是否已有 OAuth Client 抽象；
-   论文表、文件表、笔记表和批注表现状；
-   PDF 阅读器采用什么技术；
-   当前批注是否保存坐标、文本锚点和页码；
-   是否已有文件存储和下载服务；
-   是否已有异步任务、重试和任务进度机制；
-   是否已有外部数据源映射机制；
-   Flyway 当前版本和迁移规范。

产出：现状差距清单，标记"复用 / 扩展 / 新增 / 暂缓"。

### 阶段 1：连接与读取

实现：

1.  Zotero OAuth 授权；
2.  用户信息验证；
3.  凭证加密保存；
4.  连接状态与解绑；
5.  Web API v3 Client；
6.  Library、Collection、Item 读取；
7.  分页、限流和错误处理。

验收：用户可以连接 Zotero，并在 ResearchOS 中浏览其可访问的文献条目。

### 阶段 2：文献和 PDF 导入

实现：

1.  外部资源映射；
2.  Item Mapper；
3.  导入任务；
4.  Collection 关系；
5.  附件发现；
6.  可访问 PDF 下载；
7.  文件去重和存储；
8.  触发既有 PDF 解析流程。

验收：选定 Zotero 文献可以导入 ResearchOS，PDF 可在现有阅读器打开。

### 阶段 3：已有批注导入与展示

实现：

1.  Annotation API 读取；
2.  统一 Annotation Core；
3.  Zotero Annotation Mapper；
4.  定位信息转换；
5.  批注持久化；
6.  阅读器渲染；
7.  批注列表跳转；
8.  不支持类型的降级提示。

验收：常见高亮、下划线和文字批注可在 ResearchOS 阅读器中正确展示并跳转。

### 阶段 4：ResearchOS 自有批注

实现：

1.  本地高亮、下划线、便签和文字批注；
2.  原文定位持久化；
3.  AI 原文引用独立建模；
4.  批注与论文笔记关联；
5.  来源与同步状态展示。

验收：即使用户未连接 Zotero，也能完整使用 ResearchOS 阅读和批注能力。

### 阶段 5：有限写回

在前述功能稳定后：

1.  申请/更新写权限；
2.  实现批注写入；
3.  实现版本校验；
4.  实现幂等写入；
5.  实现失败重试；
6.  提供用户主动同步操作。

首批只支持已验证的批注类型。

### 阶段 6：双向同步与桌面端

后续再评估：

-   双向冲突解决；
-   删除同步；
-   增量同步自动化；
-   Zotero Local API；
-   ResearchOS Desktop Agent；
-   本地附件和 linked file；
-   离线任务队列。

------------------------------------------------------------------------

## 19. 周五版本的范围控制参考

如果目标是尽快交付一个可演示版本，应把"能可靠完成一个闭环"放在"功能列表看起来完整"之前。

### P0：ResearchOS 阅读与批注基础

-   现有登录不受影响；
-   PDF 阅读器可稳定使用；
-   文本选择、复制、翻译、AI 提问可用；
-   高亮、下划线、便签/文字批注可持久化；
-   批注可以跳转到原文；
-   AI 选中文本引用与自由提问区分；
-   阅读区优先展示，侧栏可折叠。

### P1：Zotero 读取导入

-   Zotero 连接/授权；
-   获取 Library、Collection 和 Item；
-   导入论文元数据；
-   获取可访问的 PDF 附件；
-   导入常见已有批注；
-   在 ResearchOS 阅读器展示批注；
-   展示来源与导入状态。

### P2：暂缓

-   ResearchOS 批注写回；
-   完整双向同步；
-   复杂冲突自动合并；
-   Desktop Agent；
-   Local API；
-   离线附件同步；
-   全量复刻 Zotero Reader。

如果 OAuth 应用凭证尚未准备好，可以使用开发专用 API Key 完成 API
联调，但不能把这一临时方案视为正式授权流程已经完成。

------------------------------------------------------------------------

## 20. 与现有 ResearchOS 代码对照时的检查表

建议逐项检查并记录现有实现位置、复用结论和待改造点。

### 20.1 认证与账号

-   [ ] 是否存在统一 `user_id`？
-   [ ] 是否支持一个用户绑定多个登录身份？
-   [ ] 是否已有第三方服务授权表？
-   [ ] 登录身份与服务授权是否混用？
-   [ ] 是否有凭证加密服务？
-   [ ] 是否有账号绑定、解绑和审计机制？

### 20.2 论文与附件

-   [ ] 是否已有论文主表？
-   [ ] 是否支持一个论文关联多个附件？
-   [ ] 是否能记录文件来源？
-   [ ] 是否支持文件哈希去重？
-   [ ] 是否有云端文件存储抽象？
-   [ ] 是否支持下载任务和断点续传？
-   [ ] 是否可以复用现有 PDF 解析流程？

### 20.3 批注与笔记

-   [ ] 是否已有统一批注表？
-   [ ] 是否保存页码和 PDF 坐标？
-   [ ] 是否保存选中文本？
-   [ ] 是否保存前后文锚点？
-   [ ] 是否支持多矩形区域？
-   [ ] 是否区分用户批注与 AI 原文引用？
-   [ ] 是否区分批注和长篇笔记？
-   [ ] 是否支持批注来源及外部 ID？
-   [ ] 是否支持同步状态和版本？

### 20.4 阅读器

-   [ ] 当前 PDF 渲染器是什么？
-   [ ] 文本层是否可选中？
-   [ ] 是否有独立 Annotation Layer？
-   [ ] 缩放/旋转后定位是否稳定？
-   [ ] 是否支持批注跳转？
-   [ ] 是否支持侧栏折叠？
-   [ ] 是否能在没有 Zotero 连接时独立工作？

### 20.5 集成与任务

-   [ ] 是否有统一 HTTP Client 配置？
-   [ ] 是否支持 API 限流和退避重试？
-   [ ] 是否已有异步任务框架？
-   [ ] 是否能记录任务进度？
-   [ ] 是否支持幂等导入？
-   [ ] 是否已有外部资源映射表？
-   [ ] 是否支持同步游标和版本？
-   [ ] 是否有统一的第三方服务错误模型？

------------------------------------------------------------------------

## 21. 关键风险与容易犯的错误

1.  **把 Zotero 登录和 Zotero 文献库授权混为一谈。** 两者是不同流程。
2.  **把 Zotero 用户名或邮箱当作稳定身份主键。**
    应使用经验证的稳定外部用户标识。
3.  **将 Zotero API JSON 直接存入核心业务表。** 应通过 DTO 和 Mapper
    转换。
4.  **把 Zotero Item Key 当作 ResearchOS 主键。** 外部 ID
    必须通过映射表关联。
5.  **假设所有 Zotero 附件都能从 Web API 下载。** linked file
    和本地附件需要单独处理。
6.  **把附件存储配额与 Annotation 数据混为一谈。** PDF
    文件存储和批注条目同步应分开考虑。
7.  **只保存选中文本，不保存定位锚点。** 这会导致批注无法可靠跳转。
8.  **把 AI 提问引用当成正式用户批注。** 两者语义和同步策略不同。
9.  **未验证坐标转换就承诺批注双向同步。**
    不同阅读器和坐标系可能导致位置偏移。
10. **无条件覆盖双端修改。** 必须有版本检查和冲突处理。
11. **把 ResearchOS 所有笔记写入 Zotero。** 长篇笔记和 AI 内容应由
    ResearchOS 自己管理。
12. **过早开发 Desktop Agent。** 应先验证 Web API 读取和导入链路。
13. **直接复制 Zotero Reader 代码而不审查许可证。**
    需要逐文件、逐依赖核对许可证及分发义务。
14. **为第三方接入重构整个现有系统。** 应先对照现有代码，优先复用。
15. **让 Zotero 连接成为阅读器的运行前提。** 用户断开连接后，ResearchOS
    已导入的数据仍应可用。

------------------------------------------------------------------------

## 22. 官方资料与进一步核对

实现前应再次查看 Zotero 当前官方文档，确认 API
参数、授权流程、字段定义和版本行为没有变化。

-   Zotero Web API
    v3：<https://www.zotero.org/support/dev/web_api/v3/start>
-   Zotero Web API v3
    Basics：<https://www.zotero.org/support/dev/web_api/v3/basics>
-   Zotero OAuth：<https://www.zotero.org/support/dev/web_api/v3/oauth>
-   Zotero Web API Write
    Requests：<https://www.zotero.org/support/dev/web_api/v3/write_requests>
-   Zotero Local API / Client API
    文档：<https://www.zotero.org/support/dev/client_coding>
-   Zotero PDF Annotation
    存储说明：<https://www.zotero.org/support/kb/annotations_in_database>
-   Zotero
    源码与许可说明：<https://www.zotero.org/support/dev/client_coding>
-   Zotero Reader 源码：<https://github.com/zotero/reader>
-   Mozilla PDF.js：<https://github.com/mozilla/pdf.js>

> 注意：官方文档可能更新。正式开发时应以当前版本文档、实际 API
> 响应和集成测试为准。特别是 OAuth 参数、附件访问能力、Local API
> 写入行为、版本控制和批注定位字段，不应仅凭本文示意实现。

------------------------------------------------------------------------

## 23. 最终建议

当前最合理的路线不是立即实现完整 Zotero
双向同步，而是先完成代码现状审查，再以最小改造验证：

**Zotero 授权 → 文献读取 → PDF 附件导入 → 已有批注导入 → ResearchOS
阅读器展示 → ResearchOS 自有批注持久化。**

在架构上提前保留：

-   统一用户身份与第三方服务授权分离；
-   ZoteroProvider 抽象；
-   外部资源 ID 映射；
-   Annotation Core 与 Zotero Mapper 分离；
-   文件来源和同步状态；
-   Web Provider 与未来 Local Provider 的扩展点。

在实现上坚持：

-   先读取，后写入；
-   先常见批注，后复杂批注；
-   先 Web API，后 Local API；
-   先单向导入，后双向同步；
-   先复用现有代码，后决定是否新增模块；
-   ResearchOS 自有笔记和核心阅读能力不依赖 Zotero 在线授权。

完成现有代码对照后，再将本文收敛为真正的建设文档、数据库迁移方案、接口定义和逐任务开发清单。
