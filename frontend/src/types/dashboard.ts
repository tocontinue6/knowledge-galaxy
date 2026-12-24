import type { ProjectStatus } from './project'

/** 科研工作台聚合概览，字段与后端 DashboardSummaryResponse 一一对应 */
export interface DashboardSummary {
  // 兼容原有统计字段
  projectCount: number
  paperCount: number
  knowledgeCount: number
  pendingKnowledgeCount: number
  runningTaskCount: number
  recentProjects: DashboardProjectItem[]
  pendingTasks: DashboardTaskItem[]
  /** 最近一次记录过页码的阅读进度，无记录时为 null */
  lastReading: DashboardReadingItem | null
  // 科研工作台统计
  activeProjectCount: number
  archivedProjectCount: number
  pendingReadingCount: number
  pendingRelationCount: number
  readingStats: DashboardReadingStats
  knowledgeReviewStats: DashboardReviewStats
  taskStats: DashboardTaskStats
  recentProjectDetails: DashboardProjectDetailItem[]
  resourceDistribution: DashboardResourceItem[]
  trends: DashboardTrendSeries
  importantTasks: DashboardImportantTaskItem[]
}

/** 文献阅读状态分布：未读 / 阅读中 / 已完成 */
export interface DashboardReadingStats {
  unread: number
  reading: number
  read: number
  total: number
}

/** 知识审核状态分布：待审核 / 已通过 / 已驳回 */
export interface DashboardReviewStats {
  pending: number
  approved: number
  rejected: number
  total: number
}

/** 系统任务状态分布：等待执行 / 执行中 / 已完成 / 执行失败 */
export interface DashboardTaskStats {
  pending: number
  running: number
  completed: number
  failed: number
  total: number
}

/** 最近访问项目详情：项目元信息 + 文献/知识数量 + 阅读分布 + 最近阅读论文 */
export interface DashboardProjectDetailItem {
  id: number
  name: string
  status: ProjectStatus
  updatedAt: string
  paperCount: number
  knowledgeCount: number
  readingStats: DashboardReadingStats
  lastReading: DashboardReadingItem | null
}

/** 科研资源分布条目 */
export interface DashboardResourceItem {
  projectId: number
  name: string
  paperCount: number
  knowledgeCount: number
}

/** 近 7 天真实新增趋势，按日期升序对齐 */
export interface DashboardTrendSeries {
  dates: string[]
  projectAdds: number[]
  paperAdds: number[]
  knowledgeAdds: number[]
}

/** 需要用户关注的系统任务 */
export interface DashboardImportantTaskItem {
  id: number
  projectId: number | null
  projectName: string | null
  taskType: string
  businessId: number | null
  status: string
  progress: number | null
  errorMessage: string | null
  createdAt: string
  updatedAt: string
}

/** 最近阅读进度：上次阅读到的位置与完成度依据 */
export interface DashboardReadingItem {
  paperId: number
  projectId: number
  title: string | null
  lastReadPage: number
  pageCount: number
  updatedAt: string
}

/** 最近项目条目，id 与后端 Long 一致为数字 */
export interface DashboardProjectItem {
  id: number
  name: string
  status: ProjectStatus
  updatedAt: string
}

/** 待处理任务条目，id 与后端 Long 一致为数字 */
export interface DashboardTaskItem {
  id: number
  title: string
  status: string
  createdAt: string
}
