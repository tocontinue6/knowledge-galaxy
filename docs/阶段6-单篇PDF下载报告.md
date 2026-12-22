# 阶段 6：单篇引用论文 PDF 下载报告

> 依据：`d:\knowledge-galaxy\引用论文自动获取_开发指令.md` §2.6–§2.9、阶段 6
> 规则：`D:\knowledge-galaxy\.trae\rules\知识图谱开发规则.md`
> 完成日期：2026-12-22

## 1. 本阶段目标与边界

- 本阶段只实现**后端单篇引用论文 PDF 下载闭环**：
  - 查找可用来源并选择版本（优先级：出版社正式版 > 作者/机构仓储版 > 预印本）；
  - 下载并校验 PDF（状态码、Content-Type、文件头、PDFBox 结构、可打开、大小、哈希）；
  - 按 §2.9 保存到项目文件夹；
  - 回写引用论文下载状态、文件信息和失败原因。
- **未提前实施**：阶段 7 后台批量下载与前端轮询、阶段 8 手动上传、阶段 9 文件与状态整合、阶段 10 联调回归。
- 入口为同步单篇接口；失败业务状态不抛 HTTP 错误，统一返回 `Result<ReferencePaperResponse>`，由 `downloadStatus` / `failureReason` 表达。
- 未改动前端代码；阶段 5 的“完成选择”弹窗行为保持不变。

## 2. 实现内容

### 2.1 新增接口

`POST /api/v1/projects/{projectId}/papers/{paperId}/reference-papers/{referenceId}/download`

- 校验登录用户与项目/论文权限（复用 `PaperService#requireAccessibleInProject`）；
- 仅允许对已学术检索匹配的引用论文下载：
  - 可下载：`matchStatus = MATCHED`，或 `matchStatus = CANDIDATE` 且 `matchConfidence != LOW`；
  - 拒绝：`UNMATCHED` / `FAILED` / 低置信度 `CANDIDATE`（返回业务错误 `42200`）。
- 返回更新后的 `ReferencePaperResponse`（含 `downloadStatus`、`fileId`、`filePath`、`fileSource`、`versionType`、`failureReason` 等）。

### 2.2 下载状态机

- 状态流转：`PENDING` → `DOWNLOADING` → `SUCCESS` 或失败状态。
- 失败状态支持：
  - `NO_OPEN_ACCESS`：只有详情页/落地页，没有可用 PDF；
  - `SUBSCRIPTION_REQUIRED`：401/403 或来源返回 HTML 登录/订阅页；
  - `DOWNLOAD_FAILED`：链接失效（404/410）、网络失败、超过大小限制、存储失败、不安全 URL 等；
  - `INVALID_PDF`：非 `%PDF-` 文件头、HTML 普通页面、PDFBox 无法打开或 0 页等。
- 失败时清空 `fileId` / `filePath` / `fileSource` / `versionType`，写入 `failureReason`（最多 500 字符），不生成空文件。
- 成功写入审计 `REFERENCE_DOWNLOAD`；失败写入审计 `REFERENCE_DOWNLOAD_FAILED`。

### 2.3 来源查找与版本优先级

- 汇总候选来源：
  1. 阶段 3 保存的 `oaUrl` / `oaLocations`（兼容 camelCase 与 snake_case）；
  2. OpenAlex 元数据（按 DOI 或 `openalexId`）；
  3. Crossref 元数据 `link`。
- 候选版本优先级：`PUBLISHER`（出版社正式版） > `REPOSITORY`（仓储版） > `PREPRINT`（预印本），排序去重后依次尝试。
- 仍按版本优先级组织，但支持失败后向下一优先级候选回退；单来源失败摘要按严重程度合并为最终失败状态。
- 常见来源名称映射为简洁 `fileSource` 标签（`ARXIV`、`CVF`、`IEEE`、`SPRINGER`、`ELSEVIER`、`WILEY`、`HINDAWI`、`PMC`、`REPOSITORY`、`PUBLISHER` 等）。

### 2.4 安全与下载校验

- SSRF 防护（`PdfUrlSafetyValidator`）：
  - 仅允许 `http` / `https`；
  - 禁止 `localhost`、`*.localhost`、`*.internal`、`metadata`、`instance-data`、`169.254.169.254`；
  - 禁止 IPv4 私网、回环、链路本地、CGNAT、文档/保留/组播网段；
  - 禁止 IPv6 `fc00::/7`、`fe80::/10`、IPv4 映射地址按 IPv4 规则判断；
  - 客户端关闭自动重定向，手动逐跳校验每个重定向目标，限制最大重定向次数。
- 下载校验：
  - 检查 HTTP 状态码；
  - 限制下载大小（默认 50 MB）与连接/请求超时；
  - 检查 `%PDF-` 文件头；
  - 使用 PDFBox 校验结构可打开且页数 > 0；
  - 计算 SHA-256，用于哈希去重。
- 失败重试：网络异常、429、5xx 进行有限次数重试（默认最多 2 次，退避 300 ms）；404/410 不重试。
- HTML 响应区分：登录/订阅页 → `SUBSCRIPTION_REQUIRED`；普通 HTML → `INVALID_PDF`。

### 2.5 存储路径与文件记录

- 存储路径规则（§2.9）：
  - `projects/{projectId}/{核心论文标题}/关联文献/{引用论文标题}.pdf`
  - 核心论文一个文件夹；标题清理非法字符、路径穿越字符、Windows 保留名及控制字符，截断长度（文件夹 80、文件名主体 100）；
  - 核心论文标题为空时回退 `核心论文-{corePaperId}`；引用标题为空时回退 `引用论文-{id}` 或 `referenceIndex`；
  - 重名自动追加 ` (2)`、` (3)`……
- 文件记录复用 `biz_file`：
  - 成功文件记录：`project_id`、`folder_id=0`、`file_name`、`file_type=PDF`、`file_size`、`storage_key`、`checksum`（SHA-256 64 位）、`process_status=COMPLETED`、`source=REFERENCE_DOWNLOAD`、`version_type`、`reference_paper_id`、`created_by`/`updated_by`；
  - 插入失败会删除已写入磁盘的文件。
- 哈希去重：同项目 `source=REFERENCE_DOWNLOAD` 且 checksum 相同且文件仍存在时，复用已有 `biz_file` 记录，不重复写盘与插入记录。
- 幂等：若引用论文已是 `SUCCESS`、`fileId` 对应文件记录存在、项目一致、`storageService.exists` 为真，则直接返回已有结果，不重复下载。
- 并发：单篇下载按 `referenceId` 加锁；文件命名/写盘使用独立锁，避免同项目并发冲突。
- `FileService`：
  - 上传去重排除 `REFERENCE_DOWNLOAD` 文件；
  - 项目文件列表排除 `REFERENCE_DOWNLOAD` 文件，避免关联引用 PDF 混入核心论文文献列表；
  - `GET /api/v1/files/{id}/download` 仍可正常取回引用 PDF。

### 2.6 配置

`application.yml` 新增 `app.reference-download`，`.env.example` 补充对应环境变量：

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `connect-timeout-ms` | `5000` | 连接超时 |
| `request-timeout-ms` | `45000` | 单次请求超时 |
| `max-size-mb` | `50` | 单文件最大大小 |
| `max-redirects` | `5` | 最大重定向跳数 |
| `max-attempts` | `2` | 可重试失败最大尝试次数 |
| `retry-backoff-ms` | `300` | 重试退避 |
| `proxy` | 沿用 `ACADEMIC_HTTP_PROXY` | 下载代理 |
| `user-agent` | `ResearchOS/1.0 (reference-pdf-fetcher)` | 下载 UA |

## 3. 数据与接口变化

### 3.1 数据库迁移

新增 `database/migration/V40__reference_download_file_source.sql`（仅增量变更）：

```sql
ALTER TABLE biz_file
    ADD COLUMN source VARCHAR(32) NOT NULL DEFAULT 'UPLOAD' COMMENT '文件来源：UPLOAD / REFERENCE_DOWNLOAD' AFTER process_status,
    ADD COLUMN version_type VARCHAR(32) NULL COMMENT '引用论文版本类型：PUBLISHER / REPOSITORY / PREPRINT' AFTER source,
    ADD COLUMN reference_paper_id BIGINT UNSIGNED NULL COMMENT '关联 biz_reference_paper.id（引用论文下载文件）' AFTER version_type,
    ADD KEY idx_biz_file_reference_paper (reference_paper_id),
    ADD KEY idx_biz_file_checksum_source (project_id, checksum, source);
```

- 已成功应用至本地运行库：Flyway 版本 `40`、`success=1`。
- 旧文件默认 `source='UPLOAD'`，兼容已有数据。
- `biz_reference_paper` 无新增列，复用既有下载状态、文件路径/来源/版本/失败原因字段。

### 3.2 接口

- 新增：`POST /api/v1/projects/{projectId}/papers/{paperId}/reference-papers/{referenceId}/download`。
- 既有 `GET /api/v1/files/{id}/download` 无需改动即可下载引用论文文件。
- `FileService` 上传、列表行为增量调整，不破坏既有核心文献功能。

## 4. 验证结果

### 4.1 自动化测试

执行命令：

```bash
cd d:/knowledge-galaxy/knowledge-galaxy/backend
mvn -q test
```

结果：**55 个测试类、274 个用例全部通过，0 失败、0 错误、0 跳过**。

本阶段新增 4 个测试类、24 个用例：

| 测试类 | 用例数 | 覆盖内容 |
| --- | --- | --- |
| `PdfUrlSafetyValidatorTest` | 2 | 非 http/https、内网/回环/元数据/IPv6 地址拒绝，公私网地址判断 |
| `ReferenceDownloadPathsTest` | 3 | 非法字符与穿越清理、Windows 保留名、长度截断、重名 `(2)`/`(3)` |
| `PdfDownloadClientTest` | 10 | 公开正式版、403 回退仓储版、仅预印本、仅详情页、404、HTML 登录页、损坏 PDF、重定向目标校验、503 重试、超大 PDF |
| `ReferenceDownloadServiceTest` | 9 | 成功落库与文件记录、无 OA/订阅失败不落文件、未匹配/低置信度拒绝、幂等、哈希去重、存储失败清理、不安全 URL 映射 |

### 4.2 真实联调

环境：本地后端 `8080`（V40）、测试项目 `6`、核心论文 `16`，真实外部开放获取来源经代理下载。

| 场景 | 结果 |
| --- | --- |
| 开放获取仓储版真实下载（ref `609`，MVTec AD，CVF PDF） | `downloadStatus=SUCCESS`，`fileId=16`，`fileSource=IEEE_COMPUTER_SOCIETY_CONFERENCE_ON_COMPUTER_VISION_AND_PATT`（联调后已补充常见来源名称归一化映射，新建下载会输出 `CVF` 等短标签），`versionType=REPOSITORY`，实际文件 4,248,056 字节、`%PDF-1.3` |
| 预印本回退真实下载（ref `597`，AnoDFDNet） | `downloadStatus=SUCCESS`，`fileId=17`，`fileSource=ARXIV`，`versionType=PREPRINT` |
| 重复下载幂等（ref `609` 再次调用） | 返回 `SUCCESS`、`fileId=16`，未新增文件记录（`REFERENCE_DOWNLOAD` 仅 1 条） |
| `GET /api/v1/files/16/download` | HTTP 200、`Content-Type: application/pdf`、返回 4,248,056 字节 `%PDF-1.3` |
| 项目文件列表隔离 | `GET /api/v1/projects/6/files` 返回 4 条核心文件（`15, 12, 11, 10`），不含引用下载文件 `16` |
| ref `608` 的 `oaUrl` 指向 HTML 页面 | `downloadStatus=INVALID_PDF`，`failureReason=来源返回 HTML 页面而非 PDF 文件`，不生成文件 |
| 未匹配引用 `ref 600` 下载 | 返回 `code=42200`，提示“该引用文献尚未完成学术检索匹配，不能下载” |
| 磁盘实际路径 | `database/storage/projects/6/FR-PatchCore_ .../关联文献/MVTec AD — A Comprehensive Real-World Dataset for Unsupervised Anomaly Detection.pdf` |
| `biz_file` 记录 | `source=REFERENCE_DOWNLOAD`、`version_type=REPOSITORY`、`reference_paper_id=609`、`process_status=COMPLETED`、SHA-256 64 位、`file_size=4248056` |

### 4.3 测试场景对照

| 指令测试场景 | 验证方式 | 结果 |
| --- | --- | --- |
| 公开正式版 | `PdfDownloadClientTest`（出版社直链 PDF 成功） | 通过 |
| 订阅版有仓储版 | `PdfDownloadClientTest`（出版社 403 → 仓储版成功） | 通过 |
| 仅预印本 | `PdfDownloadClientTest` + 真实下载 ref 597（arXiv） | 通过 |
| 仅详情页 | `PdfDownloadClientTest` | 返回 `NO_OPEN_ACCESS` |
| 链接失效 | `PdfDownloadClientTest`（404） | 返回 `DOWNLOAD_FAILED` |
| 返回 HTML 登录页 | `PdfDownloadClientTest`（HTML 登录页） | 返回 `SUBSCRIPTION_REQUIRED` |
| PDF 损坏 | `PdfDownloadClientTest`（损坏文件） | 返回 `INVALID_PDF` |
| SSRF 防护 | `PdfUrlSafetyValidatorTest` + 重定向目标校验用例 | 通过 |

## 5. 遗留问题与后续阶段

- 本阶段只提供同步单篇下载接口；后台批量下载任务、队列、进度轮询在阶段 7 实现。
- 手动上传引用论文 PDF 在阶段 8 实现。
- 对只返回落地页/详情页的来源，本阶段不做 HTML 页面抓取猜测 PDF 链接，避免误抓取与不稳定行为；只使用明确 PDF 候选。
- 真实联调产生的测试数据已按用户确认全部清空：删除项目 6 / 核心论文 16 的 32 条引用记录、2 条 `REFERENCE_DOWNLOAD` 文件记录及 2 个已下载 PDF 文件；审计流水保留。
- 阶段 5 选择弹窗的“完成选择”尚未接入阶段 6 下载调用，留待阶段 7 批量流程与前端整合时统一接入。
