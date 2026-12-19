# **ResearchOS Neo4j 接入建设方案**

我建议把这份方案定位为一份可以交给后端开发、DevOps 和 AI 编码助手共同执行的**Neo4j 接入实施基线 V1.0**，而不只是 Docker 配置说明。

先明确一个关键判断：ResearchOS 目前已经有 MySQL 版知识图谱服务、图路径查询、版本快照和 Agent 图谱工具，Neo4j 接入的目标不是重做知识图谱，而是给现有图谱增加一个专用的图查询投影层。

因此，整体方案遵循：

- **MySQL 是唯一事实源**：知识实体、关系、证据、正式状态和历史版本仍由 MySQL 管理。
- **Neo4j 是派生图数据库**：负责复杂邻域、多跳路径、跨论文关联等图查询。
- **Java 后端负责访问 Neo4j**：前端不直接连接 Neo4j，也不开放任意 Cypher。
- **先全量回填，再增量同步，最后灰度切换查询**：不能一开始就让业务同时依赖两套数据库。
- **知识本体和关系类型保持开放**：本方案先定义通用投影结构，不提前锁死最终科研知识图谱类型。

依据目前的项目报告，当前图谱仍以 MySQL 节点、关系、证据和版本快照为基础；已有 `KnowledgeGraphService`、`GraphPathFinder`、`KnowledgeGraphVersionService`，以及六个 Agent 图谱只读工具。项目尚未实际引入 Neo4j 依赖和连接配置。

Agent功能全面报告-向量检索与图谱基座(1).md

Agent功能全面报告-向量检索与图谱基座.md



下文会区分三种内容：

- **当前已知事实**：来自项目报告和建设需求文档。
- **建议新增设计**：为 Neo4j 接入提出的目标结构。
- **待代码审计确认**：需要查看实际实体、关系、证据、版本表和服务实现后才能定稿的部分。

## **1. Neo4j 在 ResearchOS 中的定位**

### **1.1 目标架构**

建议采用下面的结构：

\#chatgpt-mermaid-\_r_2hi\_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(13, 13, 13);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-\_r_2hi\_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_2hi\_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_2hi\_ .error-icon{fill:rgb(243, 243, 243);}#chatgpt-mermaid-\_r_2hi\_ .error-text{fill:rgb(13, 13, 13);stroke:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-\_r_2hi\_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-\_r_2hi\_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-\_r_2hi\_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-\_r_2hi\_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-\_r_2hi\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hi\_ .marker.cross{stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hi\_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-\_r_2hi\_ p{margin:0;}#chatgpt-mermaid-\_r_2hi\_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .cluster-label text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .cluster-label span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-\_r_2hi\_ .label text,#chatgpt-mermaid-\_r_2hi\_ span{fill:rgb(13, 13, 13);color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .node rect,#chatgpt-mermaid-\_r_2hi\_ .node circle,#chatgpt-mermaid-\_r_2hi\_ .node ellipse,#chatgpt-mermaid-\_r_2hi\_ .node polygon,#chatgpt-mermaid-\_r_2hi\_ .node path{fill:rgb(222, 234, 251);stroke:rgb(83, 154, 248);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .rough-node .label text,#chatgpt-mermaid-\_r_2hi\_ .node .label text,#chatgpt-mermaid-\_r_2hi\_ .image-shape .label,#chatgpt-mermaid-\_r_2hi\_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-\_r_2hi\_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .rough-node .label,#chatgpt-mermaid-\_r_2hi\_ .node .label,#chatgpt-mermaid-\_r_2hi\_ .image-shape .label,#chatgpt-mermaid-\_r_2hi\_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-\_r_2hi\_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-\_r_2hi\_ .root .anchor path{fill:rgb(143, 143, 143)!important;stroke-width:0;stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hi\_ .arrowheadPath{fill:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hi\_ .edgePath .path{stroke:rgb(143, 143, 143);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .flowchart-link{stroke:rgb(143, 143, 143);fill:none;}#chatgpt-mermaid-\_r_2hi\_ .edgeLabel{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_2hi\_ .edgeLabel p{background-color:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hi\_ .edgeLabel rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hi\_ .labelBkg{background-color:rgba(252, 252, 252, 0.5);}#chatgpt-mermaid-\_r_2hi\_ .cluster rect{fill:rgb(243, 243, 243);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .cluster text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ .cluster span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(243, 243, 243);border:1px solid rgba(0, 0, 0, 0.1);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-\_r_2hi\_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hi\_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-\_r_2hi\_ .icon-shape,#chatgpt-mermaid-\_r_2hi\_ .image-shape{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_2hi\_ .icon-shape p,#chatgpt-mermaid-\_r_2hi\_ .image-shape p{background-color:rgb(252, 252, 252);padding:2px;}#chatgpt-mermaid-\_r_2hi\_ .icon-shape .label rect,#chatgpt-mermaid-\_r_2hi\_ .image-shape .label rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hi\_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-\_r_2hi\_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-\_r_2hi\_ .node .neo-node{stroke:rgb(83, 154, 248);}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node rect,#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].cluster rect,#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-\_r_2hi\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-\_r_2hi\_-gradient);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node .neo-line path{stroke:rgb(83, 154, 248);filter:none;}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-\_r_2hi\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-\_r_2hi\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hi\_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-\_r_2hi\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hi\_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_2hi\_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_2hi\_ .node tspan[font-weight="normal"],#chatgpt-mermaid-\_r_2hi\_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-\_r_2hi\_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .node rect,#chatgpt-mermaid-\_r_2hi\_ .node circle,#chatgpt-mermaid-\_r_2hi\_ .node ellipse,#chatgpt-mermaid-\_r_2hi\_ .node polygon,#chatgpt-mermaid-\_r_2hi\_ .node path{fill:rgb(229, 243, 255);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_2hi\_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-\_r_2hi\_ .mermaid-decision .label-container{fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-dasharray:2,2;}#chatgpt-mermaid-\_r_2hi\_ .edgePaths .flowchart-link{stroke:rgb(143, 143, 143);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-\_r_2hi\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hi\_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Vue 3 前端Spring Boot APIAgent / ToolRegistryKnowledgeGraphServiceGraphRepositoryMySQL 8唯一事实源Transactional OutboxGraphProjectionWorkerNeo4j图查询投影MySQL Evidence 查询

每一层的职责：

| 模块                    | 职责                      | 数据权威性 |
| --------------------- | ----------------------- | ----- |
| MySQL                 | 实体、关系、证据、知识版本、项目权限、修改记录 | 唯一事实源 |
| Neo4j                 | 当前正式知识的图结构、邻域和路径查询      | 派生数据  |
| GraphProjectionWorker | 全量回填、增量同步、重试、对账         | 同步执行层 |
| KnowledgeGraphService | 统一图谱业务接口和权限策略           | 业务入口  |
| GraphRepository       | 屏蔽 MySQL / Neo4j 查询实现差异 | 查询抽象层 |
| Agent ToolRegistry    | 使用图谱查询能力，不直接操作数据库       | 应用入口  |

**重要约束：Neo4j 不应该成为第二个知识编辑系统。**

所有知识新增、修改、删除、合并、拆分、确认生效和历史恢复操作，仍然先由 MySQL 业务服务处理，再通过事件更新 Neo4j。

### **1.2 建议分三个运行模式**

不要在第一阶段就把 MySQL 查询实现删掉。

| 模式             | 含义                         | 建议用途       |
| -------------- | -------------------------- | ---------- |
| `MYSQL`        | 全部图查询走现有 MySQL 实现          | 当前默认、回退    |
| `NEO4J_SHADOW` | 正式结果仍走 MySQL，Neo4j 同时执行并对比 | 验证数据和查询正确性 |
| `NEO4J`        | 图查询走 Neo4j，证据仍回 MySQL      | 验收后逐步启用    |

配置建议：

```
app:
  knowledge-graph:
    provider: ${KNOWLEDGE_GRAPH_PROVIDER:mysql}
    shadow-enabled: ${KNOWLEDGE_GRAPH_SHADOW_ENABLED:false}
```

注意：Shadow 模式下不能让 Neo4j 查询失败影响正式请求。它应该记录差异和耗时，不参与正式结果合并。

## **2. Neo4j 版本、部署方式和资源配置**

### **2.1 版本选择**

建议：Neo4j 5.26 LTS Community

我建议第一阶段使用：

| 项目          | 建议                       |
| ----------- | ------------------------ |
| Neo4j       | 5.26 LTS                 |
| Edition     | Community                |
| 部署          | Docker Compose           |
| Java 后端     | Java 17                  |
| Java Driver | 官方 Neo4j Java Driver 6.x |
| 图数据库名称      | `neo4j` 默认数据库            |
| 访问协议        | Bolt                     |
| 数据库事实源      | MySQL 8                  |

选择理由：

1. Neo4j 5.26 是 LTS 版本，官方给出的支持期限到 2028 年 6 月。
2. Neo4j 5.26 支持 Java 17 和 Java 21。
3. 官方 Java Driver 6.x 要求 Java 17 或更高，支持 Neo4j 5.x。
4. 当前 ResearchOS 使用 Java 17，不需要为接入 Neo4j 重构后端。

官方资料：

- [Neo4j 系统要求与 Java 兼容性](https://neo4j.com/docs/operations-manual/current/installation/requirements/?utm_source=chatgpt.com)
- [Neo4j Java Driver 安装与版本兼容](https://neo4j.com/docs/java-manual/current/install/?utm_source=chatgpt.com)
- [Neo4j LTS 支持政策](https://neo4j.com/faq/?utm_source=chatgpt.com)

这里需要澄清：Neo4j 服务端运行在独立容器中，它自己的 JVM 与 ResearchOS 后端 JVM 并不是同一个。因此，Java 17 后端不意味着必须选择一个 Java 17 运行时的数据库容器；真正需要保证的是 Java Driver 和数据库服务端的协议兼容。

### **2.2 为什么第一阶段使用 Community**

当前 ResearchOS 的需求是：

- 单机部署。
- 项目级知识图谱。
- 多跳查询。
- 路径查询。
- 跨论文知识关联。
- Agent 只读访问。
- 定期备份和恢复。

这些需求适合先用 Community 验证。

暂时不需要为了未来可能出现的集群、高可用和企业级运维功能提前引入 Enterprise。等实际出现高可用、集群或企业部署要求，再评估 Edition 和许可证。

### **2.3 推荐部署拓扑**

\#chatgpt-mermaid-\_r_2hu\_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(13, 13, 13);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-\_r_2hu\_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_2hu\_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_2hu\_ .error-icon{fill:rgb(243, 243, 243);}#chatgpt-mermaid-\_r_2hu\_ .error-text{fill:rgb(13, 13, 13);stroke:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-\_r_2hu\_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-\_r_2hu\_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-\_r_2hu\_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-\_r_2hu\_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-\_r_2hu\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hu\_ .marker.cross{stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hu\_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-\_r_2hu\_ p{margin:0;}#chatgpt-mermaid-\_r_2hu\_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .cluster-label text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .cluster-label span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-\_r_2hu\_ .label text,#chatgpt-mermaid-\_r_2hu\_ span{fill:rgb(13, 13, 13);color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .node rect,#chatgpt-mermaid-\_r_2hu\_ .node circle,#chatgpt-mermaid-\_r_2hu\_ .node ellipse,#chatgpt-mermaid-\_r_2hu\_ .node polygon,#chatgpt-mermaid-\_r_2hu\_ .node path{fill:rgb(222, 234, 251);stroke:rgb(83, 154, 248);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .rough-node .label text,#chatgpt-mermaid-\_r_2hu\_ .node .label text,#chatgpt-mermaid-\_r_2hu\_ .image-shape .label,#chatgpt-mermaid-\_r_2hu\_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-\_r_2hu\_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .rough-node .label,#chatgpt-mermaid-\_r_2hu\_ .node .label,#chatgpt-mermaid-\_r_2hu\_ .image-shape .label,#chatgpt-mermaid-\_r_2hu\_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-\_r_2hu\_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-\_r_2hu\_ .root .anchor path{fill:rgb(143, 143, 143)!important;stroke-width:0;stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hu\_ .arrowheadPath{fill:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hu\_ .edgePath .path{stroke:rgb(143, 143, 143);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .flowchart-link{stroke:rgb(143, 143, 143);fill:none;}#chatgpt-mermaid-\_r_2hu\_ .edgeLabel{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_2hu\_ .edgeLabel p{background-color:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hu\_ .edgeLabel rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hu\_ .labelBkg{background-color:rgba(252, 252, 252, 0.5);}#chatgpt-mermaid-\_r_2hu\_ .cluster rect{fill:rgb(243, 243, 243);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .cluster text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ .cluster span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(243, 243, 243);border:1px solid rgba(0, 0, 0, 0.1);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-\_r_2hu\_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_2hu\_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-\_r_2hu\_ .icon-shape,#chatgpt-mermaid-\_r_2hu\_ .image-shape{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_2hu\_ .icon-shape p,#chatgpt-mermaid-\_r_2hu\_ .image-shape p{background-color:rgb(252, 252, 252);padding:2px;}#chatgpt-mermaid-\_r_2hu\_ .icon-shape .label rect,#chatgpt-mermaid-\_r_2hu\_ .image-shape .label rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_2hu\_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-\_r_2hu\_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-\_r_2hu\_ .node .neo-node{stroke:rgb(83, 154, 248);}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node rect,#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].cluster rect,#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-\_r_2hu\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-\_r_2hu\_-gradient);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node .neo-line path{stroke:rgb(83, 154, 248);filter:none;}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-\_r_2hu\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-\_r_2hu\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hu\_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-\_r_2hu\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_2hu\_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_2hu\_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_2hu\_ .node tspan[font-weight="normal"],#chatgpt-mermaid-\_r_2hu\_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-\_r_2hu\_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .node rect,#chatgpt-mermaid-\_r_2hu\_ .node circle,#chatgpt-mermaid-\_r_2hu\_ .node ellipse,#chatgpt-mermaid-\_r_2hu\_ .node polygon,#chatgpt-mermaid-\_r_2hu\_ .node path{fill:rgb(229, 243, 255);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_2hu\_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-\_r_2hu\_ .mermaid-decision .label-container{fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-dasharray:2,2;}#chatgpt-mermaid-\_r_2hu\_ .edgePaths .flowchart-link{stroke:rgb(143, 143, 143);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-\_r_2hu\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_2hu\_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Neo4j 服务环境ResearchOS 应用环境Neo4j 5.26 Community持久化数据卷备份目录Spring Boot 4.1.3Java 17RedisMySQL 8Bolt 7687

开发环境可以让 Neo4j 与 MySQL、Redis 一起使用 Docker Compose，但生产环境建议至少做到：

- Neo4j 数据目录独立持久化。
- Neo4j 不暴露到公网。
- Bolt 端口只允许后端服务访问。
- Browser 管理端口仅供管理员访问。
- Neo4j 账号和密码单独管理。
- 备份文件存储在数据库容器之外。

### **2.4 资源配置建议**

以下是起步建议，不是 Neo4j 的最低硬件要求。

| 环境    | CPU   | 内存    | Neo4j Heap | Page Cache |
| ----- | ----- | ----- | ---------- | ---------- |
| 本地开发  | 2 核   | 4 GB  | 1 GB       | 1 GB       |
| 测试环境  | 2–4 核 | 8 GB  | 2 GB       | 2 GB       |
| 小规模生产 | 4 核   | 16 GB | 4 GB       | 6 GB       |

实际需要根据节点数、关系数、查询并发和缓存命中率调整。

第一阶段不建议过度配置。ResearchOS 当前的图查询有深度和路径数量限制，且 MySQL 仍保留回退能力。

## **3. Docker Compose 部署配置**

建议在项目根目录新增独立部署目录：

```
ResearchOS/
├── backend/
├── frontend/
├── database/
├── deploy/
│   └── neo4j/
│       ├── docker-compose.yml
│       ├── .env.neo4j.example
│       ├── .env.neo4j
│       ├── conf/
│       │   └── neo4j.conf
│       ├── data/
│       ├── logs/
│       ├── import/
│       ├── backups/
│       └── cypher/
│           ├── V001__constraints.cypher
│           ├── V002__indexes.cypher
│           └── V003__projection_schema.cypher
```

`data`、`logs`、`backups` 等运行目录应加入 `.gitignore`，不要把数据库数据或密钥提交到 Git。

### **3.1 Docker Compose**

建议初始配置如下：

```

services:
  neo4j:
    image: neo4j:5.26-community
    container_name: researchos-neo4j
    restart: unless-stopped

    environment:
      NEO4J_AUTH: ${NEO4J_USER}/${NEO4J_PASSWORD}

      NEO4J_server_memory_heap_initial__size: 1G
      NEO4J_server_memory_heap_max__size: 2G
      NEO4J_dbms_memory_pagecache_size: 1G

      NEO4J_server_default__listen__address: 0.0.0.0

    ports:
      - "127.0.0.1:7474:7474"
      - "127.0.0.1:7687:7687"

    volumes:
      - ./data:/data
      - ./logs:/logs
      - ./conf:/conf
      - ./import:/import

    networks:
      - researchos-graph

networks:
  researchos-graph:
    driver: bridge

```

说明：

- `7474` 是 Neo4j Browser / HTTP 管理端口。
- `7687` 是 Java 后端使用的 Bolt 端口。
- 端口绑定到 `127.0.0.1`，避免默认向公网开放。
- `data` 必须持久化，容器重建不能丢失图数据。
- 内存配置只是起步值，应结合服务器内存调整。
- 生产环境应使用明确的镜像版本，升级前先备份并做兼容测试。

Neo4j 官方 Docker 部署文档也建议使用持久化目录保存数据库数据，并通过环境变量传递配置。

[image](https://www.google.com/s2/favicons?domain=https://neo4j.com\&sz=32)

Operations Manual+1



### **3.2 环境变量**

`.env.neo4j.example`：

```
NEO4J_USER=neo4j
NEO4J_PASSWORD=CHANGE_ME_TO_A_LONG_RANDOM_PASSWORD
```

正式 `.env.neo4j`：

- 不提交 Git。
- 不写入前端环境变量。
- 不进入日志。
- 生产环境使用服务器密钥管理或 Docker Secrets。
- 定期轮换密码。

### **3.3 启动和检查**

```
cd deploy/neo4j

docker compose up -d

docker compose ps

docker compose logs -f neo4j
```

打开 Browser：

```
http://127.0.0.1:7474
```

登录后执行：

```
RETURN
  'ResearchOS Neo4j is running' AS message,
  datetime() AS checkedAt;
```

检查数据库：

```
SHOW DATABASES;
```

检查服务连接：

```
docker exec researchos-neo4j \
  cypher-shell -u neo4j -p "$NEO4J_PASSWORD" \
  "RETURN 1 AS result"
```

如果密码在终端环境中没有设置，需要通过安全方式传入，不要将真实密码直接写进命令历史。

### **3.4 网络配置注意事项**

如果 Spring Boot 运行在宿主机：

```
NEO4J_URI=bolt://127.0.0.1:7687
```

如果 Spring Boot 也运行在同一个 Compose 网络内：

```
NEO4J_URI=bolt://neo4j:7687
```

两种地址不能混用。容器内部的 `localhost` 指向容器自身，不是宿主机，也不是其他容器。

## **4. Spring Boot 接入配置**

### **4.1 Maven 依赖**

建议直接使用官方 Java Driver，而不是为了接入 Neo4j 引入一套新的 ORM 或改造整个项目的数据访问层。

在 `backend/pom.xml` 增加：

```
<dependency>
    <groupId>org.neo4j.driver</groupId>
    <artifactId>neo4j-java-driver</artifactId>
    <version>6.1.0</version>
</dependency>
```

这里建议直接使用 Java Driver，不建议第一阶段引入 Spring Data Neo4j。

原因：

1. 当前项目主要使用 MyBatis-Plus。
2. 现有知识模型并不需要完整的对象图映射。
3. 我们需要明确控制 Cypher 查询和项目权限条件。
4. 当前目标是图查询读模型，不是建立第二套实体持久化体系。

官方 Java Driver 安装文档列出的当前 6.x 版本和 Java 17 要求可以作为依赖选型依据。

[image](https://www.google.com/s2/favicons?domain=https://neo4j.com\&sz=32)

Neo4j Java Driver Manual+1



### **4.2 application.yml**

```
app:
  neo4j:
    enabled: ${NEO4J_ENABLED:false}
    uri: ${NEO4J_URI:bolt://127.0.0.1:7687}
    username: ${NEO4J_USER:neo4j}
    password: ${NEO4J_PASSWORD:}
    database: ${NEO4J_DATABASE:neo4j}

    connection:
      max-connection-pool-size: 50
      connection-timeout-seconds: 5
      acquisition-timeout-seconds: 5
      max-transaction-retry-time-seconds: 10

    query:
      timeout-seconds: 5
      max-depth: 5
      max-paths: 10
```

建议开发环境 `.env.local` 增加：

```
NEO4J_ENABLED=false
NEO4J_URI=bolt://127.0.0.1:7687
NEO4J_USER=neo4j
NEO4J_PASSWORD=
NEO4J_DATABASE=neo4j

KNOWLEDGE_GRAPH_PROVIDER=mysql
KNOWLEDGE_GRAPH_SHADOW_ENABLED=false
```

第一阶段 `NEO4J_ENABLED=false`，不影响当前系统启动和现有图谱功能。

### **4.3 Driver Bean**

建议新增：

```
com.researchos.knowledge.graph.neo4j
├── Neo4jConfig.java
├── Neo4jHealthIndicator.java
├── Neo4jClient.java
└── Neo4jProperties.java
```

核心连接配置示意：

```
@Configuration
@ConditionalOnProperty(
    prefix = "app.neo4j",
    name = "enabled",
    havingValue = "true"
)
public class Neo4jConfig {

    @Bean(destroyMethod = "close")
    public Driver neo4jDriver(Neo4jProperties properties) {
        Config config = Config.builder()
            .withMaxConnectionPoolSize(
                properties.getConnection()
                    .getMaxConnectionPoolSize()
            )
            .withConnectionTimeout(
                Duration.ofSeconds(
                    properties.getConnection()
                        .getConnectionTimeoutSeconds()
                )
            )
            .withMaxTransactionRetryTime(
                Duration.ofSeconds(
                    properties.getConnection()
                        .getMaxTransactionRetryTimeSeconds()
                )
            )
            .build();

        return GraphDatabase.driver(
            properties.getUri(),
            AuthTokens.basic(
                properties.getUsername(),
                properties.getPassword()
            ),
            config
        );
    }
}
```

这里是结构示例，具体代码需要结合项目现有配置绑定方式、异常处理规范和测试体系落地。

还应补充：

- 应用启动时执行 `verifyConnectivity()`。
- 连接失败时明确记录 Neo4j 不可用。
- 在 `MYSQL` 模式下，Neo4j 连接失败不能阻止应用启动。
- 在 `NEO4J` 强制模式下，应该明确报错或阻止切流，不能静默返回不完整图数据。
- 所有 Session 必须使用 try-with-resources 关闭。
- 查询应设置事务超时和结果数量上限。
- 不要每次请求重新创建 Driver；Driver 应作为应用级单例。

## **5. Neo4j 图数据结构设计**

这是接入实施中最重要的部分。

你已经明确表示：知识图谱的最终类型和关系本体还要继续讨论。因此，我不建议现在就把每种科研实体设计成 Neo4j 的专属 Label，也不建议把关系类型写死成固定的 Cypher 类型。

### **5.1 第一阶段采用通用节点**

建议：

```
(:KnowledgeItem)
```

节点属性：

| 属性                  | 含义                 |
| ------------------- | ------------------ |
| `mysqlId`           | MySQL 知识 ID，稳定业务标识 |
| `projectId`         | 项目 ID              |
| `knowledgeType`     | 知识类型，允许扩展          |
| `title`             | 知识名称               |
| `content`           | 知识摘要或必要内容          |
| `confidence`        | 质量评估分数             |
| `active`            | 当前是否属于正式有效知识       |
| `projectionVersion` | 此节点的投影版本           |
| `updatedAt`         | 最近投影时间             |

注意：

- `mysqlId` 应映射 MySQL 的业务主键，不依赖 Neo4j 内部节点 ID。
- 建议将业务 ID 统一转成字符串，避免不同语言处理 64 位整数时出现精度问题。
- `projectId` 必须存在。
- 不需要把 MySQL 所有字段全部复制到 Neo4j。

### **5.2 第一阶段采用通用关系**

建议：

```
(:KnowledgeItem)-[:KNOWLEDGE_RELATION]->(:KnowledgeItem)
```

关系属性：

| 属性                  | 含义                  |
| ------------------- | ------------------- |
| `relationId`        | MySQL 关系 ID         |
| `projectId`         | 所属项目                |
| `relationType`      | 真实关系类型              |
| `label`             | 关系展示标签              |
| `rawRelation`       | AI 原始关系表述           |
| `confidence`        | 关系可信度               |
| `judgmentType`      | EXPLICIT / INFERRED |
| `active`            | 当前是否有效              |
| `projectionVersion` | 投影版本                |

例如：

```
MATCH (a:KnowledgeItem {mysqlId: $sourceId})
MATCH (b:KnowledgeItem {mysqlId: $targetId})

MERGE (a)-[r:KNOWLEDGE_RELATION {
    relationId: $relationId
}]->(b)

SET
    r.projectId = $projectId,
    r.relationType = $relationType,
    r.confidence = $confidence,
    r.active = true,
    r.projectionVersion = $projectionVersion;
```

这里有一个非常重要的技术原因：

Neo4j 的关系类型是 Cypher 结构的一部分，不能像普通字符串属性一样安全地通过 `$relationType` 参数替换。

因此，第一阶段采用固定的 `KNOWLEDGE_RELATION` 作为物理关系类型，把真实语义保存在 `relationType` 属性中。

这样将来即使增加新的科研关系类型，也不需要修改数据库结构。

### **5.3 不建议第一阶段复制完整证据**

目前 MySQL 已经保存：

- 节点证据。
- 关系证据。
- 论文 ID。
- Chunk ID。
- 页码。
- 原文片段。

Agent 也已经有关系详情、证据追溯和引用校验机制。

Agent功能全面报告-向量检索与图谱基座(1).md



因此建议：

```
Neo4j：
节点 + 关系 + 业务 ID + 项目 ID + 投影版本

MySQL：
完整证据 + 原始文本 + 论文信息 + 引用信息
```

Neo4j 返回 `relationId` 后，后端再回 MySQL 查询关系证据。

这样既避免证据冗余，又能确保 Agent 的引用始终来自 MySQL 的原始记录。

### **5.4 索引和约束**

建议在初期建立：

```
CREATE CONSTRAINT knowledge_item_identity
IF NOT EXISTS
FOR (n:KnowledgeItem)
REQUIRE (n.projectId, n.mysqlId) IS UNIQUE;
```

```
CREATE INDEX knowledge_item_type
IF NOT EXISTS
FOR (n:KnowledgeItem)
ON (n.projectId, n.knowledgeType);
```

```
CREATE INDEX knowledge_relation_lookup
IF NOT EXISTS
FOR ()-[r:KNOWLEDGE_RELATION]-()
ON (r.projectId, r.relationType);
```

这里需要在目标 Neo4j 版本和 Community Edition 环境中实际验证约束与索引语法、可用性。尤其是关系属性索引，不要把尚未验证的约束当成数据库已经具备的唯一性保障。

关系的幂等性第一阶段主要通过 `relationId` 和投影代码保证。

### **5.5 为什么不现在设计最终科研本体**

当前已有模型允许关系类型自由扩展，关系的 `relation_type` 并不是固定枚举。

Agent功能全面报告-向量检索与图谱基座.md



如果现在就创建：

```
(:METHOD)-[:IMPROVES]->(:METHOD)
(:FINDING)-[:SUPPORTS]->(:HYPOTHESIS)
(:DATASET)-[:USED_BY]->(:MODEL)
```

后续修改实体类型和关系类型时，会带来：

- Label 迁移。
- 关系类型迁移。
- Cypher 查询改写。
- 索引调整。
- 历史数据重新投影。

所以第一阶段先把数据库接入、投影、同步和查询抽象做好，等科研本体确定后再考虑物理 Label 和 Relationship Type 优化。

## **6. 知识状态、历史版本与 Neo4j 投影规则**

这部分需要结合你们最近讨论的产品调整。

你们已经倾向于：

- 产品交互上合并审核与发布。
- AI 生成的知识经过质量控制后，可以自动生效。
- 高风险、低置信度知识交给用户确认。
- 用户修改前保存历史快照。
- 普通历史快照按保留策略清理，重要版本长期保留。

因此，我建议 Neo4j 不再依赖旧设计中的 `APPROVED + PUBLISHED` 两个独立状态作为固定查询条件。

### **6.1 定义统一的正式知识准入规则**

建议增加一个业务概念：

**Projection Eligibility：是否允许进入正式知识图谱。**

这个概念不一定要成为数据库字段，可以由 MySQL 业务服务根据当前知识状态、质量控制结果和用户操作计算出来。

例如：

| 知识情况     | 是否允许投影       |
| -------- | ------------ |
| AI 刚抽取完成 | 否            |
| 质量检查中    | 否            |
| 高风险待用户确认 | 否            |
| 用户拒绝     | 否            |
| 满足自动生效策略 | 是            |
| 用户确认并生效  | 是            |
| 正式知识被修改  | 新版本生效后更新     |
| 正式知识被撤销  | 否            |
| 历史快照     | 否            |
| 恢复历史版本   | 恢复后的当前版本允许投影 |

这样可以兼容未来知识状态变化，而不用让 Neo4j 直接理解整个业务生命周期。

### **6.2 历史版本如何处理**

我建议区分三个版本概念：

| 版本概念                   | 归属    | 作用             |
| ---------------------- | ----- | -------------- |
| Knowledge Version      | MySQL | 某条知识的修改历史      |
| Project Graph Snapshot | MySQL | 某个项目在某个时刻的图谱快照 |
| Projection Version     | Neo4j | 当前节点或关系的同步版本   |

它们不应该混为一谈。

**默认情况下，Neo4j 只保存当前正式知识网络，不保存所有历史版本的完整图结构。**

历史版本保存在 MySQL，需要恢复时：

1. 用户选择历史版本。
2. MySQL 生成新的当前知识版本。
3. 更新正式知识状态。
4. 产生投影事件。
5. Neo4j 更新为恢复后的当前状态。

这和你们希望的“修改前快照，超过保留策略后清理”完全兼容。

另外，建议对正在被 Agent 分析记录、重要用户标记或其他知识引用的历史版本增加保护，避免定期清理导致无法追溯。

### **6.3 不要直接删除现有图谱版本功能**

当前报告显示，`KnowledgeGraphVersionService` 已经实现图谱快照、对比和恢复，并且同一项目最多有一个已发布版本。

Agent功能全面报告-向量检索与图谱基座.md



因此，不应该因为合并审核和发布，就直接删除 `biz_knowledge_graph_version`。

我建议先审计它的实际用途，再决定：

- 是否继续作为项目级图谱快照。
- 是否调整成历史版本和恢复机制。
- 是否仅保留必要的快照元数据。
- 是否需要将旧的 `DRAFT/PUBLISHED` 状态迁移到新的知识生效规则。

**产品交互合并，不等于数据库历史版本机制全部废弃。**

## **7. MySQL 到 Neo4j 的数据同步机制**

这一部分决定系统能否长期稳定运行。

我明确不建议使用下面这种方式：

```
用户修改知识
    ↓
MySQL 写入
    ↓
Neo4j 写入
```

因为两套数据库没有普通的跨库 ACID 事务。

如果 MySQL 写入成功而 Neo4j 失败，就会产生不一致。

### **7.1 采用 Transactional Outbox**

建议架构：

MySQL 业务数据和 Outbox 事件在同一事务提交。

即使 Neo4j 暂时不可用，事件也不会丢失，恢复后可以继续同步。

### **7.2 建议增加 Outbox 表**

建议概念结构如下：

`biz_knowledge_graph_outbox`

| 字段                | 类型建议        | 含义                                        |
| ----------------- | ----------- | ----------------------------------------- |
| id                | BIGINT      | 主键                                        |
| event_id          | VARCHAR(64) | 全局唯一事件 ID                                 |
| project_id        | BIGINT      | 项目 ID                                     |
| aggregate_type    | VARCHAR(32) | KNOWLEDGE_ITEM / RELATION                 |
| aggregate_id      | VARCHAR(64) | 对应实体或关系 ID                                |
| aggregate_version | BIGINT      | 实体或关系版本                                   |
| event_type        | VARCHAR(64) | 事件类型                                      |
| payload           | JSON        | 投影需要的数据或事件内容                              |
| status            | VARCHAR(20) | PENDING / PROCESSING / SUCCEEDED / FAILED |
| retry_count       | INT         | 重试次数                                      |
| next_retry_at     | DATETIME    | 下次重试时间                                    |
| created_at        | DATETIME    | 创建时间                                      |
| processed_at      | DATETIME    | 完成时间                                      |
| error_message     | TEXT        | 最近失败原因                                    |

这是建议的数据结构，不是要求你直接照搬建表。需要先审计现有任务表、事件表和 Flyway 最新迁移版本，避免重复实现。

### **7.3 需要支持的事件**

| 事件                      | Neo4j 处理      |
| ----------------------- | ------------- |
| `KNOWLEDGE_ACTIVATED`   | 创建或更新节点       |
| `KNOWLEDGE_UPDATED`     | 更新节点属性        |
| `KNOWLEDGE_DEACTIVATED` | 移除正式节点及相关投影关系 |
| `RELATION_ACTIVATED`    | 创建关系          |
| `RELATION_UPDATED`      | 更新关系          |
| `RELATION_DEACTIVATED`  | 删除或停用关系       |
| `KNOWLEDGE_MERGED`      | 合并后的节点投影更新    |
| `KNOWLEDGE_SPLIT`       | 拆分后的节点和关系重新投影 |
| `PAPER_REMOVED`         | 检查并处理来源失效的知识  |
| `KNOWLEDGE_RESTORED`    | 恢复后的知识重新投影    |
| `PROJECT_GRAPH_REBUILT` | 触发项目级全量重建     |

论文删除尤其需要注意：不能简单认为删除论文就应该删除所有相关知识。因为一个实体或关系可能有多个论文来源，需要重新计算其证据和生效资格。

### **7.4 版本幂等与乱序处理**

例如：

```
事件 A：knowledgeId=1001，version=5
事件 B：knowledgeId=1001，version=6
```

如果 B 先到达，A 后到达，不能让 A 覆盖 B。

因此 Neo4j 更新时必须比较：

```
incomingVersion > storedProjectionVersion
```

只有更新版本更大时才允许覆盖。

另外：

- `eventId` 必须唯一。
- 同一个事件重复执行不能重复创建节点和关系。
- 事件消费失败必须重试。
- 超过重试上限进入失败队列。
- 失败事件支持人工重放。
- 投影操作必须能根据 MySQL 当前状态重建。

### **7.5 Outbox 消费者的处理建议**

建议采用：

```
GraphProjectionWorker
    ├── OutboxPoller
    ├── EventDeserializer
    ├── ProjectionEventHandler
    ├── Neo4jGraphWriter
    ├── RetryScheduler
    └── ProjectionCheckpoint
```

第一阶段可以采用 Spring 定时轮询，不必先引入 Kafka 或其他消息队列。

例如：

- 每次取 100 条待处理事件。
- 使用 `FOR UPDATE SKIP LOCKED` 避免多个消费者重复领取。
- 使用批量事务写入 Neo4j。
- 成功后标记事件完成。
- 失败后按指数退避重试。
- 达到重试上限后转入失败队列。

事件领取时还应设置租约或超时恢复机制，避免 Worker 崩溃后事件一直处于 `PROCESSING` 状态。

## **8. 项目权限隔离和查询安全**

这是 ResearchOS 接入 Neo4j 时不能妥协的部分。

你们当前系统已经在检索入口执行项目权限检查，知识和图谱工具也有项目隔离要求。

Agent功能全面报告-向量检索与图谱基座(1).md



Neo4j 必须延续这套规则。

### **8.1 每个节点和关系必须携带 projectId**

节点：

```
(:KnowledgeItem {
    mysqlId: "1001",
    projectId: "2001"
})
```

关系：

```
[:KNOWLEDGE_RELATION {
    relationId: "3001",
    projectId: "2001"
}]
```

### **8.2 每次查询都要进行项目过滤**

例如查询邻域：

```
MATCH (n:KnowledgeItem {
    mysqlId: $knowledgeId,
    projectId: $projectId
})

MATCH (n)-[r:KNOWLEDGE_RELATION*1..2]-(m:KnowledgeItem)

WHERE
    m.projectId = $projectId
    AND all(rel IN r WHERE
        rel.projectId = $projectId
        AND rel.active = true
    )

RETURN n, r, m
LIMIT $limit;
```

注意：这里是结构示意，正式查询还需要结合实际图数据结构、方向要求和路径长度限制编写。

### **8.3 权限检查应放在哪一层**

建议：

```
Controller
    ↓
ProjectAccessGuard
    ↓
KnowledgeGraphService
    ↓
GraphQueryPolicy
    ↓
Neo4jGraphRepository
```

权限检查不能只放在 Controller。

因为未来 Agent、后台任务和其他服务可能绕过 Controller 直接调用图谱服务。

还要注意：路径上的每个节点和关系都必须满足项目条件，不能只检查起点和终点。

### **8.4 禁止 Agent 直接生成任意 Cypher**

Agent 只能使用业务工具：

- `search_entities`
- `get_entity_neighborhood`
- `find_relation_paths`
- `get_relation_detail`
- `explore_cross_paper`
- `list_entity_evidence`

这些工具当前已经存在，不应该为了 Neo4j 接入重新发明一套 Agent 工具。

Agent功能全面报告-向量检索与图谱基座.md



Neo4j 的 Cypher 应由后端服务预先编写，Agent 只能传入经过校验的参数。

## **9. 后端模块结构清单**

建议在现有 `com.researchos.knowledge` 模块下增加 Neo4j 相关能力，而不是单独建立一个与知识模块无关的数据库业务模块。

推荐结构：

```
com.researchos.knowledge
│
├── model
│   ├── KnowledgeItem
│   ├── KnowledgeRelation
│   └── KnowledgeEvidence
│
├── service
│   ├── KnowledgeService
│   └── KnowledgeGraphService
│
├── graph
│   ├── GraphRepository
│   ├── MySqlGraphRepository
│   ├── GraphQueryPolicy
│   ├── GraphQueryResult
│   │
│   ├── neo4j
│   │   ├── Neo4jConfig
│   │   ├── Neo4jClient
│   │   ├── Neo4jGraphRepository
│   │   ├── Neo4jGraphWriter
│   │   ├── Neo4jGraphReader
│   │   ├── Neo4jQueryBuilder
│   │   └── Neo4jHealthIndicator
│   │
│   └── projection
│       ├── GraphProjectionService
│       ├── GraphProjectionWorker
│       ├── GraphProjectionEvent
│       ├── GraphProjectionHandler
│       ├── GraphRebuildService
│       ├── GraphReconciliationService
│       └── GraphProjectionMetrics
│
└── event
    ├── GraphOutboxEvent
    ├── GraphOutboxMapper
    └── GraphOutboxService
```

说明：

- `GraphRepository` 负责统一查询接口。
- `MySqlGraphRepository` 保留现有实现。
- `Neo4jGraphRepository` 实现复杂图查询。
- `GraphProjectionService` 负责写入投影。
- `GraphRebuildService` 负责全量重建。
- `GraphReconciliationService` 负责数据对账。

不需要一次性全部实现。可以按照后面的阶段顺序逐步增加。

### **9.1 建议的查询接口**

```
public interface GraphRepository {

    GraphResult searchEntities(GraphQuery query);

    GraphResult getNeighborhood(
        String projectId,
        String knowledgeId,
        int depth
    );

    GraphPathResult findPaths(
        String projectId,
        String sourceId,
        String targetId,
        int maxDepth,
        int maxPaths
    );

    GraphRelationDetail getRelationDetail(
        String projectId,
        String relationId
    );
}
```

以上是接口设计示例，最终应适配你们现有 `KnowledgeGraphService` 的方法签名，避免重复建设第二套业务接口。

### **9.2 保持 Agent 工具不变**

建议保留现有六个图谱工具的名称、参数协议和输出格式。

只替换底层查询实现：

```
Agent Tool
    ↓
KnowledgeGraphService
    ↓
GraphRepository
    ├── MySqlGraphRepository
    └── Neo4jGraphRepository
```

这样 Agent 不需要知道图数据库已经发生变化。

## **10. Neo4j 查询能力实施清单**

按照现有图谱工具和未来科研分析需求，我建议将查询能力分成三个阶段。

| 阶段    | 能力       | 是否第一期必做 |
| ----- | -------- | ------- |
| 基础查询  | 节点搜索     | 是       |
| 基础查询  | 节点邻域     | 是       |
| 基础查询  | 关系详情     | 是       |
| 基础查询  | 两节点路径查询  | 是       |
| 跨论文分析 | 实体跨论文关联  | 是       |
| 跨论文分析 | 多篇论文观点冲突 | 第二阶段    |
| 科研分析  | 方法演化路径   | 第二阶段    |
| 科研分析  | 方法组合关系分析 | 第二阶段    |
| 科研分析  | 候选研究空白分析 | 后续      |

建议第一阶段的查询限制：

```
app:
  knowledge-graph:
    query:
      default-depth: 2
      max-depth: 5
      default-max-paths: 5
      max-paths: 10
      max-nodes: 500
      timeout-seconds: 5
```

注意，路径查询、邻域查询和项目总览不是同一种查询。

不要直接把一个项目的所有节点、关系一次性全部返回给 Agent。

仍然应该使用现有的工具调用预算、证据融合预算和路径深度限制。

## **11. 全量回填、增量同步与灰度切换**

我建议把接入实施分成七个阶段。

## **Neo4j 接入路线图**

1. **P0：接入前审计**

   确认现有知识表、关系表、证据表、版本表、权限规则、Flyway 最新版本及 Agent 服务接口。

   前置阶段
2. **P1：部署 Neo4j**

   建立 Docker Compose、持久化、认证、网络和备份配置；完成连接验证。
3. **P2：建立通用投影模型**

   建立节点、关系属性映射、唯一约束、索引、项目隔离和投影版本机制。
4. **P3：全量回填**

   从 MySQL 导入当前正式知识，按项目批次写入 Neo4j，校验数据。
5. **P4：增量同步**

   实现 Outbox、Worker、幂等、重试、失败恢复和定期对账。
6. **P5：影子查询与灰度切换**

   对比 MySQL 与 Neo4j 的查询结果、耗时、权限隔离和证据完整性。
7. **P6：正式启用与运维**

   逐步启用 Neo4j 查询，保留 MySQL 回退能力，建立备份恢复和监控。

### **P0：接入前审计**

必须先完成：

- 审计 `biz_knowledge_item` 的完整字段。
- 审计 `biz_knowledge_relation` 的完整字段。
- 审计 `biz_knowledge_source` 的实际用途。
- 审计关系证据是否还有独立存储。
- 审计 `biz_knowledge_graph_version` 的快照结构。
- 审计知识修改、删除、合并和恢复操作。
- 确认正式知识的准入规则。
- 确认项目权限的统一校验入口。
- 审计现有图谱工具接口。
- 确认最新 Flyway 迁移版本。
- 明确哪些功能可以复用，哪些需要补充。

**特别提醒：当前报告提到 V27 已经增加关系引用字段，但这不代表 V27 就一定是你本地分支的最新迁移。新增 Outbox 迁移必须以实际仓库为准。**&#x20;

Agent功能全面报告-向量检索与图谱基座(1).md



### **P1：部署环境**

- 建立 `deploy/neo4j`。
- 建立 Docker Compose。
- 建立独立 `.env.neo4j`。
- 建立数据持久化目录。
- 建立日志目录。
- 配置数据库账号和密码。
- 限制端口暴露范围。
- 完成 Browser 登录。
- 完成 Bolt 连接测试。
- 完成容器重启后的数据持久性测试。

### **P2：通用图投影模型**

- 确定节点唯一业务标识。
- 确定关系唯一业务标识。
- 确定 `projectId` 的类型和传递方式。
- 确定节点和关系的投影字段。
- 建立唯一约束和索引。
- 建立 Cypher 参数化查询规范。
- 建立投影版本规则。
- 建立知识准入策略。
- 完成节点和关系的单元测试。

### **P3：全量回填**

- 按项目读取当前正式知识。
- 按批次写入 Neo4j。
- 处理孤立节点。
- 处理无效关系端点。
- 处理重复实体和关系。
- 记录每个项目的回填状态。
- 支持中断后继续。
- 支持清空指定项目投影后重新回填。
- 完成回填后数据校验。

建议回填任务具备：

```
projectId
batchSize
cursor
totalNodes
processedNodes
totalRelations
processedRelations
failedCount
startedAt
finishedAt
status
```

不要用一个超长事务完成所有项目的回填。

### **P4：增量同步**

- 建立 Outbox。
- 业务修改和事件写入同一事务。
- 建立 Worker。
- 建立事件幂等。
- 建立版本冲突检测。
- 建立失败重试。
- 建立失败事件查询。
- 建立手动重放。
- 建立删除同步。
- 建立实体合并、拆分同步。
- 建立历史恢复同步。
- 建立项目级重建能力。

### **P5：影子查询**

至少验证：

- 节点搜索结果一致。
- 节点邻域结果一致。
- 关系方向一致。
- 路径结果一致。
- 关系类型和置信度一致。
- 项目隔离一致。
- 失效知识不会被返回。
- 关系证据仍可回 MySQL 追溯。
- 查询耗时和资源占用符合预期。

### **P6：正式启用**

- 先启用单个测试项目。
- 再启用少量真实项目。
- 观察同步延迟。
- 观察查询耗时。
- 观察错误率。
- 观察数据对账结果。
- 验证 MySQL 回退。
- 验证 Neo4j 故障恢复。
- 完成备份恢复演练。
- 最后才考虑扩大启用范围。

## **12. 数据一致性和对账机制**

这部分建议独立开发，不要等出现问题再补。

### **12.1 对账不能只比较数量**

例如：

```
MySQL 节点数量 = 10000
Neo4j 节点数量 = 10000
```

这并不意味着数据一致。

还应该比较：

| 对账内容 | 检查                       |
| ---- | ------------------------ |
| 节点   | 是否缺失                     |
| 节点属性 | 标题、类型、状态是否一致             |
| 关系   | 是否缺失                     |
| 关系端点 | 起点和终点是否正确                |
| 关系语义 | relationType 是否一致        |
| 项目归属 | projectId 是否一致           |
| 投影版本 | 是否存在落后版本                 |
| 删除数据 | 是否存在残留节点和关系              |
| 证据引用 | relationId 是否能在 MySQL 找到 |
| 孤立节点 | 是否存在异常残留                 |

### **12.2 推荐对账策略**

- 每次全量回填后：完整对账。
- 每日：项目级数量和版本对账。
- 每周：抽样属性和关系对账。
- 发生同步故障后：针对失败项目全量对账。
- 用户手动重建后：完整对账。

对账发现差异后，不要直接在 Neo4j 手工修复。

应该优先回 MySQL 获取正确状态，然后重新投影。

### **12.3 监控指标**

建议最少提供：

| 指标                          | 含义      |
| --------------------------- | ------- |
| `neo4j_available`           | 数据库是否可用 |
| `projection_pending_count`  | 待处理事件数  |
| `projection_failed_count`   | 失败事件数   |
| `projection_lag_seconds`    | 投影延迟    |
| `projection_success_total`  | 成功事件数   |
| `projection_retry_total`    | 重试次数    |
| `graph_query_duration`      | 图查询耗时   |
| `graph_query_error_total`   | 图查询错误次数 |
| `graph_reconciliation_diff` | 对账差异数量  |

## **13. 备份、恢复与运维配置**

### **13.1 备份原则**

MySQL 是事实源，Neo4j 是投影数据，因此：

- MySQL 必须进行正式备份。
- Neo4j 也必须备份，但不必把它作为唯一知识数据恢复来源。
- Neo4j 备份失败不能影响 MySQL 业务写入。
- Neo4j 丢失后，应能从 MySQL 全量重建。

Neo4j 备份应使用适用于实际部署 Edition 和版本的官方备份方式。不要把直接复制正在运行中的 `/data` 目录当成可靠的在线备份方案。

### **13.2 建议恢复流程**

```
Neo4j 故障
    ↓
确认 MySQL 正常
    ↓
停止 Neo4j 查询流量
    ↓
修复或重建 Neo4j
    ↓
执行 MySQL 全量回填
    ↓
补充回填期间新增的 Outbox 事件
    ↓
完成对账
    ↓
恢复 Neo4j 查询流量
```

这里建议设置项目级投影状态：

```
NOT_INITIALIZED
BACKFILLING
SYNCING
READY
DEGRADED
REBUILDING
FAILED
```

只有 `READY` 的项目才允许切换到 Neo4j 查询。

## **14. 验收标准**

建议将 Neo4j 接入的验收分为四类。

### **A. 部署验收**

- Docker Compose 可以正常启动。
- 数据库有认证保护。
- 数据持久化有效。
- 应用能够通过 Bolt 连接。
- Neo4j 不对公网直接开放。
- 容器重启后数据不丢失。

### **B. 数据验收**

- MySQL 当前正式知识能够完整回填。
- 节点和关系没有遗漏。
- 项目归属正确。
- 关系方向正确。
- 关系类型保留原始语义。
- 所有关系可以回查 MySQL。
- 历史快照不会误入当前正式图谱。

### **C. 业务验收**

- Agent 现有六个图谱工具仍可正常使用。
- 节点邻域查询正常。
- 多跳路径查询正常。
- 关系详情正常。
- 跨论文查询正常。
- 权限隔离正常。
- 删除和恢复同步正常。
- MySQL 回退正常。

### **D. 可靠性验收**

- 同步事件支持重复执行。
- 事件乱序不会覆盖新版本。
- Neo4j 故障不会丢失 MySQL 知识。
- 失败事件能够重试。
- 支持项目级重建。
- 支持数据对账。
- 支持完整恢复演练。

## **15. 最终建议的实施优先级**

我不建议一次性把以上所有能力都开发完成。

按照目前 ResearchOS 的进度，推荐如下：

| 优先级 | 任务              | 产出             |
| --- | --------------- | -------------- |
| P0  | 现有知识数据和服务审计     | 接入差距清单         |
| P1  | Neo4j Docker 部署 | 可用数据库          |
| P1  | Java Driver 接入  | 后端连接能力         |
| P1  | 通用节点和关系投影模型     | 基础图结构          |
| P2  | 全量回填            | MySQL → Neo4j  |
| P2  | Outbox 增量同步     | 持续一致性          |
| P2  | 项目隔离与查询实现       | 安全图查询          |
| P3  | 影子查询            | 结果对比           |
| P3  | Agent 查询切换      | Neo4j 正式参与科研问答 |
| P4  | 监控、对账和恢复        | 生产运维能力         |
| P5  | 最终科研本体优化        | 领域模型迭代         |

**我认为第一阶段的合理交付边界是：Neo4j 可以启动、Java 可以连接、MySQL 数据可以全量投影、后续修改可以增量同步、查询可以通过统一接口访问。**

暂时不需要实现复杂的科研图算法，也不需要确定最终知识图谱本体。

## **16. 可以直接交给开发执行的任务清单**

以下清单可以作为后续二次开发任务的入口：

**Neo4j 接入任务进度**

# **0/17**

审计现有知识表、关系表、证据表和图谱版本表

P0

审计最新 Flyway 迁移和 KnowledgeGraphService 接口

P0

确定正式知识投影准入规则

P0

新增 Neo4j Docker Compose 部署配置

P1

配置 Neo4j 账号、持久化和网络访问

P1

引入 Neo4j Java Driver

P1

新增 Neo4jConfig 和连接健康检查

P1

实现通用 KnowledgeItem 节点投影

P1

实现通用 KNOWLEDGE_RELATION 关系投影

P1

建立索引、唯一约束和 Cypher 查询规范

P1

实现全量回填和断点续传

P2

实现 MySQL Transactional Outbox

P2

实现异步投影 Worker、重试和幂等

P2

实现项目级权限过滤和查询限制

P2

实现 Neo4j 影子查询和结果比较

P3

保留 MySQL 回退并逐项目灰度切换

P3

实现对账、监控、备份和恢复演练

P4

重置进度

## **17. 需要提前确定的几个实施参数**

方案已经可以作为实施基线，但真正开始写代码之前，我建议把下面几个参数作为部署决策记录下来：

| 决策项      | 我的建议                       |
| -------- | -------------------------- |
| Neo4j 版本 | 5.26 LTS                   |
| Edition  | Community                  |
| 部署方式     | Docker Compose             |
| 数据库定位    | MySQL 派生读模型                |
| 图谱模型     | 通用节点 + 通用关系                |
| 关系类型     | 属性保存，暂不固化成物理关系类型           |
| 证据存储     | 继续保留在 MySQL                |
| 同步机制     | Transactional Outbox       |
| 全量导入     | 项目级批量回填                    |
| 增量更新     | 异步 Worker                  |
| Agent 接入 | 保持现有工具协议                   |
| 查询切换     | MySQL → Shadow → Neo4j     |
| 历史版本     | MySQL 保存快照，Neo4j 只投影当前正式状态 |

**最后一个我特别想强调的建议：不要把 Neo4j 接入理解为一次数据库迁移。**

ResearchOS 的 MySQL 知识模型、质量控制、用户确认和历史版本机制才是整个系统的业务核心。Neo4j 的价值在于提升图查询和知识关联能力。

如果按照这份方案推进，即使未来决定更换图数据库，或者最终科研知识本体发生较大变化，MySQL 的知识事实、证据和业务流程也不需要推倒重来。

### **官方技术参考**

- [Neo4j Docker Compose 部署](https://neo4j.com/docs/operations-manual/current/docker/docker-compose-standalone/?utm_source=chatgpt.com)
- [Neo4j Docker 配置参数](https://neo4j.com/docs/operations-manual/current/docker/configuration/?utm_source=chatgpt.com)
- [Neo4j Java Driver 安装](https://neo4j.com/docs/java-manual/current/install/?utm_source=chatgpt.com)
- [Neo4j Java Driver 连接管理](https://neo4j.com/docs/java-manual/current/connect/?utm_source=chatgpt.com)
- [Neo4j 系统与 Java 版本要求](https://neo4j.com/docs/operations-manual/current/installation/requirements/?utm_source=chatgpt.com)




# **写在最后（开发者我的补充修改）**
## **论文阅读批注**
论文阅读的定位导航、选中翻译、批注解释等功能作为一个集成亮点，功能比较完善，我们认为这些个人数据标注（段落选中、上色、批注、翻译等）可以作为后续知识图谱构建、重点突出的参考；其次，用户个人的习惯与之前提到的用户审核修改习惯均可以适当沉淀为个人记忆/规则，请你在后续完善agent建设文档的撰写中考虑这一点（先深度思考并与我讨论，然后撰写相关部分文档）