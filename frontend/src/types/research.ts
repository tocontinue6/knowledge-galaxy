/** 科研想法状态，与后端 biz_research_idea.status 取值一致 */
export type ResearchIdeaStatus = 'DRAFT' | 'IN_PROGRESS' | 'VALIDATED' | 'ARCHIVED'

/** 科研想法优先级，与后端 biz_research_idea.priority 取值一致 */
export type ResearchPriority = 'LOW' | 'MEDIUM' | 'HIGH'

/** 实验状态，与后端 biz_experiment.status 取值一致 */
export type ResearchExperimentStatus = 'PLANNED' | 'RUNNING' | 'COMPLETED' | 'FAILED'

/** 成果类型，与后端 biz_achievement.achievement_type 取值一致 */
export type ResearchAchievementType = 'PAPER' | 'PATENT' | 'COMPETITION' | 'SOFTWARE'

/** 成果状态，与后端 biz_achievement.status 取值一致 */
export type ResearchAchievementStatus = 'IN_PROGRESS' | 'SUBMITTED' | 'PUBLISHED' | 'ACHIEVED'

/** 可见范围，与后端 visibility 取值一致 */
export type ResearchVisibility = 'PRIVATE' | 'PUBLIC'

/** 科研想法，字段与后端 IdeaResponse 一一对应 */
export interface ResearchIdea {
  id: number
  projectId: number
  title: string
  content: string
  status: ResearchIdeaStatus
  priority: string
  progress: number
  tags: string[]
  linkedKnowledgeIds: number[]
  createdAt: string
  updatedAt: string
}

/** 数据集，字段与后端 DatasetResponse 一一对应 */
export interface ResearchDataset {
  id: number
  projectId: number
  name: string
  source: string | null
  description: string | null
  domain: string | null
  scale: string | null
  dataType: string | null
  taskType: string | null
  metrics: string | null
  downloadUrl: string | null
  usageTerms: string | null
  paperIds: number[]
  visibility: ResearchVisibility
  createdAt: string
  updatedAt: string
}

/** 模型与算法，字段与后端 ModelResponse 一一对应 */
export interface ResearchModel {
  id: number
  projectId: number
  name: string
  category: string | null
  principle: string | null
  architecture: string | null
  pros: string | null
  cons: string | null
  applicableTasks: string | null
  versions: string | null
  experimentResults: string | null
  paperIds: number[]
  codeUrl: string | null
  visibility: ResearchVisibility
  createdAt: string
  updatedAt: string
}

/** 实验记录，字段与后端 ExperimentResponse 一一对应 */
export interface ResearchExperiment {
  id: number
  projectId: number
  name: string
  objective: string | null
  method: string | null
  modelName: string | null
  datasetName: string | null
  params: string | null
  metrics: string | null
  comparisons: string | null
  ablations: string | null
  resultSummary: string | null
  paperId: number | null
  status: ResearchExperimentStatus
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
  updatedAt: string
}

/** 科研成果，字段与后端 AchievementResponse 一一对应 */
export interface ResearchAchievement {
  id: number
  projectId: number
  title: string
  achievementType: ResearchAchievementType
  status: ResearchAchievementStatus
  achievedAt: string | null
  venue: string | null
  authorOrder: string | null
  proofUrl: string | null
  description: string | null
  publicVisible: number
  createdAt: string
  updatedAt: string
}

/** 新建/编辑科研想法请求体 */
export interface ResearchIdeaPayload {
  title: string
  content: string
  status: ResearchIdeaStatus
  priority: ResearchPriority
  progress: number | null
  tags: string[]
  linkedKnowledgeIds: number[]
}

/** 新建/编辑数据集请求体 */
export interface ResearchDatasetPayload {
  name: string
  source: string | null
  description: string | null
  domain: string | null
  scale: string | null
  dataType: string | null
  taskType: string | null
  metrics: string | null
  downloadUrl: string | null
  usageTerms: string | null
  paperIds: number[]
  visibility: ResearchVisibility
}

/** 新建/编辑模型算法请求体 */
export interface ResearchModelPayload {
  name: string
  category: string | null
  principle: string | null
  architecture: string | null
  pros: string | null
  cons: string | null
  applicableTasks: string | null
  versions: string | null
  experimentResults: string | null
  paperIds: number[]
  codeUrl: string | null
  visibility: ResearchVisibility
}

/** 新建/编辑实验记录请求体 */
export interface ResearchExperimentPayload {
  name: string
  objective: string | null
  method: string | null
  modelName: string | null
  datasetName: string | null
  params: string | null
  metrics: string | null
  comparisons: string | null
  ablations: string | null
  resultSummary: string | null
  paperId: number | null
  status: ResearchExperimentStatus
  startedAt: string | null
  finishedAt: string | null
}

/** 新建/编辑科研成果请求体，publicVisible 取 0 或 1 */
export interface ResearchAchievementPayload {
  title: string
  achievementType: ResearchAchievementType
  status: ResearchAchievementStatus
  achievedAt: string | null
  venue: string | null
  authorOrder: string | null
  proofUrl: string | null
  description: string | null
  publicVisible: number
}

/** 科研资产分页查询参数，pageNum 从 1 开始 */
export interface ResearchListQuery {
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 五类科研资源的路径标识，与后端接口路径一致 */
export type ResearchResourceKey = 'ideas' | 'datasets' | 'models' | 'experiments' | 'achievements'

/** 五类科研资源的联合类型，列表与详情共用 */
export type ResearchRecord =
  | ResearchIdea
  | ResearchDataset
  | ResearchModel
  | ResearchExperiment
  | ResearchAchievement
