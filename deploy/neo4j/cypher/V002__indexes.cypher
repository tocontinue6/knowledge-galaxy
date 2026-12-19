// 知识节点与关系查询索引
// 执行：docker exec -i researchos-neo4j cypher-shell -u neo4j -p <password> -f /cypher/V002__indexes.cypher

CREATE INDEX knowledge_item_type IF NOT EXISTS
FOR (n:KnowledgeItem)
ON (n.projectId, n.knowledgeType);

CREATE INDEX knowledge_item_status IF NOT EXISTS
FOR (n:KnowledgeItem)
ON (n.projectId, n.reviewStatus);

CREATE INDEX knowledge_relation_lookup IF NOT EXISTS
FOR ()-[r:KNOWLEDGE_RELATION]-()
ON (r.projectId, r.relationType);
