/** 记忆类型，与后端 biz_user_memory.memory_type 取值一致 */
export type MemoryType =
  | 'ANSWER_PREFERENCE'
  | 'RESEARCH_PREFERENCE'
  | 'BEHAVIOR_RULE'
  | 'PROJECT_CONTEXT'

/** 作用范围：全局 / 指定项目 / 指定任务类型 */
export type MemoryScope = 'GLOBAL' | 'PROJECT' | 'TASK_TYPE'

/** 记忆状态：已生效 / 已停用（删除为软删除，不再返回） */
export type MemoryStatus = 'ACTIVE' | 'DISABLED'

/** 正式记忆来源：手动 / 候选确认 / 反馈 */
export type MemorySourceType = 'MANUAL' | 'CANDIDATE' | 'FEEDBACK'

/** 候选记忆来源 */
export type MemoryCandidateSourceType = 'CHAT' | 'FEEDBACK' | 'CORRECTION'

/** 候选记忆状态 */
export type MemoryCandidateStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'EXPIRED'

/** 任务类型，与后端任务类型白名单一致 */
export type MemoryTaskType =
  | 'QA'
  | 'SUMMARIZE'
  | 'TRANSLATE'
  | 'SELECTION_ASK'
  | 'COLLECT_LINKS'
  | 'LITERATURE_ANALYSIS'
  | 'COMPARE'
  | 'KNOWLEDGE_WRITE'
  | 'TASK_STATUS'

/** 记忆变更动作 */
export type MemoryFeedbackAction =
  | 'CONFIRM'
  | 'EDIT'
  | 'REJECT'
  | 'DISABLE'
  | 'ENABLE'
  | 'DELETE'
  | 'USE'

/** 个人记忆实体，字段与后端 MemoryResponse 一一对应 */
export interface UserMemory {
  id: number
  memoryType: MemoryType
  scope: MemoryScope
  projectId: number | null
  taskType: string | null
  content: string
  status: MemoryStatus
  sourceType: MemorySourceType
  sourceId: number | null
  priority: number
  useCount: number
  lastUsedAt: string | null
  createdAt: string
  updatedAt: string | null
}

/** 候选记忆实体，字段与后端 MemoryCandidateResponse 一一对应 */
export interface MemoryCandidate {
  id: number
  projectId: number | null
  memoryType: MemoryType
  scope: MemoryScope
  taskType: string | null
  content: string
  evidenceText: string | null
  sourceType: MemoryCandidateSourceType
  sourceId: number | null
  sourceRef: string | null
  confidence: number | null
  status: MemoryCandidateStatus
  expiresAt: string | null
  createdAt: string
}

/** 记忆变更历史，字段与后端 MemoryFeedbackResponse 一一对应 */
export interface MemoryFeedback {
  id: number
  memoryId: number | null
  candidateId: number | null
  action: MemoryFeedbackAction
  beforeContent: string | null
  afterContent: string | null
  note: string | null
  createdAt: string
}

/** 记忆列表查询条件 */
export interface MemoryListQuery {
  memoryType?: MemoryType | ''
  scope?: MemoryScope | ''
  projectId?: number
}

/** 新增记忆请求体 */
export interface MemoryCreatePayload {
  memoryType: MemoryType
  scope: MemoryScope
  projectId?: number | null
  taskType?: MemoryTaskType | null
  content: string
  priority?: number
}

/** 编辑记忆请求体：未传字段保持原值 */
export interface MemoryUpdatePayload {
  memoryType?: MemoryType
  scope?: MemoryScope
  projectId?: number | null
  taskType?: MemoryTaskType | null
  content?: string
  priority?: number
}

/** 确认候选记忆请求体：可先修改内容与作用范围 */
export interface MemoryAcceptPayload {
  memoryType?: MemoryType
  scope?: MemoryScope
  projectId?: number | null
  taskType?: MemoryTaskType | null
  content?: string
  priority?: number
}

/** 项目下拉选项，供记忆作用范围选择 */
export interface MemoryProjectOption {
  id: number
  name: string
}
