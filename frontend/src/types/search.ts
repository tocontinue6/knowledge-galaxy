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
