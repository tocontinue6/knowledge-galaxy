# ResearchOS × Zotero 集成建设方案

> 文档定位：基于《ResearchOS_Zotero集成设计与实现说明.md》与当前工程代码现状，结合已确认决策形成的可执行建设方案。\
> 版本：V1.0（2026-12-22）\
> 适用范围：P0（复现 Zotero 批注能力）+ P1（Zotero 登录与只读导入闭环）。写回、双向同步、Desktop Agent、Local API 仅做架构预留。

---

## 0. 已确认决策

| 维度 | 决策 |
|---|---|
| 建设范围 | P0 + P1 全量；P2（写回、双向同步、冲突合并、Desktop Agent、Local API、离线同步）暂缓 |
| 授权方式 | Zotero OAuth 1.0a 为主路径；dev/test 提供可配置的手动 API Key 联调开关，prod 关闭 |
| Zotero 登录 | 首期同步实现。登录仅解决身份认证（首次自动创建 ResearchOS 账号，之后可设置密码）；文献库读取授权单独发起；未连接 Zotero 不影响上传、阅读、批注等全部既有能力 |
| 数据模型 | 以 V3 `biz_paper_annotation` 为基座扩展为统一批注模型；V35 新增表保留但不读不写；新增身份表、第三方连接表、外部资源映射表、导入任务明细表；凭证复用 `SecretCipher` 加密 |
| 批注能力 | 以复现 Zotero 批注功能为准：高亮、下划线、文字批注、便签、区域框选、墨迹六类全部支持；颜色用 hex 存储并保留 Zotero 原色 |
| 坐标规范 | 导入时转为现有归一化坐标（0-1，左上原点），原始 Zotero position/annotation JSON 存入 `extra` |
| 文献库范围 | 个人 Library + 已加入的群组 Library |
| 导入映射 | 用户选定目标项目；Collection 只存外部映射，不自动建文件夹；每条文献仅导入首个可访问 PDF；已映射条目跳过，DOI/标题疑似重复提示用户选择，不自动合并 |
| 任务与同步 | 复用 `biz_task`（新增 `ZOTERO_IMPORT` 任务类型）+ 导入明细表，支持取消/断点续传；首期支持用户手动触发的增量同步，不做定时自动同步 |
| 前端入口 | 设置页新增「第三方服务 · Zotero」卡片；项目导入中心（`/projects/:id/import`）增加「从 Zotero 导入」；不新增一级导航 |

---

## 1. 现状审查与差距清单

### 1.1 工程基线（已核实）

- **后端**：Spring Boot 4.1.3 / Java 17 / MyBatis-Plus 3.5.19（`mybatis-plus-spring-boot4-starter`）/ MySQL 8 + Flyway（已执行到 `V36`）/ Redis / PDFBox 3.0.8 / POI 5.2.5 / Neo4j 只读投影 / springdoc / jjwt 0.13。
- **前端**：Vue 3.5 + TypeScript + Vite 7 + Element Plus + Pinia + vue-router + `pdfjs-dist` 4.10.38；TipTap 依赖已安装但未使用。
- **契约**：统一响应 `{ code, message, data, traceId }`（`code=200` 为成功）；分页 `{ records, total, pageNum, pageSize }`；路径前缀 `/api/v1`；错误码以 `ResultCode` 与 `.trae/rules/规则.md` §4 为准。
- **存储**：`LocalFileStorage` + `STORAGE_ROOT` 环境隔离；`biz_file` 含 `storage_key`、`checksum`、`process_status`；上传、哈希去重、解析触发集中在 `FileService`；解析流水线为 `PdfParsePipeline` / `DocxParsePipeline`。
- **任务**：`biz_task` + `TaskWorker` 轮询 + 条件更新领取；当前按 `task_type` 硬编码分发（`PARSE` / `SUMMARY` / `KNOWLEDGE` / `PAPER_GRAPH` / `EMBEDDING` / `TRANSLATE` / `COLLECT_LINKS` / 图谱投影等）。
- **加密**：`com.researchos.common.security.SecretCipher`（AES-256-GCM，主密钥 `APP_SECRET_KEY`），可直接复用于 Zotero 凭证。
- **认证**：仅邮箱 + 密码 + JWT（`AuthController` `/api/v1/auth/*`，`AuthService` 按 `email` 查询）；无第三方登录、无身份映射表、无第三方服务授权表。
- **审计**：`sys_operation_log`（`AuditService`）。
- **HTTP 客户端**：无统一封装（仅 `QdrantVectorStore` 使用 `java.net.http`）。

### 1.2 论文阅读部分现状（重点核查）

- 阅读路由：`/literature/:paperId/read` → `PaperReaderView.vue`（1501 行）；组件：`PdfFlowView` / `PdfFlowPage` / `PdfToolbar` / `PdfOutlinePanel` / `PdfSelectionToolbar` / `PdfTranslatePopover` / `PdfAiPanel` / `DocxReaderPanel`。
- 批注：`biz_paper_annotation`（V3）字段 `paper_id / user_id / page_number / quote / comment / color / rects`；`rects` 为归一化坐标 JSON；接口仅 `GET/POST /api/v1/papers/{id}/annotations`、`PUT/DELETE /api/v1/annotations/{id}`；按 `user_id` 隔离。
- **关键事实**：V35 迁移脚本已合入仓库（为 `biz_paper_annotation` 增加 `pdf_id / annotation_type / status / extra` 列，并新建锚点、笔记、笔记引用、笔记关联、书签、阅读大纲、AI 引用关联等 8 张表），但后端 `note` 包为空、`PaperAnnotation` 实体未映射新列、前端 `components/note` 为空、未使用 TipTap。**V35 只有表结构，业务代码未落地。**
- 现有批注缺少：类型区分、来源标识、外部 ID/版本、同步状态、标签、前后文锚点、区域/墨迹几何、降级提示。

### 1.3 差距清单（复用 / 扩展 / 新增 / 暂缓）

| 能力 | 现状 | 结论 |
|---|---|---|
| 用户主表 `sys_user` | 邮箱+密码，`email`/`password_hash` 非空 | **扩展**：`email`、`password_hash` 改为允许 NULL，支持 Zotero 登录建号 |
| 多登录身份映射 | 无 | **新增** `sys_user_identity` |
| 第三方服务授权 | 无 | **新增** `biz_user_integration` |
| 凭证加密 | `SecretCipher` AES-256-GCM | **复用** |
| OAuth 1.0a 客户端 | 无 | **新增** `integration/zotero/auth`（HMAC-SHA1 自实现，无新依赖） |
| 统一 HTTP 客户端 | 无 | **新增** `ZoteroWebApiClient`（基于 spring-web 自带 `RestClient`） |
| Provider 抽象 | 无 | **新增** `ZoteroProvider` + `WebZoteroProvider`（`LocalZoteroProvider` 只留接口占位） |
| 外部资源映射 | 无 | **新增** `biz_external_resource_mapping`、`biz_zotero_collection` |
| 导入任务 | `biz_task` + `TaskWorker` | **复用**并扩展 `ZOTERO_IMPORT`；新增 `biz_zotero_import_job`、`biz_zotero_import_item` |
| 增量同步游标 | 无 | **新增** `biz_zotero_sync_checkpoint` |
| 论文与文件 | `biz_paper.file_id` 单文件、`biz_file` 有 checksum | **复用**：每篇仅导入首个可访问 PDF，复用 `FileService` 入库与 `PdfParsePipeline` 解析 |
| 统一批注模型 | `biz_paper_annotation` 基础字段 | **扩展**（V37）：类型/来源/同步状态/标签/锚点/外部键/排序键；V35 新增的 4 列复用为物理列，V35 其余 8 张表**弃用不读不写** |
| 阅读器渲染 | pdf.js 文本层、归一化高亮层、侧栏 | **扩展**：六类批注创建/渲染、来源与同步状态、筛选、降级提示 |
| 批注写回 / 双向同步 / Desktop Agent / Local API | 无 | **暂缓**（仅保留接口与字段扩展点） |

---

## 2. 总体架构

### 2.1 分层

```
ResearchOS 前端
  ├─ 登录页「使用 Zotero 登录」 / 回调页
  ├─ 设置页「第三方服务 · Zotero」卡片
  ├─ 项目导入中心「从 Zotero 导入」
  └─ 阅读器批注（六类 + 来源/同步状态 + 筛选/跳转）
        │
        ▼
ResearchOS 后端业务层
  ├─ auth（扩展：Zotero 登录）
  ├─ annotation（扩展：统一批注模型，不感知 Zotero JSON）
  ├─ file / literature（复用：入库、解析、去重提示）
  └─ task（复用：ZOTERO_IMPORT 分发）
        │
        ▼
Zotero 集成层 com.researchos.integration.zotero
  ├─ auth（OAuth 1.0a、凭证加解密、身份验证）
  ├─ client（Web API HTTP 封装、分页、限流重试、错误映射）
  ├─ provider（ZoteroProvider / WebZoteroProvider / LocalZoteroProvider 占位）
  ├─ mapper（Item / Attachment / Annotation / Collection 转换）
  ├─ service（连接、文献库浏览、导入编排、增量同步）
  ├─ task（导入与同步任务执行）
  └─ controller（OAuth 回调、连接、库浏览、导入任务、同步）
        │
        ▼
外部：Zotero Web API v3（个人 Library / 群组 Library）
```

### 2.2 边界原则

- 业务层（`annotation`、`literature`、`file`）只依赖内部统一模型，不读取 Zotero JSON、不判断 Zotero HTTP 状态码。
- Zotero 原始 JSON 仅保存在 `extra` 或映射表排查字段中，不作为业务查询条件。
- Zotero 登录（身份）与 Zotero 文献库连接（授权）是两条独立流程、两套凭证用途；未连接 Zotero 时阅读器与导入功能不受影响。
- 写操作接口在 Provider 中只定义不实现（`UnsupportedOperationException`），本期不开放。

### 2.3 后端包结构

```
com.researchos.integration.zotero
├── config/        ZoteroProperties、ZoteroHttpConfig、ZoteroOAuthConfig
├── auth/          ZoteroOAuthService、ZoteroCredentialService、ZoteroIdentityVerifier、ZoteroOAuthStateStore
├── client/        ZoteroWebApiClient、ZoteroHttpException、ZoteroErrorCode
├── provider/      ZoteroProvider、WebZoteroProvider、LocalZoteroProvider（占位）
├── mapper/        ZoteroItemMapper、ZoteroAttachmentMapper、ZoteroAnnotationMapper、ZoteroCollectionMapper
├── service/       ZoteroConnectionService、ZoteroLibraryService、ZoteroImportService、ZoteroSyncService
├── task/          ZoteroImportTaskHandler
├── entity/        UserIntegration、ExternalResourceMapping、ZoteroCollection、ZoteroImportJob、ZoteroImportItem、ZoteroSyncCheckpoint
├── mapper/        （MyBatis-Plus Mapper，注释写明「查询显式带 deleted = 0」）
├── dto/           request / response
└── controller/    ZoteroOAuthController、ZoteroConnectionController、ZoteroLibraryController、ZoteroImportController
```

`auth` 域扩展：`SysUserIdentity`、`SysUserIdentityMapper`、`ZoteroLoginService`（或并入 `AuthService`），`AuthController` 新增 Zotero 登录发起/回调/换取令牌接口。

---

## 3. 身份与授权设计

### 3.1 统一回调与状态管理

Zotero OAuth 1.0a 应用通常只注册一个回调地址，因此**登录与文献库连接共用同一回调端点**：

- 统一回调：`GET /api/v1/zotero/oauth/callback?oauth_token=&oauth_verifier=`
- 发起时生成 `state` 与临时凭证，写入 Redis：`zotero:oauth:state:{state}` → `{ scene: LOGIN | CONNECT, userId?, requestToken, requestSecret, createdAt }`，TTL 10 分钟，使用后立即删除。
- 回调时按 `state` 找回场景与 `requestToken/requestSecret`，校验 `oauth_token` 一致后交换 Access Token。
- OAuth 1.0a 签名（HMAC-SHA1）与请求令牌/访问令牌交换由 `ZoteroOAuthService` 自实现（`javax.crypto.Mac`），不引入第三方 OAuth 库。

### 3.2 流程 A：使用 Zotero 登录 ResearchOS

```
前端点击「使用 Zotero 登录」
  → GET /api/v1/auth/zotero/authorize
  → 后端生成 request token + state，返回 Zotero 授权页 URL（302 或 JSON）
  → 用户在 Zotero 确认授权
  → Zotero 回调 GET /api/v1/zotero/oauth/callback（scene=LOGIN）
  → 后端校验 state，交换 access token
  → 调用 GET /keys/current 获取 userID / username（仅身份，不读取文献库）
  → 查 sys_user_identity(provider='ZOTERO', provider_user_id=userID)
       ├─ 已绑定 → 取 user_id
       └─ 未绑定 → 自动创建 sys_user（email=NULL, password_hash=NULL, display_name=username）
                  + 写 sys_user_identity + 审计 LOGIN_BIND
  → 生成一次性 login code 存 Redis（60s）
  → 302 跳转前端 /auth/zotero/callback?code=xxx
  → 前端 POST /api/v1/auth/zotero/exchange { code } 换取现有格式 AuthResponse（accessToken/refreshToken）
```

规则：
1. 同一 Zotero 身份已绑定其他 ResearchOS 账号时，不得覆盖或自动合并，返回 `42221`。
2. 同邮箱不作为自动绑定依据（Zotero 用户信息可能无邮箱或不可验证）。
3. 自动创建的账号 `email` 与 `password_hash` 为空；`AuthService.login` 遇到 `password_hash` 为空直接按凭证错误处理；用户可在安全设置中补设邮箱与密码。
4. 登录获得的 access token 仅用于身份确认，不写入 `biz_user_integration`，不用于读取文献库。

### 3.3 流程 B：连接 Zotero 文献库（服务授权）

```
已登录用户在设置页点击「连接 Zotero 文献库」
  → POST /api/v1/zotero/connections/authorize
  → 后端生成 state + request token，返回授权 URL
  → Zotero 回调（scene=CONNECT，携带 userId）
  → 交换 access token → 调用 GET /keys/current 取 userID / username
  → 加密保存到 biz_user_integration（credential_type=OAUTH1，status=ACTIVE）
  → 审计 CONNECT_ZOTERO → 前端刷新连接卡片
```

- 唯一约束 `(user_id, provider, external_user_id, deleted)`：允许一个用户连接多个 Zotero 账号；重复连接同一账号则更新凭证与状态。
- 首期只申请读取权限；权限范围写入 `permission_scope`。
- 断开连接：`DELETE /api/v1/zotero/connections/{id}` → 状态置 `REVOKED`，清空密文（或保留密文但置 REVOKED，按策略二选一：**清空密文**），写审计 `DISCONNECT_ZOTERO`；**不删除**已导入的论文、文件与批注。

### 3.4 开发/测试期 API Key 开关

- 环境变量 `ZOTERO_DEV_API_KEY_ENABLED`（默认 `false`），仅 `dev`/`test` 生效，`prod` 启动时强制忽略并告警。
- 开关开启时允许 `POST /api/v1/zotero/connections/api-key { apiKey }`：调用 `GET /keys/current` 校验后以 `credential_type=API_KEY` 加密保存；前端仅在开关开启时显示「使用 API Key 连接（仅开发环境）」。
- API Key 凭证与 OAuth 凭证走同一 `ZoteroCredentialService` 解密/注入请求头逻辑。

### 3.5 账号绑定/解绑规则

- 登录与绑定是两个明确操作；已登录用户可在设置页「登录方式」中绑定/解绑 Zotero 身份。
- 解绑前校验用户是否仍有其他可用登录方式（邮箱密码或其他身份），否则拒绝并提示先设置密码或绑定其他方式（返回 `42200`）。
- 所有连接/断开/绑定/解绑/登录写 `sys_operation_log`，不记录凭证明文。

### 3.6 凭证安全

- 统一使用 `SecretCipher.encrypt/decrypt`（AES-256-GCM，`APP_SECRET_KEY`）；密文以 `VARBINARY` 存储。
- 凭证只在服务端解密使用；接口、日志、异常堆栈、URL 一律不出现明文或密文；仅返回 `external_username`、`status`、`permission_scope`、`last_sync_at` 等展示字段。
- 凭证失效（上游 401/403）时连接状态置 `EXPIRED`/`ERROR`，前端提示重新授权。

---

## 4. 数据模型设计

> 迁移从 `V37` 起（当前最大 `V36`）；已执行脚本禁止修改。所有新表遵守：主键 `BIGINT UNSIGNED AUTO_INCREMENT`、必备 `created_at/updated_at/deleted`、软删除 `deleted = id`、唯一键包含 `deleted`、查询显式 `deleted = 0`、不建物理外键（与现行规则一致，除 V35 历史脚本外，新表不新增 FK）。

### 4.1 V35 处置

- `biz_paper_annotation` 上 V35 新增的 `pdf_id / annotation_type / status / extra` 四列**复用为统一批注模型的物理列**（`annotation_type` 承载六类批注类型、`extra` 承载墨迹路径与原始 Zotero JSON、`status` 承载 `ACTIVE / INVALIDATED` 等业务状态）。
- V35 其余 8 张表（`biz_paper_annotation_anchor`、`biz_paper_note`、`biz_note_annotation_ref`、`biz_note_relation`、`biz_pdf_bookmark`、`biz_user_outline`、`biz_annotation_ai_ref` 及 `biz_conversation.paper_id`）**保留在库中但不读不写**，本期不实现、不清理。

### 4.2 新增/变更表清单

| 表 | 作用 | 关键字段 | 唯一约束 |
|---|---|---|---|
| `sys_user`（改） | 支持无邮箱/无密码的第三方登录账号 | `email`、`password_hash` 改为 NULL 允许 | 保持 `uk_sys_user_email (email, deleted)`（MySQL 允许多个 NULL） |
| `sys_user_identity`（新） | 登录身份映射 | `user_id`、`provider`、`provider_user_id`、`provider_username` | `(provider, provider_user_id, deleted)` |
| `biz_user_integration`（新） | 第三方服务授权连接 | `user_id`、`provider`、`external_user_id`、`external_username`、`credential_type`、`credential_encrypted`、`permission_scope`、`status`、`last_sync_at`、`last_sync_status`、`last_sync_message` | `(user_id, provider, external_user_id, deleted)` |
| `biz_external_resource_mapping`（新） | 外部资源与内部实体映射 | `user_id`、`integration_id`、`provider`、`external_library_type`、`external_library_id`、`external_key`、`external_version`、`internal_type`、`internal_id`、`sync_status`、`last_synced_at`、`extra` | `(provider, external_library_type, external_library_id, external_key, internal_type, deleted)` |
| `biz_zotero_collection`（新） | Zotero Collection 层级与归属 | `user_id`、`integration_id`、`library_type`、`library_id`、`collection_key`、`parent_key`、`name`、`item_count`、`synced_at` | `(integration_id, library_type, library_id, collection_key, deleted)` |
| `biz_zotero_import_job`（新） | 导入批次明细 | `user_id`、`project_id`、`integration_id`、`task_id`、`library_type`、`library_id`、`scope_type`、`scope_json`、`status`、`stage`、`total_items`、`processed_items`、`success_count`、`skipped_count`、`failed_count`、`error_summary`、`started_at`、`finished_at` | `uk_job_task (task_id, deleted)` |
| `biz_zotero_import_item`（新） | 批次内逐条结果（断点续传/失败重试） | `job_id`、`external_key`、`item_type`、`title`、`status`、`error_code`、`error_message`、`paper_id` | `(job_id, external_key, item_type, deleted)` |
| `biz_zotero_sync_checkpoint`（新） | 增量同步游标 | `integration_id`、`library_type`、`library_id`、`library_version`、`last_sync_at` | `(integration_id, library_type, library_id, deleted)` |
| `biz_paper_annotation`（扩） | 统一批注模型 | 见 4.3 | 沿用现有索引并补充 |

### 4.3 批注表扩展（V37 草案）

```sql
-- 1. sys_user 支持无邮箱/无密码的第三方登录账号
ALTER TABLE sys_user
    MODIFY COLUMN email VARCHAR(128) NULL,
    MODIFY COLUMN password_hash VARCHAR(100) NULL;

-- 2. 登录身份映射
CREATE TABLE sys_user_identity (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id           BIGINT UNSIGNED NOT NULL,
    provider          VARCHAR(32)     NOT NULL COMMENT 'EMAIL / ZOTERO / GOOGLE / GITHUB',
    provider_user_id  VARCHAR(128)    NOT NULL,
    provider_username VARCHAR(128)    NULL,
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted           BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_identity_provider (provider, provider_user_id, deleted),
    KEY idx_user_identity_user (user_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '登录身份映射';

-- 3. 第三方服务授权连接
CREATE TABLE biz_user_integration (
    id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id               BIGINT UNSIGNED NOT NULL,
    provider              VARCHAR(32)     NOT NULL DEFAULT 'ZOTERO',
    external_user_id      VARCHAR(128)    NOT NULL,
    external_username     VARCHAR(128)    NULL,
    credential_type       VARCHAR(32)     NOT NULL COMMENT 'OAUTH1 / API_KEY',
    credential_encrypted  VARBINARY(2048) NULL COMMENT 'AES-256-GCM 密文（SecretCipher）',
    permission_scope      VARCHAR(255)    NULL,
    status                VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / EXPIRED / REVOKED / ERROR',
    last_sync_at          DATETIME(3)     NULL,
    last_sync_status      VARCHAR(32)     NULL,
    last_sync_message     VARCHAR(500)    NULL,
    created_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted               BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_integration (user_id, provider, external_user_id, deleted),
    KEY idx_user_integration_status (user_id, provider, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '第三方服务授权连接';

-- 4. 外部资源映射
CREATE TABLE biz_external_resource_mapping (
    id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id                BIGINT UNSIGNED NOT NULL,
    integration_id         BIGINT UNSIGNED NOT NULL,
    provider               VARCHAR(32)     NOT NULL DEFAULT 'ZOTERO',
    external_library_type  VARCHAR(16)     NOT NULL COMMENT 'USER / GROUP',
    external_library_id    VARCHAR(64)     NOT NULL,
    external_key           VARCHAR(64)     NOT NULL,
    external_version       BIGINT          NULL,
    internal_type          VARCHAR(32)     NOT NULL COMMENT 'PAPER / FILE / ANNOTATION / ATTACHMENT / COLLECTION',
    internal_id            BIGINT UNSIGNED NOT NULL DEFAULT 0,
    sync_status            VARCHAR(32)     NOT NULL DEFAULT 'SYNCED',
    last_synced_at         DATETIME(3)     NULL,
    extra                  JSON            NULL,
    created_at             DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at             DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted                BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_external_mapping (provider, external_library_type, external_library_id, external_key, internal_type, deleted),
    KEY idx_external_mapping_internal (internal_type, internal_id, deleted),
    KEY idx_external_mapping_integration (integration_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '外部资源与内部实体映射';

-- 5. Zotero Collection
CREATE TABLE biz_zotero_collection (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    integration_id  BIGINT UNSIGNED NOT NULL,
    library_type    VARCHAR(16)     NOT NULL,
    library_id      VARCHAR(64)     NOT NULL,
    collection_key  VARCHAR(64)     NOT NULL,
    parent_key      VARCHAR(64)     NULL,
    name            VARCHAR(255)    NOT NULL,
    item_count      INT             NOT NULL DEFAULT 0,
    synced_at       DATETIME(3)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_zotero_collection (integration_id, library_type, library_id, collection_key, deleted),
    KEY idx_zotero_collection_library (integration_id, library_type, library_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero Collection 层级映射';

-- 6. 导入任务明细
CREATE TABLE biz_zotero_import_job (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NOT NULL,
    integration_id  BIGINT UNSIGNED NOT NULL,
    task_id         BIGINT UNSIGNED NULL,
    library_type    VARCHAR(16)     NOT NULL,
    library_id      VARCHAR(64)     NOT NULL,
    scope_type      VARCHAR(16)     NOT NULL COMMENT 'ALL / COLLECTION / ITEMS',
    scope_json      JSON            NULL,
    status          VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RUNNING / PARTIAL_SUCCESS / SUCCEEDED / FAILED / CANCELLED',
    stage           VARCHAR(32)     NOT NULL DEFAULT 'METADATA' COMMENT 'METADATA / ATTACHMENT / ANNOTATION / DONE',
    total_items     INT             NOT NULL DEFAULT 0,
    processed_items INT             NOT NULL DEFAULT 0,
    success_count   INT             NOT NULL DEFAULT 0,
    skipped_count   INT             NOT NULL DEFAULT 0,
    failed_count    INT             NOT NULL DEFAULT 0,
    error_summary   VARCHAR(500)    NULL,
    started_at      DATETIME(3)     NULL,
    finished_at     DATETIME(3)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_import_job_task (task_id, deleted),
    KEY idx_import_job_project (project_id, user_id, created_at),
    KEY idx_import_job_integration (integration_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 导入任务明细';

CREATE TABLE biz_zotero_import_item (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    job_id        BIGINT UNSIGNED NOT NULL,
    external_key  VARCHAR(64)     NOT NULL,
    item_type     VARCHAR(32)     NOT NULL COMMENT 'ITEM / ATTACHMENT / ANNOTATION',
    title         VARCHAR(500)    NULL,
    status        VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCEEDED / SKIPPED / FAILED / CANCELLED',
    error_code    VARCHAR(64)     NULL,
    error_message VARCHAR(500)    NULL,
    paper_id      BIGINT UNSIGNED NULL,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_import_item (job_id, external_key, item_type, deleted),
    KEY idx_import_item_job_status (job_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 导入条目明细';

-- 7. 同步游标
CREATE TABLE biz_zotero_sync_checkpoint (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    integration_id   BIGINT UNSIGNED NOT NULL,
    library_type     VARCHAR(16)     NOT NULL,
    library_id       VARCHAR(64)     NOT NULL,
    library_version  BIGINT          NOT NULL DEFAULT 0,
    last_sync_at     DATETIME(3)     NULL,
    created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted          BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sync_checkpoint (integration_id, library_type, library_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 增量同步游标';

-- 8. 统一批注模型扩展（复用 V35 已加的 pdf_id / annotation_type / status / extra 列）
ALTER TABLE biz_paper_annotation
    ADD COLUMN source               VARCHAR(32)  NOT NULL DEFAULT 'LOCAL' COMMENT 'LOCAL / ZOTERO',
    ADD COLUMN sync_status          VARCHAR(32)  NOT NULL DEFAULT 'LOCAL_ONLY' COMMENT 'LOCAL_ONLY / SYNCED / REMOTE_DELETED / SYNC_FAILED / CONFLICT',
    ADD COLUMN tags                 JSON         NULL COMMENT '批注标签',
    ADD COLUMN page_width           DECIMAL(10,2) NULL COMMENT '定位时页面宽度（PDF pt）',
    ADD COLUMN page_height          DECIMAL(10,2) NULL COMMENT '定位时页面高度（PDF pt）',
    ADD COLUMN prefix_text          VARCHAR(500) NULL COMMENT '选中文本前文锚点',
    ADD COLUMN suffix_text          VARCHAR(500) NULL COMMENT '选中文本后文锚点',
    ADD COLUMN text_offset_start    INT          NULL,
    ADD COLUMN text_offset_end      INT          NULL,
    ADD COLUMN pdf_file_hash        VARCHAR(128) NULL COMMENT '定位依据的 PDF 文件哈希',
    ADD COLUMN annotation_sort_index VARCHAR(128) NULL COMMENT 'Zotero annotationSortIndex，排序与降级定位',
    ADD KEY idx_annotation_source (paper_id, user_id, source, deleted),
    ADD KEY idx_annotation_sort (paper_id, user_id, page_number, annotation_sort_index);
```

> 说明：`quote` 列继续承载选中文本（Zotero `annotationText`）；`comment` 承载评论/文字内容（Zotero `annotationComment`）；`rects` 存归一化矩形数组；`extra` 存 `{"zoteroRaw": {...}, "inkPaths": [[...]], "areaRect": {...}}` 等扩展几何与原始 JSON。

### 4.4 数据隔离与幂等

- 所有表带 `user_id`（导入批次另带 `project_id`），服务端每条查询显式带 `user_id = 当前用户 AND deleted = 0`。
- 外部映射唯一键保证重复导入同一 Zotero 条目/附件/批注不产生重复记录；映射写入与业务写入同事务。
- 同步状态与业务状态分离：`biz_paper_annotation.status`（业务有效状态）与 `sync_status`（同步状态）互不混用。

---

## 5. 后端设计与接口契约

### 5.1 Provider 抽象

```java
public interface ZoteroProvider {
    ZoteroCurrentUser getCurrentUser(ZoteroConnection connection);
    List<ZoteroLibrary> getLibraries(ZoteroConnection connection);
    List<ZoteroCollection> getCollections(ZoteroConnection connection, String libraryType, String libraryId);
    List<ZoteroItem> getItems(ZoteroConnection connection, ZoteroQuery query);
    ZoteroItem getItem(ZoteroConnection connection, String libraryType, String libraryId, String itemKey);
    List<ZoteroItem> getChildren(ZoteroConnection connection, String libraryType, String libraryId, String itemKey);
    List<ZoteroAnnotation> getAnnotations(ZoteroConnection connection, String libraryType, String libraryId, String itemKey);
    ZoteroAttachmentContent downloadFile(ZoteroConnection connection, String libraryType, String libraryId, String attachmentKey);

    // 以下写接口本期只定义不实现
    ZoteroWriteResult createAnnotation(ZoteroConnection connection, ZoteroAnnotationCreateRequest request);
    ZoteroWriteResult updateAnnotation(ZoteroConnection connection, ZoteroAnnotationUpdateRequest request);
    ZoteroWriteResult deleteAnnotation(ZoteroConnection connection, String annotationKey, String version);
}
```

- `ZoteroWebApiClient` 基于 Spring `RestClient`：负责 Base URL、鉴权头（`Zotero-API-Key` 或 OAuth `Authorization: OAuth ...`）、`Zotero-API-Version: 3`、分页（`limit`/`start`/`Total-Results`）、版本头（`Last-Modified-Version`、`If-Modified-Since-Version`）、超时、429/5xx 退避重试（最多 3 次，尊重 `Retry-After`/`Backoff`）、错误映射。
- `WebZoteroProvider` 将 Web API DTO 转为内部统一业务对象，业务层不接触 HTTP/JSON。
- `LocalZoteroProvider` 仅保留类与 `UnsupportedOperationException`，不注册为 Bean。
- 错误模型 `ZoteroErrorCode`：`AUTH_INVALID / PERMISSION_DENIED / RATE_LIMITED / REMOTE_NOT_FOUND / REMOTE_CONFLICT / REMOTE_UNAVAILABLE / NETWORK_ERROR / MAPPING_ERROR`，统一映射为「可读文案 + 可操作建议 + 是否可重试」。
- 日志只记录请求类型、状态码、耗时、任务 ID，不记录凭证、完整响应体与本地路径。

### 5.2 接口清单（均返回统一响应体，前缀 `/api/v1`）

**认证（Zotero 登录）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/auth/zotero/authorize` | 生成 state 与 request token，返回授权 URL（或 302） |
| GET | `/zotero/oauth/callback` | 统一回调（scene=LOGIN / CONNECT），校验 state，交换令牌 |
| POST | `/auth/zotero/exchange` | `{ code }` 一次性登录码换取 `AuthResponse` |
| POST | `/auth/zotero/bind` | 已登录用户绑定 Zotero 身份（发起授权，scene=BIND） |
| DELETE | `/auth/zotero/bind` | 解绑 Zotero 身份（校验是否保留其他登录方式） |
| GET | `/auth/zotero/identities` | 当前用户已绑定的登录方式列表 |

**第三方服务连接**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/zotero/connections` | 当前用户的 Zotero 连接列表（状态/用户名/授权范围/最近同步） |
| POST | `/zotero/connections/authorize` | 发起文献库授权连接（scene=CONNECT） |
| POST | `/zotero/connections/api-key` | 开发期 API Key 连接（仅 `ZOTERO_DEV_API_KEY_ENABLED` 时可用） |
| POST | `/zotero/connections/{id}/reauthorize` | 重新授权（状态 EXPIRED/ERROR 时） |
| DELETE | `/zotero/connections/{id}` | 断开连接（不删已导入数据） |

**文献库浏览（只读）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/zotero/library?integrationId=` | 可访问的 Library 列表（个人 + 群组）与同步状态 |
| GET | `/zotero/collections?integrationId=&libraryType=&libraryId=` | Collection 列表及层级（`parentKey`） |
| GET | `/zotero/items?integrationId=&libraryType=&libraryId=&collectionKey=&page=&pageSize=` | 条目分页浏览（标题/作者/年份/类型/是否有 PDF/是否已导入） |
| GET | `/zotero/items/{itemKey}` | 条目详情（含附件与批注摘要） |

**导入与同步**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/projects/{projectId}/zotero/import` | 创建导入任务（`integrationId / libraryType / libraryId / scopeType / collectionKey? / itemKeys? / includeAnnotations / refreshMetadata`）→ 返回 `jobId / taskId` |
| GET | `/projects/{projectId}/zotero/import-jobs` | 项目导入批次列表 |
| GET | `/zotero/import-jobs/{jobId}` | 批次进度与逐条结果（分页） |
| POST | `/zotero/import-jobs/{jobId}/cancel` | 取消任务（批次间生效） |
| POST | `/zotero/import-jobs/{jobId}/retry-failed` | 仅重试失败条目 |
| POST | `/zotero/connections/{id}/sync` | 手动增量同步（按 checkpoint 版本拉取变更条目与新批注） |

**批注（扩展现有）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/papers/{id}/annotations` | 扩展筛选参数：`type`、`source`、`tag`；响应新增 `annotationType / source / syncStatus / tags / pageWidth / pageHeight / sortIndex` |
| POST | `/papers/{id}/annotations` | 新增六类批注（请求新增 `annotationType`、hex `color`、`tags`、`extra`、锚点字段） |
| PUT | `/annotations/{annotationId}` | 更新内容/颜色/标签（仅 LOCAL 来源可改；ZOTERO 导入的批注只读，提示） |
| DELETE | `/annotations/{annotationId}` | 软删除（仅 LOCAL 来源；ZOTERO 导入的批注不提供删除） |

### 5.3 错误码新增（需同步 `ResultCode`、规则 §4、前端提示三处）

| HTTP | code | 常量 | 场景 |
|---|---|---|---|
| 422 | 42220 | `ZOTERO_NOT_CONNECTED` | 未连接 Zotero 或连接已失效 |
| 422 | 42221 | `ZOTERO_AUTH_FAILED` | 授权失败、state 不匹配、身份已绑定其他账号 |
| 422 | 42222 | `ZOTERO_PERMISSION_DENIED` | 授权范围不足 |
| 409 | 40910 | `ZOTERO_IMPORT_RUNNING` | 同一用户/项目已有进行中的导入任务 |
| 429 | 42910 | `ZOTERO_RATE_LIMITED` | Zotero 上游限流 |
| 500 | 50004 | `ZOTERO_API_ERROR` | 上游不可用、映射失败等（对外泛化文案） |

### 5.4 导入任务执行流程（`ZOTERO_IMPORT`）

1. 创建任务：`biz_task`（`task_type=ZOTERO_IMPORT`，`business_id=jobId`，`dedup_key` 防同项目并发）+ `biz_zotero_import_job`（PENDING）+ 审计。
2. `TaskWorker` 新增分发分支 `ZOTERO_IMPORT` → `ZoteroImportTaskHandler.execute(task)`；批次间检查 `job.status == CANCELLED` 即中止并保留已完成结果。
3. 阶段一（METADATA）：分页拉取条目（`scope` 为 ALL / COLLECTION / ITEMS），逐条：
   - 查映射表：已映射且未要求刷新 → 记 `SKIPPED`；
   - 元数据映射（标题/作者/摘要/年份/期刊/DOI/URL/标签/条目类型，缺字段容错）；写原始 JSON 到映射表 `extra`；
   - DOI/标题与项目内已有论文疑似重复 → 记 `SKIPPED` 并标注 `DUPLICATE_SUSPECTED`，交由前端提示用户选择（不自动合并）；
   - 创建 `biz_paper` + `biz_project_paper` + 映射记录（同一事务）；触发 `KNOWLEDGE` 自动抽取沿用现有逻辑（可按项目开关）。
4. 阶段二（ATTACHMENT）：查找子附件，筛选首个可访问 PDF：
   - 通过 `downloadFile` 下载（校验大小上限、MIME、PDF 魔数、超时）；
   - 计算 SHA-256，与项目内 `biz_file.checksum` 比对去重（同项目已有相同哈希文件则复用，不重复落盘）；
   - 复用 `FileService` 的入库能力（`storageKey = projects/{projectId}/files/...`），创建 `biz_file` + 回填 `biz_paper.file_id` + 映射 `ATTACHMENT/FILE`；
   - 触发既有 `PARSE` 任务（不另造解析管线）；无可用 PDF/linked file 记 `SKIPPED` 并提示「无可用 PDF」。
5. 阶段三（ANNOTATION）：拉取条目子项中的 annotation：
   - 读取页面尺寸（下载 PDF 后用 PDFBox 读取 MediaBox，按 `pageIndex` 换算）→ 坐标归一化；
   - 六类映射 + 颜色 hex 原样保存 + 标签 + 排序键 + 原始 JSON；
   - 写 `biz_paper_annotation`（`source=ZOTERO`、`sync_status=SYNCED`）+ 映射 `ANNOTATION`；
   - 批注归属当前导入用户（`user_id`），同一条目其他用户不可见（沿用现有按用户隔离）。
6. 收尾：更新 job 状态（全部成功 `SUCCEEDED`，部分失败 `PARTIAL_SUCCESS`，全失败 `FAILED`）、进度、错误摘要；写通知（可选，复用 `NotificationService` 的 `SYSTEM` 类型）。

### 5.5 增量同步（手动触发）

- `POST /zotero/connections/{id}/sync`：创建 `ZOTERO_SYNC` 任务（可复用 `ZOTERO_IMPORT` 任务类型加 `scopeType=SYNC`，避免新增过多类型）。
- 读取 `biz_zotero_sync_checkpoint.library_version`，调用 Zotero 增量接口（`If-Modified-Since-Version` 或 `since` 参数，按官方文档为准）拉取变更条目/批注。
- 仅对已映射条目执行元数据刷新与新增批注导入；新增条目按「已映射跳过」规则不自动导入（用户可在导入中心重新选择）。
- 成功后推进 checkpoint（失败不推进）；记录 `last_sync_at / last_sync_status / last_sync_message`。
- 首期不做自动定时同步与冲突合并。

---

## 6. 批注模型与 Zotero 映射

### 6.1 统一批注类型

| 内部类型 | 含义 | 对应 Zotero `annotationType` | 几何/定位 |
|---|---|---|---|
| `HIGHLIGHT` | 高亮 | `highlight` | 归一化多矩形 `rects` + 文本锚点 |
| `UNDERLINE` | 下划线 | `underline` | 归一化多矩形 `rects` + 文本锚点 |
| `TEXT` | 文字批注 | `text` | 归一化点/矩形 + 文本锚点 |
| `NOTE` | 便签 | `note` | 挂载条目，可无页码/坐标（`pageNumber` 可空需评估，沿用现有 NOT NULL 则记 1 并标记无定位） |
| `AREA` | 区域框选 | `image` | 归一化矩形（`rects`），原始 `annotationPosition` 存 `extra` |
| `INK` | 墨迹 | `ink` | 归一化路径点序列存 `extra.inkPaths` |

- 颜色：以 hex 存储（如 `#ffd400`）；前端色板同时提供 Zotero 默认 5 色（黄/红/绿/蓝/紫）与现有色；存量枚举值（`BLUE` 等）继续兼容读取。
- 标签：`tags` JSON 数组。
- 来源：`source = LOCAL | ZOTERO`；同步状态：`LOCAL_ONLY | SYNCED`（首期），预留 `REMOTE_DELETED / SYNC_FAILED / CONFLICT`。
- Zotero 导入批注在 ResearchOS 中只读（不可编辑/删除），本地批注可编辑/删除；两者在侧栏区分展示。

### 6.2 坐标转换

Zotero `annotationPosition`（JSON 字符串）中 `rects` 为 PDF 点坐标，原点左下、y 向上，基于页面 MediaBox 尺寸：

```
给定页面宽 W、高 H，矩形 [x1, y1, x2, y2]：
  left   = min(x1, x2) / W
  top    = 1 - max(y1, y2) / H
  width  = |x2 - x1| / W
  height = |y2 - y1| / H
```

- 转换后与现有 `rects` 结构 `{x, y, width, height}`（0-1）一致。
- `pageIndex` 为 0 起，内部 `page_number` 为 1 起：`pageNumber = pageIndex + 1`。
- `ink` 的 `paths` 为点组，逐点按同一公式转换后写入 `extra.inkPaths`。
- 页面旋转（`/Rotate`）场景需按页面旋转角做坐标换算；实施时以真实样例验证，不凭假设上线。
- 保存 `page_width / page_height / pdf_file_hash`：PDF 文件变化或哈希不匹配时，前端按文本锚点（`quote` + `prefix/suffix`）降级定位，仍无法定位则提示「定位信息已失效」。
- 禁止把浏览器视口像素作为持久化坐标。

### 6.3 文本锚点

- `quote`：Zotero `annotationText`（选中原文）。
- `prefix_text / suffix_text`：导入时基于 PDF 页面文本层提取前后各 40-80 字符；本地创建批注时由前端文本层选区提供。
- `text_offset_start / text_offset_end`：文本层字符偏移（可选，能取到则存）。
- 降级规则：坐标命中优先；坐标失效按 `quote + prefix/suffix` 在页面文本层检索；仍失败显示降级提示，不静默错位。

### 6.4 重复与幂等

- 批注导入按 `(provider, libraryType, libraryId, annotationKey, ANNOTATION)` 唯一映射：已存在则按 `external_version` 判断是否更新（版本变大才更新），不重复创建。
- 删除：Zotero 远端删除的批注首期仅标记 `sync_status = REMOTE_DELETED` 并保留本地记录（不物理删除），阅读器可灰显或筛选隐藏。

---

## 7. 前端设计

### 7.1 目录与组件（沿用现有分层，不新增一级导航）

```
frontend/src/
├── api/zotero.ts                     # Zotero 连接/库浏览/导入/同步接口
├── api/auth.ts                       # 扩展 Zotero 登录/绑定接口
├── types/zotero.ts                   # Zotero 相关类型
├── views/auth/ZoteroCallbackView.vue # 登录回调页（code 换 token）
├── views/settings/SecurityView.vue   # 或 AccountView：新增「第三方服务 · Zotero」卡片（拆分组件）
├── components/settings/ZoteroConnectionCard.vue
├── views/import/ImportCenterView.vue # 新增「从 Zotero 导入」标签页
├── components/import/ZoteroImportPanel.vue   # Library/Collection 树 + 条目选择 + 确认
├── components/import/ZoteroImportProgress.vue# 批次进度/结果/取消/重试/同步
├── components/pdf/PdfAnnotationLayer.vue     # 批注渲染（六类，含区域/墨迹）
├── components/pdf/PdfAnnotationSidebar.vue   # 批注列表：筛选（来源/类型/标签）、跳转、降级提示
└── components/pdf/PdfAnnotationEditor.vue    # 颜色 hex 色板、标签、评论编辑
```

- 现有 `PdfSelectionToolbar` 扩展六类创建入口与 hex 色板；`PdfFlowPage` 接入 `PdfAnnotationLayer`（区域框选与墨迹绘制画布）。
- `PaperReaderView` 已 1501 行，新增能力优先拆为独立子组件，不继续堆叠；超过约 600 行的新组件必须拆分。
- 所有新增入口加 `data-feature` 标记（如 `data-feature="zotero.login"`、`zotero.import`、`zotero.connection`、`reader.annotation.area`）。

### 7.2 登录与设置页

- 登录页（`LoginView.vue`）新增「使用 Zotero 登录」按钮；回调页处理 `code` → `exchange` → 写会话 → 跳转工作台；失败展示可读原因。
- 设置页「第三方服务 · Zotero」卡片展示：连接状态、Zotero 用户名、授权范围、最近同步时间与结果、重新授权、断开连接；**不展示任何凭证明文**；开发环境显示「使用 API Key 连接」。
- 登录方式区域：展示已绑定登录方式（邮箱密码 / Zotero），支持绑定与解绑；解绑前提示至少保留一种登录方式。

### 7.3 项目导入中心

流程：进入 `/projects/:id/import` → 「从 Zotero 导入」标签 → 未连接则引导去设置页连接 → 选择连接账号与 Library（个人/群组）→ Collection 树/条目列表（显示是否已导入、是否有 PDF）→ 勾选范围 → 确认导入 → 进度轮询（`GET /zotero/import-jobs/{jobId}`）→ 结果（成功/跳过/失败、失败原因、重试失败、取消）→ 已导入论文在项目文献列表可见（来源标识「Zotero 导入」）。
- 疑似重复条目在确认前给出提示，由用户选择跳过或仍导入。
- 空态、加载态、错误态齐全；长列表分页。

### 7.4 阅读器批注

- 工具条：高亮（hex 色板）、下划线、文字批注、便签、区域框选、墨迹。
- 批注渲染：六类按类型与颜色渲染；缩放/滚动/窗口变化后保持定位（基于归一化坐标）；导入批注显示来源标识与同步状态徽章（不作为唯一视觉信息，阅读与跳转优先）。
- 批注侧栏：筛选全部 / Zotero 导入 / 本地创建 / 按类型 / 按标签；点击跳转对应页与区域；定位失效给出降级提示。
- 只读规则：ZOTERO 来源批注不可编辑、不可删除，UI 隐藏对应操作并提示来源。
- 阅读器在没有 Zotero 连接时功能完整可用；现有选区提问/翻译/目录/解释/总结保持现状（AI 原文引用不写入批注表，不伪造 PDF 批注）。

### 7.5 Mock 双模式

- `frontend/src/mocks/` 补充 Zotero 连接、Library/Collection/Item、导入进度、Zotero 批注样例；与真实接口同入口、同契约、同路由，切换只靠环境变量。
- 离线演示模式（未登录/演示账号）下可体验完整阅读与批注功能（Zotero 连接走 Mock）。

---

## 8. 安全、隐私与合规

- 凭证仅服务端保存（AES-256-GCM），接口永不回显；日志、异常、URL 脱敏；生产强制 HTTPS。
- 每次读取/导入/同步校验：当前登录用户、连接归属、Library 归属、项目归属；不信任前端传入的 `integrationId / paperId / projectId`。
- 文件安全：PDF 下载校验大小上限、MIME 与魔数、超时、临时文件清理；文件名不直接作为磁盘路径；不信任下载 URL 长期有效；加密/损坏 PDF 隔离并给出失败原因。
- 授权透明度：说明读取范围（Library/Collection/条目/附件/批注）与是否下载附件；读权限与写权限分离（首期只读）；断开连接后已导入数据保留。
- 审计：连接、断开、重新授权、登录绑定/解绑、导入、同步、取消均写 `sys_operation_log`。
- 许可证：不复制 Zotero Reader（AGPL-3.0）代码；前端继续基于现有 pdf.js 实现，不引入 AGPL 依赖。

---

## 9. 环境配置（同步 `.env.example` 与规则文档）

| 变量 | 默认 | 说明 |
|---|---|---|
| `ZOTERO_CLIENT_KEY` | 空 | Zotero OAuth 应用 Client Key |
| `ZOTERO_CLIENT_SECRET` | 空 | Zotero OAuth 应用 Client Secret（仅服务端） |
| `ZOTERO_OAUTH_CALLBACK_URL` | `http://localhost:8080/api/v1/zotero/oauth/callback` | OAuth 回调地址，需与 Zotero 应用注册一致 |
| `ZOTERO_OAUTH_BASE_URL` | `https://www.zotero.org` | 授权与令牌端点基址 |
| `ZOTERO_API_BASE_URL` | `https://api.zotero.org` | Web API v3 基址 |
| `ZOTERO_DEV_API_KEY_ENABLED` | `false` | 仅 dev/test 可开启的手动 API Key 联调开关 |
| `ZOTERO_HTTP_TIMEOUT_MS` | `15000` | HTTP 连接/读取超时 |
| `ZOTERO_IMPORT_BATCH_SIZE` | `25` | 导入分页/批处理大小 |
| `ZOTERO_MAX_PDF_SIZE_MB` | `50` | 单 PDF 下载上限（与上传上限一致） |
| `ZOTERO_OAUTH_STATE_TTL_SECONDS` | `600` | OAuth state 有效期 |

- 缺少 `ZOTERO_CLIENT_KEY/SECRET` 时不阻塞启动；登录与连接入口返回 `42220` 可读提示。
- `APP_SECRET_KEY` 约束不变（已有用户密文不得更换主密钥）。
- 生产关闭开发 API Key 入口；Swagger 仅非 prod 开放。

---

## 10. 分阶段实施计划

### P0：复现 Zotero 批注能力（基于现有阅读器）

| 切片 | 后端 | 前端 | 验收门槛 |
|---|---|---|---|
| P0-1 批注模型扩展 | V37 迁移（批注表扩展 + 新表可先只建批注部分）；`PaperAnnotation` 实体映射新列；批注接口支持六类、hex 颜色、标签、锚点、来源、同步状态；查询筛选 | `types/annotation.ts` 扩展；`PdfAnnotationLayer`/`PdfAnnotationEditor`/`PdfAnnotationSidebar` 组件；`PdfFlowPage` 渲染六类 | 编译通过；六类批注可创建/持久化/刷新后还原；缩放与窗口变化后定位不偏移；来源筛选可用 |
| P0-2 区域/墨迹/降级 | 区域矩形与墨迹路径存储（`extra.inkPaths`）；文本锚点字段 | 区域框选与墨迹绘制交互；坐标失效降级提示；批注跳转 | 区域与墨迹创建/渲染/刷新还原正确；跳转准确；降级提示可复现 |

### P1：Zotero 登录与只读导入闭环

| 切片 | 后端 | 前端 | 验收门槛 |
|---|---|---|---|
| P1-1 身份与连接 | V37 全部新表；`sys_user` 可空；`sys_user_identity`；`ZoteroOAuthService`（OAuth 1.0a）；`ZoteroCredentialService`（复用 `SecretCipher`）；`/auth/zotero/*`、`/zotero/connections/*`；dev API Key 开关；审计 | 登录页 Zotero 登录按钮；回调页；设置页连接卡片与登录方式绑定/解绑 | 正常授权登录/建号/再次登录；拒绝授权、state 不匹配、重复绑定他号均正确报错；解绑保护生效；断开连接后数据保留；凭证不回显 |
| P1-2 Web API 与库浏览 | `ZoteroWebApiClient` + `WebZoteroProvider`（分页/限流/重试/错误映射）；Library/Collection/Item/Annotation 读取接口 | 项目导入中心「从 Zotero 导入」：Library 选择、Collection 树、条目列表与勾选 | 个人与群组 Library 可读取；分页正确；429/5xx 重试与错误提示可复现；未连接时给出引导 |
| P1-3 文献与 PDF 导入 | 导入任务（`ZOTERO_IMPORT` + job/item 表）；元数据映射；疑似重复提示；首个可访问 PDF 下载/哈希去重/复用 `FileService` 入库/触发解析；取消/重试/断点续传 | 导入确认、进度轮询、结果与失败重试、取消；文献列表来源标识 | 选定 Collection/条目导入成功，论文出现在项目文献并可打开 PDF；重复导入幂等跳过；疑似重复可提示；取消/重试可用；无 PDF/linked file 有明确提示 |
| P1-4 批注导入与还原 | Zotero Annotation Mapper（六类、hex、坐标归一化、页面尺寸、文本锚点、原始 JSON、版本幂等）；批注导入与映射 | 阅读器渲染导入批注（来源/同步状态标识、只读规则、筛选、跳转、降级提示） | 常见高亮/下划线/文字批注与区域/墨迹样例正确还原并跳转；定位失效有降级提示；导入批注不可编辑删除 |
| P1-5 手动增量同步与回归 | checkpoint 表与 `sync` 接口/任务；仅更新已映射条目与新增批注 | 设置页「立即同步」与结果展示；导入中心同步入口 | 远端新增批注可同步进入；版本游标推进正确；失败不推进游标；全流程冒烟与 E2E 通过 |

每个切片收尾按现有交付门槛：后端 `mvn -DskipTests package` 成功、健康检查 `UP`；前端 `npm run build` 通过；接口冒烟脚本（新增 `scripts/check-zotero.ps1`）；关键页面截图；三角色核心路径 E2E 无 console error。

---

## 11. 测试计划

- **OAuth 与身份**：正常授权登录、拒绝授权、state 不匹配、凭证交换失败、凭证失效、用户撤销授权、同一 Zotero 身份绑定不同账号、解绑后重新连接、解绑保护、Zotero 登录后设置密码再用邮箱登录。
- **文献导入**：空 Library、大型 Library 分页、多 Collection、一条目多 Collection、无 DOI/作者/年份、不同 Item Type、重复导入、分页中断恢复、部分失败、取消任务、疑似重复提示。
- **附件**：有 PDF、无 PDF、多 PDF（取首个）、linked file、云端不可访问、超大文件、下载中断、损坏/加密 PDF、重复文件哈希去重、断开连接后文件仍可用。
- **批注**：六类批注创建与还原、多行选区、同页多批注、跨页选区、页面旋转、缩放后定位、不同页面尺寸、文本重复、文件版本变化降级、只读规则、筛选与跳转。
- **增量同步**：远端新增批注、条目版本变更、游标推进、失败不推进、429 限流与网络中断重试、幂等。
- **前端 E2E**：登录页 Zotero 登录 → 设置页连接 → 项目导入中心导入 → 文献打开阅读器 → 查看导入批注并跳转 → 创建本地六类批注 → 筛选来源 → 断开连接后阅读与批注仍可用。

---

## 12. 风险与不做清单

**风险与应对**

1. Zotero OAuth 1.0a 参数、回调、权限范围与附件访问能力以官方文档为准，实施前用真实样例核对，不凭其他 OAuth Provider 推断。
2. 群组 Library 权限与限流差异：按 Library 维度独立处理错误与限流，不阻塞个人库。
3. 坐标转换（旋转页、不同页面尺寸、ink 路径）必须用真实样例回归，验证通过前不承诺完全兼容。
4. 大批量导入耗时与资源占用：分页 + 批次上限 + 取消 + 断点续传 + 单文件大小限制。
5. V35 历史表已建但弃用：方案中明确不读写，避免与统一批注模型混用；后续如需清理另行评估。
6. Zotero 凭证失效与用户撤销授权：状态机 `ACTIVE/EXPIRED/REVOKED/ERROR` 与前端重新授权引导。

**本期不做（P2 暂缓）**

- ResearchOS 批注写回 Zotero、双向同步、复杂冲突自动合并、删除同步。
- 定时自动同步与离线多端同步。
- Zotero Desktop Local API、Desktop Agent、本地附件与 linked file 读取。
- 复刻 Zotero Reader；将 ResearchOS 长篇笔记/AI 对话写入 Zotero。
- 为接入 Zotero 重构现有认证、论文管理或阅读器核心链路。

---

## 13. 关键文件参考

- 现有批注：`backend/src/main/java/com/researchos/annotation/AnnotationController.java`、`PaperAnnotation.java`
- 认证：`backend/src/main/java/com/researchos/auth/AuthController.java`、`AuthService.java`
- 加密：`backend/src/main/java/com/researchos/common/security/SecretCipher.java`
- 文件与存储：`backend/src/main/java/com/researchos/file/FileService.java`、`file/storage/LocalFileStorage.java`
- 任务：`backend/src/main/java/com/researchos/task/TaskWorker.java`、`TaskService.java`
- 迁移：`database/migration/V3__annotations_quota_share.sql`、`V35__reader_annotation_note_system.sql`、`V36__cross_paper_knowledge.sql`
- 阅读器：`frontend/src/views/literature/PaperReaderView.vue`、`frontend/src/components/pdf/*`
- 规则：`.trae/rules/规则.md`
