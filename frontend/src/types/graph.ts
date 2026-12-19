/** 关系类别：HIERARCHY=层级归属，SEMANTIC=重要语义关联，LEGACY=旧图谱兼容记录 */
export type RelationKind = 'HIERARCHY' | 'SEMANTIC' | 'LEGACY'

/** 关系来源：人工创建 / 旧 AI 推荐 / 旧 AI 草稿 */
export type RelationSourceType = 'MANUAL' | 'AI_SUGGESTED' | 'AI_DRAFT' | 'IMPORTED' | 'GRAPH_RESTORE'

/** 关系判断方式：EXPLICIT=原文明确陈述，INFERRED=AI 归纳推断 */
export type RelationJudgmentType = 'EXPLICIT' | 'INFERRED'

/**
 * 知识关系（知识库详情关系列表兼容使用）。
 * 关系类型中文名由后端按受控注册表 / 旧记录兼容标签解析后返回 relationTypeLabel。
 */
export interface KnowledgeRelation {
  id: number
  projectId: number
  sourceKnowledgeId: number
  targetKnowledgeId: number
  sourceTitle: string
  targetTitle: string
  relationType: string
  relationTypeLabel: string
  relationKind: RelationKind | null
  label: string | null
  description: string | null
  sourceType: RelationSourceType
  reviewStatus: string
  confidence: number | null
  paperId: number | null
  evidenceText: string | null
  evidencePage?: number | null
  evidenceChunkId?: number | null
  judgmentType?: RelationJudgmentType | null
  createdAt: string
  updatedAt: string
}
