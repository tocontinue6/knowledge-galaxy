import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { TaskItem, TaskListQuery } from '@/types/task'

/** 分页查询当前用户的任务：status 为空表示全部状态 */
export function fetchTasks(query: TaskListQuery): Promise<PageResult<TaskItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<PageResult<TaskItem>>('/v1/tasks', params)
}

/** 任务详情 */
export function fetchTask(taskId: number): Promise<TaskItem> {
  return http.get<TaskItem>(`/v1/tasks/${taskId}`)
}

/** 重试任务：仅失败且未达重试上限的任务可用 */
export function retryTask(taskId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/tasks/${taskId}/retry`)
}

/** 取消任务：仅等待中或运行中的任务可用 */
export function cancelTask(taskId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/tasks/${taskId}/cancel`)
}
