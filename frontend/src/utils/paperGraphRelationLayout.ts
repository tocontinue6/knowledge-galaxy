/**
 * 阶段 7：关系探索视图布局。
 * 以当前选中节点为一度中心，仅展示与中心直接相连的受控语义关联及其一度邻居，避免铺开全图关系。
 * 与层级视图共享节点数据与语义关系，不复制节点、不改动展开状态。
 */
import type {
  PaperGraphDetail,
  PaperGraphNodeItem,
  PaperGraphRelationItem,
} from '@/types/paperGraph'
import { getPaperGraphRelation, paperGraphBoardKeyFromCode } from './paperGraph'
import { getPaperGraphNodeSize, type PaperGraphLayoutNode } from './paperGraphLayout'

export interface PaperGraphRelationEdgeLayout {
  id: string
  relationId: number
  sourceNodeId: number
  targetNodeId: number
  sourceTitle: string
  targetTitle: string
  relationType: string
  label: string
  description: string
  path: string
  labelX: number
  labelY: number
  directed: boolean
}

export interface PaperGraphRelationLayout {
  nodes: PaperGraphLayoutNode[]
  edges: PaperGraphRelationEdgeLayout[]
  width: number
  height: number
  centerId: number | null
  centerX: number
  centerY: number
  relationCount: number
  neighborCount: number
}

const EMPTY_RELATION_LAYOUT: PaperGraphRelationLayout = {
  nodes: [],
  edges: [],
  width: 0,
  height: 0,
  centerId: null,
  centerX: 0,
  centerY: 0,
  relationCount: 0,
  neighborCount: 0,
}

const EDGE_HORIZONTAL_GAP = 142
const NEIGHBOR_VERTICAL_GAP = 28
const BOUND_PADDING = 64

export function emptyPaperGraphRelationLayout(): PaperGraphRelationLayout {
  return EMPTY_RELATION_LAYOUT
}

function createLayoutNode(
  node: PaperGraphNodeItem,
  depth: number,
  x: number,
  y: number,
  side: 'left' | 'right' | 'center',
): PaperGraphLayoutNode {
  const size = getPaperGraphNodeSize(node, depth)
  return {
    node,
    depth,
    x,
    y,
    width: size.width,
    height: size.height,
    side,
    boardKey: paperGraphBoardKeyFromCode(node.board),
    hasChildren: false,
    totalChildren: 0,
    visibleChildren: 0,
    expanded: false,
  }
}

function edgeCurvePath(
  source: PaperGraphLayoutNode,
  target: PaperGraphLayoutNode,
  curveOffset: number,
): string {
  const growsRight = target.x >= source.x
  const startX = growsRight ? source.x + source.width / 2 : source.x - source.width / 2
  const endX = growsRight ? target.x - target.width / 2 : target.x + target.width / 2
  const startY = source.y
  const endY = target.y
  const delta = endX - startX
  const control1X = startX + delta * 0.35
  const control1Y = startY + (endY - startY) * 0.25 + curveOffset
  const control2X = startX + delta * 0.65
  const control2Y = startY + (endY - startY) * 0.75 + curveOffset
  return `M ${startX} ${startY} C ${control1X} ${control1Y}, ${control2X} ${control2Y}, ${endX} ${endY}`
}

export function buildPaperGraphRelationLayout(
  graph: PaperGraphDetail | null,
  centerId: number | null,
): PaperGraphRelationLayout {
  if (!graph || centerId === null) {
    return EMPTY_RELATION_LAYOUT
  }
  const nodeMap = new Map<number, PaperGraphNodeItem>()
  for (const node of graph.nodes) {
    nodeMap.set(node.id, node)
  }
  const centerNode = nodeMap.get(centerId)
  if (!centerNode) {
    return EMPTY_RELATION_LAYOUT
  }

  const neighborMap = new Map<
    number,
    { node: PaperGraphNodeItem; relations: PaperGraphRelationItem[] }
  >()
  const relations: PaperGraphRelationItem[] = []
  for (const relation of graph.relations) {
    if (relation.relationKind !== 'SEMANTIC') {
      continue
    }
    const involvesCenter =
      relation.sourceNodeId === centerId || relation.targetNodeId === centerId
    if (!involvesCenter) {
      continue
    }
    const otherId: number =
      relation.sourceNodeId === centerId ? relation.targetNodeId : relation.sourceNodeId
    if (otherId === centerId) {
      continue
    }
    const other = nodeMap.get(otherId)
    if (!other) {
      continue
    }
    relations.push(relation)
    const existing = neighborMap.get(otherId)
    if (existing) {
      existing.relations.push(relation)
    } else {
      neighborMap.set(otherId, { node: other, relations: [relation] })
    }
  }

  const neighbors = [...neighborMap.values()].sort((left, right) => left.node.id - right.node.id)
  const leftColumn = neighbors.filter((_, index) => index % 2 === 1)
  const rightColumn = neighbors.filter((_, index) => index % 2 === 0)

  const centerSize = getPaperGraphNodeSize(centerNode, 0)
  const rawCenter = createLayoutNode(centerNode, 0, 0, 0, 'center')
  const rawNodes: PaperGraphLayoutNode[] = [rawCenter]
  const rawNeighborNodes = new Map<number, PaperGraphLayoutNode>()

  const placeColumn = (
    column: typeof neighbors,
    side: 'left' | 'right',
  ) => {
    if (column.length === 0) {
      return
    }
    const direction = side === 'left' ? -1 : 1
    const sizes = column.map((item) => getPaperGraphNodeSize(item.node, 1))
    const totalHeight =
      sizes.reduce((sum, size) => sum + size.height, 0) +
      NEIGHBOR_VERTICAL_GAP * Math.max(column.length - 1, 0)
    let cursor = -totalHeight / 2
    column.forEach((entry, index) => {
      const size = sizes[index]
      const y = cursor + size.height / 2
      const x =
        direction * (centerSize.width / 2 + EDGE_HORIZONTAL_GAP + size.width / 2)
      const layoutNode = createLayoutNode(entry.node, 1, x, y, side)
      rawNodes.push(layoutNode)
      rawNeighborNodes.set(entry.node.id, layoutNode)
      cursor += size.height + NEIGHBOR_VERTICAL_GAP
    })
  }
  placeColumn(leftColumn, 'left')
  placeColumn(rightColumn, 'right')

  let minX = Number.POSITIVE_INFINITY
  let maxX = Number.NEGATIVE_INFINITY
  let minY = Number.POSITIVE_INFINITY
  let maxY = Number.NEGATIVE_INFINITY
  for (const item of rawNodes) {
    minX = Math.min(minX, item.x - item.width / 2)
    maxX = Math.max(maxX, item.x + item.width / 2)
    minY = Math.min(minY, item.y - item.height / 2)
    maxY = Math.max(maxY, item.y + item.height / 2)
  }
  const offsetX = BOUND_PADDING - minX
  const offsetY = BOUND_PADDING - minY
  const nodes = rawNodes.map((item) => ({
    ...item,
    x: item.x + offsetX,
    y: item.y + offsetY,
  }))
  const nodeById = new Map(nodes.map((item) => [item.node.id, item]))
  const centerLayout = nodeById.get(centerId)
  const edges: PaperGraphRelationEdgeLayout[] = []

  for (const relation of relations) {
    const neighborId =
      relation.sourceNodeId === centerId ? relation.targetNodeId : relation.sourceNodeId
    const neighborLayout = rawNeighborNodes.get(neighborId)
    const sourceLayout = nodeById.get(relation.sourceNodeId)
    const targetLayout = nodeById.get(relation.targetNodeId)
    if (!neighborLayout || !sourceLayout || !targetLayout) {
      continue
    }
    const neighborEntry = neighborMap.get(neighborId)
    const sameNeighborRelations = neighborEntry?.relations ?? [relation]
    const relationIndex = sameNeighborRelations.findIndex((item) => item.id === relation.id)
    const centeredIndex = relationIndex - (sameNeighborRelations.length - 1) / 2
    const curveOffset = centeredIndex * 18
    const path = edgeCurvePath(sourceLayout, targetLayout, curveOffset)
    const definition = getPaperGraphRelation(relation.relationType)
    const label = relation.label || definition?.label || relation.relationType || '语义关联'
    edges.push({
      id: `relation-edge-${relation.id}`,
      relationId: relation.id,
      sourceNodeId: relation.sourceNodeId,
      targetNodeId: relation.targetNodeId,
      sourceTitle: sourceLayout.node.title,
      targetTitle: targetLayout.node.title,
      relationType: relation.relationType,
      label,
      description: relation.description?.trim() ?? '',
      path,
      labelX: (sourceLayout.x + targetLayout.x) / 2 + (targetLayout.x >= sourceLayout.x ? 16 : -16),
      labelY: (sourceLayout.y + targetLayout.y) / 2 + curveOffset * 0.75,
      directed: definition?.directed !== false,
    })
  }

  return {
    nodes,
    edges,
    width: maxX - minX + BOUND_PADDING * 2,
    height: maxY - minY + BOUND_PADDING * 2,
    centerId,
    centerX: centerLayout?.x ?? BOUND_PADDING,
    centerY: centerLayout?.y ?? BOUND_PADDING,
    relationCount: relations.length,
    neighborCount: neighbors.length,
  }
}
