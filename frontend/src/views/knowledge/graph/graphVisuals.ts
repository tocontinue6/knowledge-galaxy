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

/** 七组知识类型配色：同组语义接近的知识共用颜色 */
export const KNOWLEDGE_TYPE_GROUPS: KnowledgeTypeGroup[] = [
  {
    group: '问题与假设',
    types: ['RESEARCH_PROBLEM', 'QUESTION', 'HYPOTHESIS'],
    color: '#3B6EA5',
    tint: 'rgba(59, 110, 165, 0.16)',
  },
  {
    group: '背景与理论',
    types: ['BACKGROUND', 'THEORY', 'CONCEPT', 'FORMULA'],
    color: '#6C5CE7',
    tint: 'rgba(108, 92, 231, 0.14)',
  },
  {
    group: '方法与技术',
    types: ['METHOD'],
    color: '#2F8F5B',
    tint: 'rgba(47, 143, 91, 0.15)',
  },
  {
    group: '数据与实验',
    types: ['DATASET', 'DATA', 'DATA_PROCESSING', 'EXPERIMENT'],
    color: '#C7761E',
    tint: 'rgba(199, 118, 30, 0.16)',
  },
  {
    group: '指标与结论',
    types: ['METRIC', 'FINDING', 'CONTRIBUTION', 'LIMITATION'],
    color: '#B4436C',
    tint: 'rgba(180, 67, 108, 0.14)',
  },
  {
    group: '笔记与其他',
    types: ['NOTE'],
    color: '#6B7280',
    tint: 'rgba(107, 114, 128, 0.14)',
  },
]

const DEFAULT_TYPE_STYLE: KnowledgeTypeStyle = {
  group: '其他',
  color: '#6B7280',
  tint: 'rgba(107, 114, 128, 0.14)',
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
}

/** 八种关系的颜色与方向语义 */
export const RELATION_STYLES: Record<KnowledgeRelationType, RelationStyle> = {
  RELATED_TO: { color: '#5B6B7F', bidirectional: true },
  CONTRASTS: { color: '#C0392B', bidirectional: true },
  PREREQUISITE: { color: '#B7791F', bidirectional: false },
  EXTENDS: { color: '#2F8F5B', bidirectional: false },
  SUPPORTS: { color: '#0E7C86', bidirectional: false },
  CAUSES: { color: '#D9480F', bidirectional: false },
  APPLIES_TO: { color: '#6741D9', bidirectional: false },
  PART_OF: { color: '#3B6EA5', bidirectional: false },
}

/** 关系样式，未知类型用中性灰单向 */
export function relationStyleOf(relationType: string | null | undefined): RelationStyle {
  return (
    (relationType ? RELATION_STYLES[relationType as KnowledgeRelationType] : undefined) ?? {
      color: '#5B6B7F',
      bidirectional: false,
    }
  )
}

/** 层级关系：source 属于 target（target 是上层），或 source 是 target 的前置基础 */
const HIERARCHY_PARENT: Partial<Record<KnowledgeRelationType, 'source' | 'target'>> = {
  PART_OF: 'target',
  PREREQUISITE: 'source',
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
  const degreePart = Math.min(node.degree * 1.6, 9)
  const levelPart = Math.min(level, 3) * 1.6
  const sourcePart = Math.min(node.sourceCount, 5) * 0.8
  return Math.round(12 + degreePart + levelPart + sourcePart)
}
