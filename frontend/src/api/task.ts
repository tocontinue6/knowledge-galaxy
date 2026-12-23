import { http } from '@/request/http'
import type { TaskItem } from '@/types/task'

/** 任务详情：供上传解析、图谱生成、文献下载等后台任务轮询进度 */
export function fetchTask(taskId: number): Promise<TaskItem> {
  return http.get<TaskItem>(`/v1/tasks/${taskId}`)
}
