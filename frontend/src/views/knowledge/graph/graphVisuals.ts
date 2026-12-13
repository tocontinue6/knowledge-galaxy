import type {
  GraphEdge,
  GraphNode,
  KnowledgeRelationType,
} from '@/types/graph'

/**
 * 知识图谱视觉映射：知识类型分组配色、关系颜色与方向、层级与节点半径。
 * 布局、画布与图例共用这里的定义，保证"大小=层级、颜色=知识类型、箭头=方向"一致。
 */

export interface KnowledgeTypeStyle {
  /** 分组名，图例按分组展示 */
  group: string
  /** 主色，用于节点描边与图例色点 */
  color: string
  /** 浅色填充，用于节点内部 */
  tint: string
}

interface KnowledgeTypeGroup extends KnowledgeTypeStyle {
  group: string
  types: string[]
}

/** 七组知识类型配色：同组语义接近的知识共用颜色；低饱和，避免压过正文 */
export const KNOWLEDGE_TYPE_GROUPS: KnowledgeTypeGroup[] = [
  {
    group: '论文与主题',
    types: ['PAPER', 'RESEARCH_TOPIC', 'RESEARCH_FIELD'],
    color: '#6f8fa8',
    tint: 'rgba(111, 143, 168, 0.16)',
  },
  {
    group: '问题与假设',
    types: ['RESEARCH_PROBLEM', 'QUESTION', 'HYPOTHESIS', 'RESEARCH_GOAL'],
    color: '#7d97b3',
    tint: 'rgba(125, 151, 179, 0.18)',
  },
  {
    group: '背景与理论',
    types: ['BACKGROUND', 'THEORY', 'CONCEPT', 'FORMULA'],
    color: '#918dbb',
    tint: 'rgba(145, 141, 187, 0.16)',
  },
  {
    group: '方法与技术',
    types: [
      'METHOD',
      'ALGORITHM',
      'MODEL',
      'NETWORK_STRUCTURE',
      'TECH_MODULE',
      'OPTIMIZATION_STRATEGY',
      'LOSS_FUNCTION',
      'TRAINING_METHOD',
      'FEATURE_EXTRACTION',
    ],
    color: '#7fa894',
    tint: 'rgba(127, 168, 148, 0.18)',
  },
  {
    group: '数据与实验',
    types: [
      'DATASET',
      'DATA',
      'DATA_SOURCE',
      'DATA_COLLECTION',
      'DATA_PROCESSING',
      'DATA_SPLIT',
      'EXPERIMENT',
      'EXPERIMENT_CONFIG',
      'EXPERIMENT_MODEL',
      'EXPERIMENT_RESULT',
    ],
    color: '#c2a37c',
    tint: 'rgba(194, 163, 124, 0.18)',
  },
  {
    group: '指标与结论',
    types: [
      'METRIC',
      'FINDING',
      'RESEARCH_CONCLUSION',
      'CONTRIBUTION',
      'LIMITATION',
      'FUTURE_DIRECTION',
    ],
    color: '#b98a9b',
    tint: 'rgba(185, 138, 155, 0.16)',
  },
  {
    group: '笔记与其他',
    types: ['NOTE'],
    color: '#9aa3a0',
    tint: 'rgba(154, 163, 160, 0.16)',
  },
]

const DEFAULT_TYPE_STYLE: KnowledgeTypeStyle = {
  group: '其他',
  color: '#9aa3a0',
  tint: 'rgba(154, 163, 160, 0.16)',
}

const TYPE_STYLE_MAP = new Map<string, KnowledgeTypeStyle>(
  KNOWLEDGE_TYPE_GROUPS.flatMap((group) =>
    group.types.map(
      (type) => [type, { group: group.group, color: group.color, tint: group.tint }] as [
        string,
        KnowledgeTypeStyle,
      ],
    ),
  ),
)

/** 按知识类型取配色，未知类型回落到中性灰 */
export function knowledgeTypeStyle(knowledgeType: string | null | undefined): KnowledgeTypeStyle {
  return (knowledgeType ? TYPE_STYLE_MAP.get(knowledgeType) : undefined) ?? DEFAULT_TYPE_STYLE
}

export interface RelationStyle {
  color: string
  /** 对称语义（相关/冲突）用双箭头，其余按 source → target 单向 */
  bidirectional: boolean
  /** 线型：用于区分语义，如反驳/冲突用虚线、限制用点线 */
  dash?: string
}

/** 关系类型的颜色与方向语义（低饱和）：对称语义用双箭头，其余按 source → target */
export const RELATION_STYLES: Record<KnowledgeRelationType, RelationStyle> = {
  RELATED_TO: { color: '#8a99ab', bidirectional: true },
  CONTRASTS: { color: '#b98a86', bidirectional: true, dash: '6 4' },
  PREREQUISITE: { color: '#b99a6b', bidirectional: false },
  EXTENDS: { color: '#7fa894', bidirectional: false },
  SUPPORTS: { color: '#7aa39b', bidirectional: false },
  CAUSES: { color: '#bf9377', bidirectional: false },
  APPLIES_TO: { color: '#9a8fb5', bidirectional: false },
  PART_OF: { color: '#8aa0b8', bidirectional: false },
  RESEARCHES: { color: '#7d97b3', bidirectional: false },
  CITES: { color: '#8a99ab', bidirectional: false },
  SOLVES: { color: '#7aa39b', bidirectional: false },
  BASED_ON: { color: '#918dbb', bidirectional: false },
  IMPROVES: { color: '#7fa894', bidirectional: false },
  COMBINES: { color: '#8aa0b8', bidirectional: false },
  REPLACES: { color: '#bf9377', bidirectional: false },
  USES: { color: '#c2a37c', bidirectional: false },
  INPUT_TO: { color: '#b99a6b', bidirectional: false },
  OUTPUTS: { color: '#b99a6b', bidirectional: false },
  PROCESSED_BY: { color: '#c2a37c', bidirectional: false },
  EVALUATES: { color: '#b98a9b', bidirectional: false },
  YIELDS: { color: '#b98a9b', bidirectional: false },
  REFUTES: { color: '#b98a86', bidirectional: false, dash: '6 4' },
  VERIFIES: { color: '#7aa39b', bidirectional: false },
  LIMITS: { color: '#9aa3a0', bidirectional: false, dash: '2 3' },
  DERIVED_FROM: { color: '#8aa0b8', bidirectional: false },
  DERIVES: { color: '#918dbb', bidirectional: false },
  COMPARES: { color: '#8a99ab', bidirectional: true },
  CONTAINS: { color: '#8aa0b8', bidirectional: false },
}

/** 关系样式，未知类型用中性灰单向 */
export function relationStyleOf(relationType: string | null | undefined): RelationStyle {
  return (
    (relationType ? RELATION_STYLES[relationType as KnowledgeRelationType] : undefined) ?? {
      color: '#9aa3a0',
      bidirectional: false,
    }
  )
}

/** 层级关系：source 属于 target（target 是上层），source 是 target 的前置基础，或 source 包含 target */
const HIERARCHY_PARENT: Partial<Record<KnowledgeRelationType, 'source' | 'target'>> = {
  PART_OF: 'target',
  PREREQUISITE: 'source',
  CONTAINS: 'source',
}

/**
 * 计算节点层级（0 起）：沿 PART_OF / PREREQUISITE 的方向分层，
 * 整体与基础知识在上层（层级小），派生与依赖方在下层（层级大）。
 * 没有层级关系的节点沿无向边从已分层节点扩散，保证全部节点都有层级。
 */
export function computeNodeLevels(nodes: GraphNode[], edges: GraphEdge[]): Map<number, number> {
  const levels = new Map<number, number>()
  if (nodes.length === 0) {
    return levels
  }
  const childrenOf = new Map<number, number[]>()
  const hasParent = new Set<number>()
  nodes.forEach((node) => childrenOf.set(node.id, []))
  for (const edge of edges) {
    const parentKey = HIERARCHY_PARENT[edge.relationType]
    if (!parentKey) {
      continue
    }
    const parentId = parentKey === 'target' ? edge.targetId : edge.sourceId
    const childId = parentKey === 'target' ? edge.sourceId : edge.targetId
    if (!childrenOf.has(parentId) || !childrenOf.has(childId) || parentId === childId) {
      continue
    }
    childrenOf.get(parentId)?.push(childId)
    hasParent.add(childId)
  }

  const roots = nodes.filter((node) => !hasParent.has(node.id)).map((node) => node.id)
  const anchorRoots =
    roots.length > 0
      ? roots
      : [[...nodes].sort((a, b) => b.degree - a.degree)[0]?.id ?? nodes[0].id]
  const queue: number[] = []
  anchorRoots.forEach((id) => {
    if (!levels.has(id)) {
      levels.set(id, 0)
      queue.push(id)
    }
  })
  while (queue.length > 0) {
    const id = queue.shift()
    if (id === undefined) {
      break
    }
    for (const child of childrenOf.get(id) ?? []) {
      if (!levels.has(child)) {
        levels.set(child, (levels.get(id) ?? 0) + 1)
        queue.push(child)
      }
    }
  }

  // 未被层级关系覆盖的节点：沿无向边从已分层节点扩散
  if (levels.size < nodes.length) {
    const adjacency = new Map<number, number[]>()
    nodes.forEach((node) => adjacency.set(node.id, []))
    for (const edge of edges) {
      adjacency.get(edge.sourceId)?.push(edge.targetId)
      adjacency.get(edge.targetId)?.push(edge.sourceId)
    }
    const spreadQueue = [...levels.keys()]
    while (spreadQueue.length > 0) {
      const id = spreadQueue.shift()
      if (id === undefined) {
        break
      }
      for (const neighbor of adjacency.get(id) ?? []) {
        if (!levels.has(neighbor)) {
          levels.set(neighbor, (levels.get(id) ?? 0) + 1)
          spreadQueue.push(neighbor)
        }
      }
    }
  }
  for (const node of nodes) {
    if (!levels.has(node.id)) {
      levels.set(node.id, 0)
    }
  }
  return levels
}

/** 节点半径：层级越高、连接越多、来源越多的知识圈越大 */
export function nodeRadiusOf(node: GraphNode, level: number): number {
  const degreePart = Math.min(node.degree * 1.8, 10.8)
  const levelPart = Math.min(level, 3) * 1.8
  const sourcePart = Math.min(node.sourceCount, 5) * 0.9
  return Math.round(16 + degreePart + levelPart + sourcePart)
}

/** 节点标签排版参数：布局的碰撞检测与画布渲染共用同一套宽度估算 */
export const NODE_LABEL_FONT_SIZE = 13
export const NODE_LABEL_MAX_WIDTH = 108
export const NODE_LABEL_LINE_HEIGHT = 18

/** 估算单行标签宽度：中日韩字符按一个字号计，西文与数字按约半个字号计 */
export function estimateTextWidth(
  text: string,
  fontSize = NODE_LABEL_FONT_SIZE,
): number {
  let width = 0
  for (const char of text) {
    const code = char.codePointAt(0) ?? 0
    if (code >= 0x2e80 || char === '…' || char === '—') {
      width += fontSize
    } else if (/[A-Z0-9]/.test(char)) {
      width += fontSize * 0.62
    } else if (/[a-z]/.test(char)) {
      width += fontSize * 0.54
    } else {
      width += fontSize * 0.4
    }
  }
  return width
}

/**
 * 标签截断：以实际估算宽度为准，超过上限时保留前缀并追加省略号。
 * 完整标题由画布中的 <title> 悬浮提示展示，不丢失信息。
 */
export function truncateNodeLabel(
  title: string,
  maxWidth = NODE_LABEL_MAX_WIDTH,
): string {
  if (estimateTextWidth(title) <= maxWidth) {
    return title
  }
  const ellipsis = '…'
  const budget = maxWidth - estimateTextWidth(ellipsis)
  let result = ''
  let width = 0
  for (const char of title) {
    const charWidth = estimateTextWidth(char)
    if (width + charWidth > budget) {
      break
    }
    result += char
    width += charWidth
  }
  return result ? `${result}${ellipsis}` : ellipsis
}
