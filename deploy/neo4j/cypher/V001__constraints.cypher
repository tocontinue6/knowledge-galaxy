// 知识节点与关系唯一约束（Community Edition 属性唯一约束）
// 执行：docker exec -i researchos-neo4j cypher-shell -u neo4j -p <password> -f /cypher/V001__constraints.cypher

CREATE CONSTRAINT knowledge_item_identity IF NOT EXISTS
FOR (n:KnowledgeItem)
REQUIRE (n.projectId, n.mysqlId) IS UNIQUE;

CREATE CONSTRAINT knowledge_relation_identity IF NOT EXISTS
FOR ()-[r:KNOWLEDGE_RELATION]-()
REQUIRE r.relationId IS UNIQUE;
