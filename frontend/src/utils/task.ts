/** 任务类型中文名，未知类型原样展示，避免后端新增类型时前端显示空白 */
const TASK_TYPE_LABELS: Record<string, string> = {
  PARSE: '解析 PDF',
  SUMMARY: '生成摘要',
  KNOWLEDGE: '提取知识',
  EMBEDDING: '生成向量',
  COMPARE: '文献比较',
}

/** 把后端任务类型码转换为展示文案 */
export function taskTypeLabel(taskType: string): string {
  return TASK_TYPE_LABELS[taskType] ?? taskType
}
