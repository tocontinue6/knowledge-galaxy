/** 任务类型中文名，未知类型原样展示，避免后端新增类型时前端显示空白 */
const TASK_TYPE_LABELS: Record<string, string> = {
  PARSE: '解析 PDF',
  SUMMARY: '生成摘要',
  KNOWLEDGE: '提取知识',
  PAPER_GRAPH: '生成单篇论文图谱',
  KNOWLEDGE_GRAPH: '生成图谱草稿（旧）',
  EMBEDDING: '生成向量',
  COMPARE: '文献比较',
}

/** 单篇论文图谱解析阶段，与后端 PaperGraphDraftService 一致；旧阶段保留用于历史任务展示 */
const TASK_STAGE_LABELS: Record<string, string> = {
  UNDERSTAND: '全文理解',
  EXTRACT: '四板块提取',
  ASSEMBLE: '层级组装',
  RELATE: '重要关系识别',
  VALIDATE: '证据与结构校验',
  EXTRACTING: '抽取知识',
  DEDUPING: '知识去重',
  RELATING: '生成关系',
  COMPLETED: '已完成',
}

/** 把后端任务类型码转换为展示文案 */
export function taskTypeLabel(taskType: string): string {
  return TASK_TYPE_LABELS[taskType] ?? taskType
}

/** 把任务阶段码转换为展示文案，未分阶段任务返回 — */
export function taskStageLabel(stage: string | null | undefined): string {
  if (!stage) {
    return '—'
  }
  return TASK_STAGE_LABELS[stage] ?? stage
}
