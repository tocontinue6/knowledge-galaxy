/** 项目状态，与后端 biz_project.status 取值一致 */
export type ProjectStatus = 'ACTIVE' | 'ARCHIVED'

/** 项目实体，字段与后端 ProjectResponse 一一对应（id 为数字） */
export interface Project {
  id: number
  name: string
  description: string | null
  researchField: string | null
  /** 项目默认模型；null 表示未设置 */
  defaultModelProfileId: number | null
  status: ProjectStatus
  startDate: string | null
  endDate: string | null
  createdAt: string
  updatedAt: string
  version: number
}

/** 项目分页查询参数，pageNum 从 1 开始 */
export interface ProjectListQuery {
  status?: ProjectStatus | ''
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 创建项目请求体，与 ProjectCreateRequest 对齐 */
export interface ProjectCreatePayload {
  name: string
  description?: string | null
  researchField?: string | null
  startDate?: string | null
  endDate?: string | null
}

/** 更新项目请求体，version 用于乐观锁 */
export interface ProjectUpdatePayload extends ProjectCreatePayload {
  status?: ProjectStatus
  version: number
}

/** 项目概览统计，字段与 ProjectOverviewResponse 一一对应 */
export interface ProjectOverview {
  id: number
  name: string
  status: ProjectStatus
  researchField: string | null
  createdAt: string
  fileCount: number
  paperCount: number
  knowledgeCount: number
  conversationCount: number
  pendingTaskCount: number
}
