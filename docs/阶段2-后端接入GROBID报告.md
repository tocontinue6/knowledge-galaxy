# 引用论文自动获取模块：阶段 2 后端接入 GROBID 报告

> 依据：`d:\knowledge-galaxy\引用论文自动获取_开发指令.md` §2.1、§2.2、§2.6、§3 阶段 2
> 执行日期：2026-12-22
> 执行范围：后端 GROBID HTTP 客户端、TEI 解析、统一对象、入库并关联核心论文、接口与测试；未改动前端与既有解析/引用逻辑。

---

## 1. 本次完成内容

1. 新增独立后端包 `com.researchos.reference`，实现 GROBID 全文本解析接口调用、TEI 安全解析、结构化对象转换、数据库入库与查询接口。
2. 新增 `POST /api/v1/projects/{projectId}/papers/{paperId}/reference-papers/extract`：对核心论文原 PDF 调用 GROBID，解析参考文献与正文引用上下文，覆盖写入引用文献记录并返回结构化列表。
3. 新增 `GET /api/v1/projects/{projectId}/papers/{paperId}/reference-papers`：查询当前项目下核心论文已提取的结构化参考文献。
4. 新增 Flyway 迁移 `V37__reference_paper.sql`，新建 `biz_reference_paper` 表；与旧 `biz_paper_reference` 完全隔离，不修改既有表与旧引用接口。
5. 新增 GROBID 配置项（默认 `http://127.0.0.1:8070`、连接/请求超时、有限重试），已同步 `.env.example` 与本地 `.env.local`。
6. 新增并运行单元测试；重启后端完成真实 GROBID + 真实接口端到端验证。

---

## 2. 新增与修改文件

### 2.1 新增后端代码

| 文件 | 说明 |
|---|---|
| `backend/src/main/java/com/researchos/reference/GrobidProperties.java` | `app.grobid.*` 配置（baseUrl、连接超时、请求超时、最大尝试次数） |
| `backend/src/main/java/com/researchos/reference/grobid/GrobidModels.java` | 统一对象：`GrobidHeader`、`GrobidReference`、`GrobidDocument` |
| `backend/src/main/java/com/researchos/reference/grobid/GrobidClient.java` | GROBID HTTP 客户端：multipart 表单字段、超时、有限重试、响应校验 |
| `backend/src/main/java/com/researchos/reference/grobid/GrobidTeiParser.java` | TEI 安全解析（禁 DOCTYPE/外部实体）、头部/参考文献/正文引用上下文提取 |
| `backend/src/main/java/com/researchos/reference/ReferencePaper.java` | `biz_reference_paper` 实体 |
| `backend/src/main/java/com/researchos/reference/mapper/ReferencePaperMapper.java` | MyBatis-Plus Mapper |
| `backend/src/main/java/com/researchos/reference/ReferencePaperService.java` | 权限校验、原 PDF 定位、GROBID 调用、事务入库、列表查询 |
| `backend/src/main/java/com/researchos/reference/ReferencePaperController.java` | 提取与列表接口 |
| `backend/src/main/java/com/researchos/reference/dto/ReferencePaperResponse.java` | 结构化参考文献响应 |
| `backend/src/main/java/com/researchos/reference/dto/ReferenceExtractionResponse.java` | 提取结果响应（头部元数据 + 参考文献列表） |

### 2.2 数据库迁移

| 文件 | 说明 |
|---|---|
| `database/migration/V37__reference_paper.sql` | 新建 `biz_reference_paper`（新增表，不修改任何既有表） |

### 2.3 配置与测试

| 文件 | 说明 |
|---|---|
| `backend/src/main/resources/application.yml` | 新增 `app.grobid.*` 配置块 |
| `.env.example`、`.env.local` | 新增 `GROBID_BASE_URL`、`GROBID_CONNECT_TIMEOUT_MS`、`GROBID_REQUEST_TIMEOUT_MS`、`GROBID_MAX_ATTEMPTS` |
| `backend/src/test/java/com/researchos/reference/grobid/GrobidTeiParserTest.java` | TEI 解析、引用上下文、页面标记清理、XXE 防护、空/损坏输入测试 |
| `backend/src/test/java/com/researchos/reference/grobid/GrobidClientTest.java` | multipart 字段校验、5xx 重试、4xx 不重试、非 TEI 响应测试（本地 HttpServer 桩） |
| `backend/src/test/java/com/researchos/reference/ReferencePaperServiceTest.java` | 权限调用、入库字段、核心论文关联、列表映射测试 |

未修改：`TaskWorker`、`FileService`、`PaperService`、`KnowledgeExtractionService`、`CitationIntentService`、旧 `PaperEnhancementController` 等既有代码。

---

## 3. 接口说明

### 3.1 提取接口

```
POST /api/v1/projects/{projectId}/papers/{paperId}/reference-papers/extract
Authorization: Bearer <token>
```

- 权限：`PaperService#requireAccessibleInProject` 校验项目归属 + 文献确属当前项目；未登录返回 401，跨项目文献返回 42200「所选文献不属于当前项目」。
- 文件：取核心论文关联的 `biz_file`，要求为 PDF 且原文件存在；原文件读取复用 `StorageService`。
- 流程：调用 GROBID `POST /api/processFulltextDocument` → 解析 TEI → 事务内软删同项目同核心论文的旧记录并写入新记录 → 返回结构化列表。
- 外部 HTTP 不占用数据库事务；重新提取保持旧记录软删可追溯。
- 响应 `data` 主要字段：
  - `projectId`、`corePaperId`
  - `headerTitle`、`headerAuthors`、`headerYear`、`headerDoi`（GROBID TEI 头部提取，缺失为 null）
  - `referenceCount`
  - `references[]`：`id`、`referenceIndex`、`teiId`、`title`、`authors[]`、`year`、`doi`、`journal`、`referenceText`、`citationContexts[]`、`matchStatus`（初始 `UNMATCHED`）、`downloadStatus`（初始 `PENDING`）等。

### 3.2 列表接口

```
GET /api/v1/projects/{projectId}/papers/{paperId}/reference-papers
Authorization: Bearer <token>
```

- 返回该项目下核心论文当前有效的引用文献列表，按 `reference_index` 升序；未提取时返回空数组。

> 路径与旧文献增强接口 `GET /api/v1/papers/{id}/references` 明确隔离，避免与旧「引用关系」语义冲突。

---

## 4. 实现要点

### 4.1 GROBID 客户端

- 只调用 `POST /api/processFulltextDocument`；`includeRawCitations=1`、`consolidateHeader=0`、`consolidateCitations=0` 以 **multipart 表单字段** 发送（阶段 1 已实测 URL 查询参数无效）。
- PDF 以 `input` 文件字段（`filename="input.pdf"`，`Content-Type: application/pdf`）上传。
- 连接超时 5s、单次请求超时 120s（可由环境变量调整）；最多尝试 2 次（上限 3 次），仅对网络/超时与服务端 5xx 重试，4xx 与非 TEI 响应不重试。
- 校验 HTTP 200、非空且包含 `<TEI`；失败映射为统一业务异常，不向前端泄露内部异常栈。

### 4.2 TEI 解析

- 禁用 DOCTYPE、外部通用/参数实体、外部 DTD、XInclude，并设置 `ACCESS_EXTERNAL_DTD/SCHEMA` 为空；已用 XXE 样本测试。
- 头部元数据：从 `teiHeader/fileDesc/sourceDesc/biblStruct` 提取标题、作者、年份、DOI；缺失降级为空，不猜测。
- 参考文献：遍历 `div[@type="references"]//biblStruct`（并兼容无 `div[@type=references]` 时回退 `listBibl`），按顺序生成 `index`；单条解析异常跳过，不影响其他条目。
  - 标题：优先 `analytic/title`，否则 `monogr/title`；对标题中的页面标记（如 `Med-[188] ical`）做最小清理恢复为 `Medical`。
  - 作者：优先 `analytic/author`，其次 `monogr/author`，提取 `forename + surname`。
  - 期刊/会议：存在 `analytic/title` 时取 `monogr/title` 作为载体；否则为空。
  - 年份：从 `date/@when` 或日期文本中提取四位年份；缺失为 null。
  - DOI：`idno[@type="DOI"]`，清理 `https://doi.org/`、`doi:` 前缀。
  - 原始文本：保留 `<note type="raw_reference">` 文本（仅压缩空白，不改写内容、不删除页码标记）；缺失时回退 biblStruct 文本。
- 正文引用上下文：遍历正文段落 `p`（排除参考文献区）中的 `<ref type="bibr" target="#bN">`，取所在句子上下文并按 `xml:id` 归组；每个引用最多保留 5 段、每段最多 600 字符。`target` 支持多目标空格/逗号分隔。
- 统一对象 `GrobidDocument(header, references)`，字段缺失保持 null 或空列表。

### 4.3 入库与关联

- 实体关联字段：`project_id` + `core_paper_id`（核心论文 `biz_paper.id`），并记录 `reference_index`、`tei_id` 便于回溯正文引用上下文。
- 本阶段写入字段：标题、作者 JSON、年份、DOI、载体、原始文本、引用上下文 JSON、`match_status=UNMATCHED`、`download_status=PENDING`、审计字段；摘要/匹配/推荐/下载字段预留后续阶段填写。
- 重新提取：同一 `(project_id, core_paper_id)` 有效记录通过 `deleted = id` 软删后写入新记录，唯一键 `(project_id, core_paper_id, reference_index, deleted)` 保证不冲突、不重复。
- 所有查询均显式 `deleted = 0`；无物理外键，遵循项目既有表约定。

---

## 5. 数据库变更

- Flyway 已应用 `V37__reference_paper.sql`（`flyway_schema_history` 最新记录：`version=37, description=reference paper, success=1`）。
- `biz_reference_paper` 字段覆盖指令 §2.6 引用文献模型全部字段：`id`、`project_id`、`core_paper_id`、`reference_index`、`tei_id`、`title`、`authors`、`year`、`doi`、`journal`、`abstract_text`、`reference_text`、`citation_context`、`match_status`、`match_confidence`、`match_source`、`external_id`、`importance_level`、`importance_score`、`citation_type`、`recommendation_reason`、`recommendation_confidence`、`download_status`、`file_id`、`file_path`、`file_source`、`version_type`、`failure_reason` 及统一审计/软删除列。
- 既有表未改动；旧 `biz_paper_reference` 验证前后均保持 0 行。
- 验收测试写入的引用文献记录已按用户确认全部清空（共删除 449 行）：
  - `project_id=6, core_paper_id=11`：有效 199 条 + 重提取产生的软删除历史 199 条；
  - `project_id=7, core_paper_id=14`：有效 51 条；
  - 清空后 `biz_reference_paper` 为 0 行，表结构与 V37 迁移保留，旧表未受影响。
- 验证时检查无孤立核心论文关联（`orphan_check=0`）。

---

## 6. 验证结果

### 6.1 单元测试与构建

- `mvn -q -Dtest=GrobidTeiParserTest,GrobidClientTest,ReferencePaperServiceTest test`：通过。
- `mvn -q test` 全量单元测试：45 个测试类、220 个用例，0 失败、0 错误、0 跳过。
- `mvn -q -DskipTests package`：成功生成 `backend/target/research-os-0.1.0-SNAPSHOT.jar`（79MB）。
- 已重启本地后端（`scripts/run-backend.ps1`），`GET /actuator/health` 返回 `UP`（MySQL、Redis 均 UP）。

### 6.2 真实接口端到端验证（登录 demo 账号 + 运行中 GROBID）

| 场景 | 请求 | 结果 |
|---|---|---|
| 提取前列表 | `GET /projects/6/papers/11/reference-papers` | HTTP 200，`data=[]` |
| 提取 Survey 论文（32 页） | `POST /projects/6/papers/11/reference-papers/extract` | HTTP 200，耗时 4.02s，响应约 220KB；`referenceCount=199` |
| 响应头部 | 同上 | `headerTitle=Deep Industrial Image Anomaly Detection: A Survey`，`headerDoi=10.1007/s11633-023-1459-z`，7 位作者；`headerYear=null`（该 PDF 未提供） |
| 响应字段覆盖 | 同上 | 标题 197/199、DOI 132/199、年份 190/199、作者 191/199、含正文引用上下文 169/199；第 1 条包含 `id=1, referenceIndex=1, teiId=b0, title, doi, authors, year, referenceText, citationContexts, matchStatus=UNMATCHED, downloadStatus=PENDING` |
| 提取后列表 | `GET /projects/6/papers/11/reference-papers` | HTTP 200，199 条，按 `referenceIndex` 1..199 升序 |
| 重复提取幂等 | 再次 `POST .../extract` | HTTP 200，耗时 3.46s，仍返回 199 条；旧记录软删除、新记录写入，无唯一键冲突 |
| 另一项目论文（无 DOI） | `POST /projects/7/papers/14/reference-papers/extract` | HTTP 200，耗时 1.77s，`referenceCount=51`；`headerDoi=null`、参考文献 DOI 0/51；51/51 条含引用上下文 |
| 项目隔离 | `GET /projects/7/papers/11/reference-papers` | 业务错误 `42200 所选文献不属于当前项目` |
| 未登录 | 无 Token 访问列表 | HTTP 401 |
| 入库核对 | 只读 SQL | `(6,11)` 有效 199 / 软删 199；`(7,14)` 有效 51；旧 `biz_paper_reference` 0 行；无孤立核心论文关联 |
| 页面标记清理 | 只读 SQL | 第 192 条标题恢复为 `A Review of Predictive and Contrastive Self-supervised Learning for Medical Images`；原始 `reference_text` 保留 GROBID 原文（含 `[188]` 与断词连字符） |

原始响应样例保存在 D 盘 `D:\knowledge-galaxy\引用论文测试输出\api_extract_project6_paper11.json` 等（不含登录令牌）。

---

## 7. 已知限制与遗留事项

1. **跨页/分栏碎片**：沿用 GROBID 原始拆分结果（如 Survey 第 54 条标题在 `image` 处截断、第 84 条从 `ture relation...` 开始），本阶段未做跨条目启发式合并，避免错误拼接；后续可在匹配阶段结合用户确认或更高精度模型处理。
2. **原始文本保留页面标记**：`reference_text` 保留 GROBID 原始文本中的 `[188]` 等页面标记与断词连字符，仅对标题做最小清理，满足「保留原始参考文献文本」。
3. **同步提取接口**：当前提取在请求内同步执行（超时 120s、有限重试），适合单篇交互；阶段 7 批量下载与后台任务另行设计，本阶段未引入消息队列。
4. **引用上下文覆盖**：仅在 GROBID 返回可映射的 `target` 时生成上下文；单条上限 5 段 × 600 字符；无上下文时返回空数组，不猜测。
5. **头部年份**：部分 PDF 头部无出版年份，`headerYear` 为 null；核心论文元数据仍以现有 `biz_paper` 为准。
6. 验证用测试记录已全部清空，`biz_reference_paper` 当前为 0 行；后续阶段需要数据时可通过提取接口重新生成（单篇约 2–4 秒）。
7. 前端入口、学术检索、AI 推荐等属于后续阶段，本阶段未实现。
