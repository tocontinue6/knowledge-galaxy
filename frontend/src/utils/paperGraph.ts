/**
 * 单篇研究论文知识图谱的固定骨架定义。
 * 以《单篇研究论文知识图谱设计规范 V1.0》§3.2 为准：中心论文固定连接四个一级板块，
 * 板块下的具体知识节点数量与层级由论文内容决定，此处只定义骨架与展示文案。
 */
export type PaperGraphBoardKey = 'background' | 'method' | 'experiment' | 'limitation'

export interface PaperGraphBoardDefinition {
  key: PaperGraphBoardKey
  label: string
  /** 板块职责说明 */
  summary: string
  /** 板块涵盖内容，图谱尚未生成时用于说明该板块组织结构 */
  sections: string[]
}

/**
 * 受控关系定义：层级归属 + 重要语义关联六类（支撑、使用、验证、支持、改进、比较）。
 * 与后端 KnowledgeRelationTypes 保持一致；旧 28 类关系不在前端硬编码，旧记录标签由后端兼容解析返回。
 */
export type PaperGraphRelationCategory = 'HIERARCHY' | 'SEMANTIC'

export interface PaperGraphRelationDefinition {
  code: string
  label: string
  category: PaperGraphRelationCategory
  directed: boolean
  description: string
}

export const PAPER_GRAPH_RELATIONS: readonly PaperGraphRelationDefinition[] = [
  {
    code: 'HIERARCHY',
    label: '层级归属',
    category: 'HIERARCHY',
    directed: true,
    description: '论文包含四个一级板块，板块包含具体知识，知识可继续包含子知识。',
  },
  {
    code: 'SUPPORTS',
    label: '支撑',
    category: 'SEMANTIC',
    directed: true,
    description: '理论或已有技术为方法提供依据。',
  },
  {
    code: 'USES',
    label: '使用',
    category: 'SEMANTIC',
    directed: true,
    description: '方法、模型或模块用于某项实验或流程。',
  },
  {
    code: 'VERIFIES',
    label: '验证',
    category: 'SEMANTIC',
    directed: true,
    description: '实验验证某方法、模型或模块。',
  },
  {
    code: 'SUPPORTS_CONCLUSION',
    label: '支持',
    category: 'SEMANTIC',
    directed: true,
    description: '实验结果支持某项研究发现或结论。',
  },
  {
    code: 'IMPROVES',
    label: '改进',
    category: 'SEMANTIC',
    directed: true,
    description: '作者明确说明改进已有方法。',
  },
  {
    code: 'COMPARES',
    label: '比较',
    category: 'SEMANTIC',
    directed: false,
    description: '论文明确进行比较，通常不强调方向。',
  },
]

export const PAPER_GRAPH_SEMANTIC_RELATIONS: readonly PaperGraphRelationDefinition[] =
  PAPER_GRAPH_RELATIONS.filter((relation) => relation.category === 'SEMANTIC')

export function getPaperGraphRelation(code: string | null | undefined): PaperGraphRelationDefinition | undefined {
  if (!code) {
    return undefined
  }
  const normalized = code.trim().toUpperCase()
  return PAPER_GRAPH_RELATIONS.find((relation) => relation.code === normalized)
}

export const PAPER_GRAPH_BOARDS: readonly PaperGraphBoardDefinition[] = [
  {
    key: 'background',
    label: '研究背景',
    summary: '领域发展现状、现有问题与挑战、研究动机与目标。',
    sections: ['领域发展现状', '现有问题与挑战', '研究动机与目标'],
  },
  {
    key: 'method',
    label: '研究方法',
    summary: '理论基础、已有方法与技术、核心研究方法、创新与改进。',
    sections: ['理论基础', '已有方法与技术', '核心研究方法', '创新与改进'],
  },
  {
    key: 'experiment',
    label: '实验结果',
    summary: '实验设计、实验数据、实验结果与实验发现，以具体实验为主要组织单位。',
    sections: ['实验设计', '实验数据', '实验结果', '实验发现'],
  },
  {
    key: 'limitation',
    label: '不足与局限',
    summary: '区分作者明确指出与 AI 分析的局限、适用范围及尚未验证的问题。',
    sections: ['作者明确指出', 'AI 分析'],
  },
]

/** 后端板块编码到前端展示键的映射 */
export const PAPER_GRAPH_BOARD_CODE_KEYS: Record<string, PaperGraphBoardKey> = {
  BACKGROUND: 'background',
  METHOD: 'method',
  EXPERIMENT: 'experiment',
  LIMITATION: 'limitation',
}

export function getPaperGraphBoardByKey(
  key: PaperGraphBoardKey,
): PaperGraphBoardDefinition | undefined {
  return PAPER_GRAPH_BOARDS.find((board) => board.key === key)
}

export function paperGraphBoardKeyFromCode(code: string | null | undefined): PaperGraphBoardKey | null {
  if (!code) {
    return null
  }
  return PAPER_GRAPH_BOARD_CODE_KEYS[code.trim().toUpperCase()] ?? null
}

export function paperGraphBoardLabelFromCode(code: string | null | undefined): string {
  const key = paperGraphBoardKeyFromCode(code)
  return key ? (getPaperGraphBoardByKey(key)?.label ?? code ?? '') : (code ?? '')
}

/** 后端 PaperGraphSchema 受控知识类型中文名 */
export const PAPER_GRAPH_KNOWLEDGE_TYPE_LABELS: Record<string, string> = {
  PAPER: '当前论文',
  BOARD: '一级板块',
  BACKGROUND: '研究背景',
  PROBLEM: '现有问题',
  MOTIVATION: '研究动机',
  THEORY: '理论基础',
  CONCEPT: '核心概念',
  THEORY_APPLICATION: '理论应用',
  EXISTING_METHOD: '已有方法',
  METHOD: '研究方法',
  MODEL: '模型',
  MODEL_MODULE: '模型模块',
  ALGORITHM: '算法',
  ALGORITHM_STEP: '算法步骤',
  MECHANISM: '关键机制',
  DATA_PROCESSING: '数据处理',
  DATA_OPERATION: '处理操作',
  IMPROVEMENT: '创新与改进',
  EXPERIMENT: '实验记录',
  DATASET: '数据集',
  METRIC: '评价指标',
  FINDING: '实验发现',
  CONCLUSION: '研究结论',
  LIMITATION: '不足与局限',
  FUTURE_DIRECTION: '未来研究方向',
}

export function paperGraphKnowledgeTypeLabel(type: string | null | undefined): string {
  if (!type) {
    return '知识节点'
  }
  const normalized = type.trim().toUpperCase()
  return PAPER_GRAPH_KNOWLEDGE_TYPE_LABELS[normalized] ?? type
}

/** 各板块允许的知识类型（与后端 PaperGraphSchema 保持一致） */
export const PAPER_GRAPH_BOARD_KNOWLEDGE_TYPES: Record<string, readonly string[]> = {
  BACKGROUND: ['BACKGROUND', 'PROBLEM', 'MOTIVATION'],
  METHOD: [
    'THEORY',
    'CONCEPT',
    'THEORY_APPLICATION',
    'EXISTING_METHOD',
    'METHOD',
    'MODEL',
    'MODEL_MODULE',
    'ALGORITHM',
    'ALGORITHM_STEP',
    'MECHANISM',
    'DATA_PROCESSING',
    'DATA_OPERATION',
    'IMPROVEMENT',
  ],
  EXPERIMENT: ['EXPERIMENT', 'DATASET', 'METRIC', 'FINDING', 'CONCLUSION'],
  LIMITATION: ['LIMITATION', 'FUTURE_DIRECTION'],
}

export function paperGraphKnowledgeTypesForBoard(board: string | null | undefined): string[] {
  if (!board) {
    return []
  }
  return [...(PAPER_GRAPH_BOARD_KNOWLEDGE_TYPES[board.trim().toUpperCase()] ?? [])]
}

const PAPER_GRAPH_METHOD_NATURE_REQUIRED_TYPES = new Set([
  'EXISTING_METHOD',
  'METHOD',
  'MODEL',
  'MODEL_MODULE',
  'ALGORITHM',
  'DATA_PROCESSING',
  'IMPROVEMENT',
])

export function paperGraphRequiresMethodNature(type: string | null | undefined): boolean {
  if (!type) {
    return false
  }
  return PAPER_GRAPH_METHOD_NATURE_REQUIRED_TYPES.has(type.trim().toUpperCase())
}

/** 方法性质：原创提出 / 改进已有 / 直接采用 / 参考借鉴 */
export const PAPER_GRAPH_METHOD_NATURE_LABELS: Record<string, string> = {
  ORIGINAL: '原创提出',
  IMPROVED: '改进已有',
  ADOPTED: '直接采用',
  REFERENCED: '参考借鉴',
}

export function paperGraphMethodNatureLabel(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return PAPER_GRAPH_METHOD_NATURE_LABELS[value.trim().toUpperCase()] ?? value
}

export const PAPER_GRAPH_CLAIM_NATURE_LABELS: Record<string, string> = {
  AUTHOR_EXPLICIT: '作者明确陈述',
  AI_ANALYSIS: 'AI 分析',
}

export function paperGraphClaimNatureLabel(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return PAPER_GRAPH_CLAIM_NATURE_LABELS[value.trim().toUpperCase()] ?? value
}

export const PAPER_GRAPH_EVIDENCE_NATURE_LABELS: Record<string, string> = {
  DIRECT: '直接证据',
  INFERRED: '推理证据',
}

export const PAPER_GRAPH_EVIDENCE_SOURCE_LABELS: Record<string, string> = {
  PARAGRAPH: '原文段落',
  FIGURE: '图片 / 结构图',
  TABLE: '表格',
  FORMULA: '公式',
}

export const PAPER_GRAPH_EVIDENCE_LEVEL_LABELS: Record<string, string> = {
  SUPPORTED: '有证据支持',
  TO_VERIFY: '待进一步验证',
}

/** 实验结果的三个层次：客观实验记录、结果解释（实验发现）、作者研究结论 */
export interface PaperGraphExperimentLayerDefinition {
  key: 'record' | 'finding' | 'conclusion'
  label: string
  description: string
}

export const PAPER_GRAPH_EXPERIMENT_LAYERS: Record<string, PaperGraphExperimentLayerDefinition> = {
  EXPERIMENT: {
    key: 'record',
    label: '实验记录',
    description: '客观记录实验目的、实验设置、数据集、评价指标、对比方法与结果数值。',
  },
  FINDING: {
    key: 'finding',
    label: '实验发现',
    description: '对实验结果的解释，例如某方法或模块在哪些指标上表现更好。',
  },
  CONCLUSION: {
    key: 'conclusion',
    label: '研究结论',
    description: '作者希望通过实验支持的研究观点，不等同于单条实验数值或实验发现。',
  },
}

export function paperGraphExperimentLayer(
  type: string | null | undefined,
): PaperGraphExperimentLayerDefinition | null {
  if (!type) {
    return null
  }
  return PAPER_GRAPH_EXPERIMENT_LAYERS[type.trim().toUpperCase()] ?? null
}
