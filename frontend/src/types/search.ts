/** 搜索分组类型，与后端 SearchGroup.type 取值一致 */
export type SearchGroupType =
  | 'PROJECT'
  | 'PAPER'
  | 'KNOWLEDGE'
  | 'GAP'
  | 'IDEA'
  | 'DATASET'
  | 'MODEL'
  | 'EXPERIMENT'
  | 'ACHIEVEMENT'
  | 'GROUP'

/** 单条搜索结果，route 由后端生成，前端直接作为前端路由跳转 */
export interface SearchItem {
  id: number
  title: string
  /** 副标题：类型、状态或期刊年份，可能为空 */
  subtitle: string | null
  /** 资源所属项目，文献与小组可能为空 */
  projectId: number | null
  /** 前端路由，例如 /knowledge/12 或 /explore?tab=groups */
  route: string
}

/** 一类资源的搜索结果 */
export interface SearchGroup {
  type: SearchGroupType
  label: string
  items: SearchItem[]
}

/** 全局搜索响应，只包含有命中的分组 */
export interface SearchResponse {
  keyword: string
  groups: SearchGroup[]
}

/** 公开成果，仅后端 public_visible=1 的成果会出现在这里 */
export interface PublicAchievementItem {
  id: number
  title: string
  achievementType: string
  status: string
  achievedAt: string | null
  venue: string | null
  description: string | null
}

/** 公开科研小组，仅 PUBLIC + ACTIVE */
export interface PublicGroupItem {
  id: number
  name: string
  description: string | null
  researchFields: string | null
  keywords: string[]
  recruitStatus: string
  recruitCount: number | null
  maxMembers: number | null
  mentorName: string
}

/** 公开资源分页查询参数，pageNum 从 1 开始 */
export interface PublicResourceQuery {
  keyword?: string
  pageNum: number
  pageSize: number
}
