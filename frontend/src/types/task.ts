/** 任务状态，与后端 biz_task.status 取值一致 */
export type TaskStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED'

/** 任务实体，字段与后端 TaskResponse 一一对应（id 均为数字） */
export interface TaskItem {
  id: number
  projectId: number | null
  taskType: string
  businessId: number | null
  status: TaskStatus
  /** 图谱草稿等分阶段任务最后完成的阶段，其他任务为 null */
  currentStage?: string | null
  progress: number
  retryCount: number
  maxRetry: number
  errorMessage: string | null
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
}

/** 任务分页查询参数，status 为空表示全部状态 */
export interface TaskListQuery {
  status?: TaskStatus | ''
  pageNum: number
  pageSize: number
}
