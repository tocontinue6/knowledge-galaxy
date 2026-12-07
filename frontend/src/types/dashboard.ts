import type { ProjectStatus } from './project'

/** 仪表盘统计概览，对齐 MVP_PLAN §1.3 的 Dashboard 计数与待办 */
export interface DashboardSummary {
  projectCount: number
  paperCount: number
  knowledgeCount: number
  pendingKnowledgeCount: number
  runningTaskCount: number
  recentProjects: DashboardProjectItem[]
  pendingTasks: DashboardTaskItem[]
}

/** 仪表盘最近项目条目，id 与后端 Long 一致为数字 */
export interface DashboardProjectItem {
  id: number
  name: string
  status: ProjectStatus
  updatedAt: string
}

/** 仪表盘待处理任务条目，id 与后端 Long 一致为数字 */
export interface DashboardTaskItem {
  id: number
  title: string
  status: string
  createdAt: string
}
