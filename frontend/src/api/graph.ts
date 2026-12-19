import { http } from '@/request/http'
import type { KnowledgeRelation } from '@/types/graph'

/** 单条知识的直接关联关系（知识库既有详情页使用） */
export function fetchKnowledgeRelations(knowledgeId: number): Promise<KnowledgeRelation[]> {
  return http.get<KnowledgeRelation[]>(`/v1/knowledge/${knowledgeId}/relations`)
}
