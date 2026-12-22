# 引用论文自动获取模块：阶段 1 GROBID 部署与验收报告

> 依据：`d:\knowledge-galaxy\引用论文自动获取_开发指令.md` §2.2、§3 阶段 1
> 执行日期：2026-12-22
> 执行范围：仅部署 GROBID 独立容器、编写健康检查、使用真实 PDF 验证参考文献提取；不改后端业务代码，不改数据库。

---

## 1. 本次产出文件

| 文件 | 说明 |
|---|---|
| `deploy/grobid/docker-compose.yml` | GROBID 独立容器编排：固定 `grobid/grobid:0.9.1-crf` 并锁定 digest、仅监听 `127.0.0.1:8070`、内存与 JVM 限制、Docker 健康检查 |
| `scripts/check-grobid.ps1` | 存活检查（`GET /api/isalive`）与单篇 PDF 提取自检脚本（`POST /api/processFulltextDocument`，multipart 传 `input` 与参数） |
| `.gitignore` | 新增忽略 `deploy/grobid/images/`、`deploy/grobid/data/`、`deploy/grobid/logs/` |
| `docs/阶段1-GROBID部署与验收报告.md` | 本报告 |

D 盘测试与下载产物（不入仓库）：

| 路径 | 说明 |
|---|---|
| `deploy/grobid/images/grobid-0.9.1-crf.tar` | GROBID 离线镜像包，487MB；SHA-256：`e0a47b740bdc1d4453264ea3a63c6efbf574b88b5f47f539db1fc7f7ebae9110`（同目录 `.sha256`） |
| `D:\knowledge-galaxy\引用论文测试样本\` | 5 篇真实 PDF 测试样本（复制自项目已有公开论文文件，原文件未改动） |
| `D:\knowledge-galaxy\引用论文测试输出\` | TEI 原始输出、分页文本、`analysis.json` 统计与 `analyze_tei.py` 验收辅助脚本 |

---

## 2. 部署说明

### 2.1 镜像与容器

- 镜像：`grobid/grobid:0.9.1-crf@sha256:223957791ac2bbe48609dcc58a689b16b60baeae13a8734ef440ae6bfb38f4cd`
  - 固定版本 `0.9.1-crf`（CRF 模型版，压缩下载约 510MB，解压占用约 1.72GB）；完整深度学习版 `0.9.1-full` 约 15GB，本次未采用。
  - 镜像内置模型目录包含 `citation`、`fulltext`、`header`、`reference-segmenter`、`date`、`affiliation-address` 等，可覆盖全文本参考文献提取。
- 容器：`researchos-grobid`，端口 `127.0.0.1:8070 -> 8070`，`restart: unless-stopped`，健康检查 `GET http://127.0.0.1:8070/api/isalive`（30s 间隔、90s 启动缓冲），当前状态 `Up (healthy)`。
- 内存：`mem_limit=4g`，`JAVA_OPTS=-Xms1g -Xmx3g`。
- 启动/检查命令：
  ```powershell
  cd deploy/grobid
  docker compose up -d
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-grobid.ps1
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-grobid.ps1 -PdfPath "D:\knowledge-galaxy\引用论文测试样本\04_2026_Chen_Cluster-aware-Anchor-Learning-for-Multi-View-Clustering_CVPR_10p.pdf"
  ```
- 离线恢复镜像：
  ```powershell
  docker load -i deploy/grobid/images/grobid-0.9.1-crf.tar
  ```

### 2.2 提取接口调用方式（重要，供阶段 2 客户端实现）

`POST /api/processFulltextDocument` 的 `includeRawCitations=1`、`consolidateHeader=0`、`consolidateCitations=0` 必须作为 **multipart 表单字段** 发送，**不能放在 URL 查询参数里**（实测放查询参数时 GROBID 仍按默认值处理，`includeRawCitations` 回显为 `false` 且 TEI 无原始引用文本）：

```
POST http://127.0.0.1:8070/api/processFulltextDocument
Content-Type: multipart/form-data
字段：
  input                 = 待处理的 PDF 文件（必填）
  includeRawCitations   = 1
  consolidateHeader     = 0
  consolidateCitations  = 0
```

返回 TEI XML；参考文献结构为 `<div type="references"><listBibl><biblStruct>`，每条含 `<note type="raw_reference">` 原始参考文献文本。解析 XML 时需禁用外部实体。健康检查：`GET /api/isalive` 返回 `true`。

---

## 3. 验收测试结果

测试环境：`grobid/grobid:0.9.1-crf`，本机 Docker Desktop，5 篇真实 PDF 均为项目内已有公开论文副本。首次冷启动后连续两轮调用结果一致，全部 HTTP 200。

### 3.1 提取结果总览

| 样本 | 页数 | 提取耗时 | TEI 大小 | 实际参考文献数（PDF 编号） | GROBID 返回 refs | 标题 | DOI | 作者 | 年份 | 原始文本 |
|---|---|---|---|---|---|---|---|---|---|---|
| `01_2023_Survey_Deep-Industrial-Image-Anomaly-Detection_32p.pdf` | 32 | 2.98s | 379,459 B | 189 条（[1]–[189]） | 199 条（含 4 条跨页/分栏碎片 + 6 条作者简介误识别） | 197/199 | 132/199 | 191/199 | 190/199 | 199/199 |
| `02_2022_Roth_Towards-Total-Recall-in-Industrial-Anomaly-Detection_CVPR_11p.pdf` | 11 | 1.65s | 128,521 B | 60 条（[1]–[60]） | 59 条（[53] 被并入 [52] 原始文本） | 59/59 | 0/59 | 59/59 | 58/59 | 59/59 |
| `03_2026_Cai_Multi-Hierarchical-Contrastive-Spectral-Fusion_CVPR_10p.pdf` | 10 | 1.71s | 109,260 B | 51 条（[1]–[51]） | 51 条 | 50/51 | 0/51 | 51/51 | 50/51 | 51/51 |
| `04_2026_Chen_Cluster-aware-Anchor-Learning-for-Multi-View-Clustering_CVPR_10p.pdf` | 10 | 1.72s | 106,390 B | 40 条（[1]–[40]） | 40 条 | 40/40 | 0/40 | 40/40 | 40/40 | 40/40 |
| `05_2024_FR-PatchCore_Industrial-Anomaly-Detection_Sensors_23p.pdf` | 23 | 2.11s | 169,900 B | 31 条（1.–31.） | 32 条（含 1 条出版方声明误识别） | 32/32 | 17/32 | 31/32 | 27/32 | 32/32 |

说明：GROBID 返回的 `<biblStruct>` 总数比上表 `refs` 多 1，是头部论文自身的 `biblStruct`，不计入参考文献；`raw` 字段即 `<note type="raw_reference">`，每条均有值。

### 3.2 头部元数据提取情况（TEI 头部 `sourceDesc`）

| 样本 | 标题 | DOI | 作者数 | 年份 |
|---|---|---|---|---|
| 01 Survey | 正确提取 | 正确提取（期刊 DOI） | 7 | 未提取到 |
| 02 Roth CVPR | 正确提取 | PDF 本身未印 DOI，未提取 | 6 | 未提取到 |
| 03 Cai CVPR | 正确提取 | PDF 本身未印 DOI，未提取 | 4 | 未提取到 |
| 04 Chen CVPR | 正确提取 | PDF 本身未印 DOI，未提取 | 4 | 未提取到 |
| 05 FR-PatchCore Sensors | 正确提取 | 正确提取 | 6 | `2024-02-20` |

结论：标题、作者、已有 DOI 可可靠提取；CVPR 预印本本身无 DOI；CRF 模型对头部年份提取不稳定，但核心论文元数据在现有 `biz_paper` 中已有，不影响本模块以参考文献为主的使用。

### 3.3 跨页与边界条目提取情况

| 样本与边界 | 跨页条目 | GROBID 结果 |
|---|---|---|
| Survey p26→p27 | “Fully convolutional cross-scale-flows for image-based defect detection…” | **未合并**：被拆成 biblStruct #54（`…image-based de-`）和 #55（`fect detection…`，标题/作者缺失）两条 |
| Survey p27→p28 | “Encoding structure-texture relation with p-net for anomaly detection in retinal images…” | **未合并**：被拆成 `…structure-tex-` 与 `ture relation…` 两条碎片 |
| Survey p31→p32 | “A Review of Predictive and Contrastive Self-supervised Learning for Medical Images…” | **已合并**，但原始文本/标题中混入页面标记 `[188]`（如 `Med-[188] ical`） |
| Roth p10→p11 | 文献 [49]（含 `Hal Daumé III and Aarti Singh, editors…`） | **正常合并**为单条，内容完整 |
| FR-PatchCore p22→p23 | 未出现跨页拆分条目 | 正常 |
| Cai、Chen | 未出现跨页拆分条目 | 正常 |

其他边界问题：
- Survey 参考文献之后的 6 条作者简介被误识别为参考文献（第 194–199 条），导致总数虚高。
- FR-PatchCore 末尾出版方声明（“Disclaimer/Publisher's Note…”）被误识别为第 32 条参考文献。
- Roth 页内 [52]/[53] 边界处（非跨页）GROBID 将 [53] 的原始文本并入 [52]，导致 [53] 独立元数据缺失；两篇论文中少量条目存在标题缺失/作者缺失/年份缺失（见 3.1 覆盖率）。

结论：GROBID 可稳定返回结构化参考文献，标题/作者/年份/DOI 覆盖率整体较高；但 CRF 模型对跨页/分栏拆分、页面标记污染、尾部署名/声明误识别存在已知问题。阶段 2 后端解析时需做：
1. 过滤紧邻参考文献列表之后、明显属于作者简介/出版方声明的 biblStruct（可按无标题/无年份/关键词/位置规则过滤，并保留原始文本备用）；
2. 清理原始文本中的独立 `[数字]` 页面标记；
3. 对连续碎片条目（前一条无标题且末尾断词、后一条无作者无年份且以续词开头）做相邻合并兜底；
4. 保留单条解析失败隔离，不因个别条目异常影响其他条目。

---

## 4. 环境与下载说明

- Docker Desktop：原先未运行，已启动；Docker Engine 正常，`docker compose config` 校验通过。
- 网络：本机直连 Docker Hub/GitHub 不通，Docker Desktop 通过已配置的镜像源拉取成功；查询 GROBID 文档时使用了本机系统代理（127.0.0.1:7890），未写入项目配置。
- 镜像落盘：
  - 离线镜像包与校验文件位于 D 盘仓库目录 `deploy/grobid/images/`（已加入 `.gitignore`）。
  - Docker Desktop 自身数据盘仍为默认位置 `C:\Users\Lenovo\AppData\Local\Docker\wsl\disk\docker_data.vhdx`（当前约 4.3GB）。若需将 Docker 引擎数据盘整体迁到 D 盘，需在 Docker Desktop 设置中调整磁盘镜像位置，属于全局设置变更，本次未改动，待确认。
- 测试样本：5 篇 PDF 复制到 `D:\knowledge-galaxy\引用论文测试样本\`，命名为 `序号_年份_第一作者_短标题_页数.pdf`；未修改项目内原始文件。
- 测试输出：`D:\knowledge-galaxy\引用论文测试输出\`（TEI、分页文本、`analysis.json`、`analyze_tei.py`），均未进入仓库。

---

## 5. 遗留事项与待确认

1. 是否接受使用 `0.9.1-crf`（约 510MB 镜像，速度快、元数据覆盖面良好，但跨页碎片/尾部误识别需后端兜底）；还是改用 `0.9.1-full`（约 15GB，全模型精度更高但下载/内存/磁盘成本高）。阶段 2 建议先基于当前 `0.9.1-crf` 实现解析与兜底，若后续质量不满足再评估切换。
2. Docker Desktop 数据盘是否必须迁到 D 盘；若要迁，需在 Docker Desktop 设置中变更并重启，不属于本阶段代码范围。
3. 阶段 2 将依据本报告实现后端 GROBID 客户端与 TEI 解析（参数必须以 multipart 表单字段发送），并按阶段 0 报告中确认的目录方案落库。

---

## 6. 验证结果声明

- 已执行：`docker compose config --quiet`、`docker compose up -d`、容器健康检查、`GET /api/isalive`、`scripts/check-grobid.ps1`、5 篇真实 PDF 提取（两轮，全部 HTTP 200）、TEI 统计与跨页核对、`docker save` 到 D 盘并计算 SHA-256。
- 未执行：后端代码构建与单元测试（本阶段未改后端代码）、阶段 2 的客户端解析与入库。
