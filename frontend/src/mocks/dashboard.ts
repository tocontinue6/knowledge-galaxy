import type { DashboardSummary, DashboardTaskItem } from '@/types/dashboard'
import { countActiveProjectsMock, listRecentProjectsMock } from './project'

/** 静态演示计数：文献、知识与任务数据由后续切片接入，此处保持与后端字段一致 */
const BASE_PAPER_COUNT = 18
const BASE_KNOWLEDGE_COUNT = 42
const BASE_PENDING_KNOWLEDGE_COUNT = 7
const BASE_RUNNING_TASK_COUNT = 2

/** 初始待处理任务，时间格式与后端 LocalDateTime 序列化一致 */
function createInitialPendingTasks(): DashboardTaskItem[] {
  return [
    {
      id: 9001,
      title: '解析 PDF：Attention Is All You Need',
      status: 'RUNNING',
      createdAt: '2026-12-03T02:15:00',
    },
    {
      id: 9002,
      title: '生成文献摘要：知识图谱综述',
      status: 'PENDING',
      createdAt: '2026-12-03T03:40:00',
    },
  ]
}

let pendingTasks: DashboardTaskItem[] = createInitialPendingTasks()

/** 读取仪表盘概览：项目计数与最近项目取自项目 Mock，保证两处数据一致 */
export function getDashboardSummary(): DashboardSummary {
  return {
    projectCount: countActiveProjectsMock(),
    paperCount: BASE_PAPER_COUNT,
    knowledgeCount: BASE_KNOWLEDGE_COUNT,
    pendingKnowledgeCount: BASE_PENDING_KNOWLEDGE_COUNT,
    runningTaskCount: BASE_RUNNING_TASK_COUNT,
    recentProjects: listRecentProjectsMock(5),
    pendingTasks: pendingTasks.map((task) => ({ ...task })),
    lastReading: null,
  }
}

/** 重置仪表盘 Mock 数据 */
export function resetDashboardMock(): void {
  pendingTasks = createInitialPendingTasks()
}
