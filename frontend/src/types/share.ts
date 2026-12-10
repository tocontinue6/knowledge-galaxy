/** 可定向分享的资源类型，与后端 ShareService 支持的 resourceType 一致 */
export type ShareResourceType =
  | 'KNOWLEDGE_GRAPH'
  | 'IDEA'
  | 'DATASET'
  | 'MODEL'
  | 'EXPERIMENT'
  | 'ACHIEVEMENT'
  | 'PROJECT'

/** 分享权限，EDIT 表示接收方可编辑 */
export type SharePermission = 'VIEW' | 'EDIT'

/** 知识图谱快照节点：仅已审核知识 */
export interface ShareGraphNode {
  id: number
  title: string
  knowledgeType: string
  reviewStatus: string
}

/** 知识图谱快照边：仅已确认关系 */
export interface ShareGraphEdge {
  sourceId: number
  targetId: number
  relationType: string
  label: string | null
}

/** 分享快照：图谱类型带 nodes/edges，其他类型只带摘要信息 */
export interface ShareSnapshot {
  nodes?: ShareGraphNode[]
  edges?: ShareGraphEdge[]
  summary?: string | null
  projectId?: number | null
  updatedAt?: string | null
}

/** 定向分享记录，字段与后端 ShareResponse 一一对应 */
export interface ShareRecord {
  id: number
  ownerId: number
  ownerName: string
  resourceType: ShareResourceType
  resourceId: number
  resourceTitle: string
  targetUserId: number
  targetUserName: string
  permission: SharePermission
  note: string | null
  snapshot: ShareSnapshot | null
  expiresAt: string | null
  /** 已过期：后端按 expiresAt 与当前时间比较得出 */
  expired: boolean
  revoked: boolean
  createdAt: string
}

/** 创建分享请求体，expiresAt 为空表示长期有效 */
export interface ShareCreatePayload {
  resourceType: ShareResourceType
  resourceId: number
  targetUserId: number
  permission: SharePermission
  expiresAt: string | null
  note: string | null
}

/** 资源类型中文标签 */
export const SHARE_RESOURCE_LABELS: Record<ShareResourceType, string> = {
  KNOWLEDGE_GRAPH: '知识图谱',
  IDEA: '科研想法',
  DATASET: '数据集',
  MODEL: '模型算法',
  EXPERIMENT: '实验记录',
  ACHIEVEMENT: '科研成果',
  PROJECT: '科研项目',
}

/** 权限中文标签 */
export const SHARE_PERMISSION_LABELS: Record<SharePermission, string> = {
  VIEW: '只读',
  EDIT: '可编辑',
}

/** 共享知识图谱节点：包含内容，便于接收方阅读与编辑 */
export interface SharedGraphNode {
  id: number
  title: string
  content: string
  knowledgeType: string
  reviewStatus: string
}

/** 共享知识图谱关系 */
export interface SharedGraphEdge {
  id: number
  sourceId: number
  targetId: number
  relationType: string
  label: string | null
}

/** 共享知识图谱详情：editable 由分享权限决定 */
export interface SharedGraph {
  shareId: number
  projectId: number
  projectName: string
  permission: SharePermission
  editable: boolean
  nodes: SharedGraphNode[]
  edges: SharedGraphEdge[]
}

/** 调整分享请求：expiresAt 为空表示长期有效 */
export interface ShareUpdatePayload {
  permission?: SharePermission
  expiresAt: string | null
}

/** 共享知识节点编辑请求 */
export interface SharedNodePayload {
  title: string
  content: string
  knowledgeType: string
}

/** 共享知识关系创建请求 */
export interface SharedRelationPayload {
  sourceKnowledgeId: number
  targetKnowledgeId: number
  relationType: string | null
  label: string | null
  description: string | null
}

/** 知识类型中文标签，与后端 KNOWLEDGE_TYPES 一致 */
export const SHARED_KNOWLEDGE_TYPE_LABELS: Record<string, string> = {
  RESEARCH_PROBLEM: '研究问题',
  BACKGROUND: '研究背景',
  CONCEPT: '概念',
  METHOD: '研究方法',
  DATASET: '数据集',
  DATA_PROCESSING: '数据处理',
  EXPERIMENT: '实验设计',
  METRIC: '评价指标',
  FINDING: '研究发现',
  CONTRIBUTION: '创新贡献',
  LIMITATION: '研究局限',
  DATA: '数据（历史）',
}
