/**
 * 研究主线流程图布局：标准流程图，从上到下按五阶段组织。
 * 每个阶段为一条横向泳道（左侧阶段标签，右侧节点），阶段内按节点数量动态扩展列数、多行排布，
 * 充分利用横向空间避免整体被拉成细长竖列；节点使用矩形，连接使用箭头：
 * 普通流程连接自上而下，验证关联由实验结果指向核心研究方法。
 */
import type {
  PaperMainlineDetail,
  PaperMainlineEdgeItem,
  PaperMainlineNodeItem,
} from '@/types/paperMainline'
import { PAPER_MAINLINE_STAGES } from './paperMainline'

export interface PaperMainlineLayoutNode {
  node: PaperMainlineNodeItem
  x: number
  y: number
  width: number
  height: number
  rowIndex: number
  stageIndex: number
}

export interface PaperMainlineLayoutEdge {
  edge: PaperMainlineEdgeItem
  path: string
  labelX: number
  labelY: number
  directed: boolean
  kind: 'flow' | 'same-row' | 'verify'
  sourceTitle: string
  targetTitle: string
}

export interface PaperMainlineLayoutBand {
  stage: string
  label: string
  summary: string
  x: number
  y: number
  width: number
  height: number
  empty: boolean
}

export interface PaperMainlineLayout {
  nodes: PaperMainlineLayoutNode[]
  edges: PaperMainlineLayoutEdge[]
  bands: PaperMainlineLayoutBand[]
  width: number
  height: number
}

const NODE_WIDTH = 212
const NODE_HEIGHT = 86
const NODE_GAP_X = 32
const NODE_GAP_Y = 26
const MIN_PER_ROW = 3
const MAX_PER_ROW = 7
const STAGE_LABEL_WIDTH = 118
const BAND_PADDING_TOP = 16
const BAND_PADDING_BOTTOM = 20
const BAND_EMPTY_HEIGHT = 56
const STAGE_GAP = 36
const CANVAS_PADDING = 48

const EMPTY_LAYOUT: PaperMainlineLayout = {
  nodes: [],
  edges: [],
  bands: [],
  width: 0,
  height: 0,
}

export function emptyPaperMainlineLayout(): PaperMainlineLayout {
  return EMPTY_LAYOUT
}

function chunk<T>(items: T[], size: number): T[][] {
  const rows: T[][] = []
  for (let index = 0; index < items.length; index += size) {
    rows.push(items.slice(index, index + size))
  }
  return rows
}

interface LayoutRect {
  left: number
  top: number
  right: number
  bottom: number
}

const LABEL_SEARCH_STEP = 8
const LABEL_SEARCH_RADIUS = 200
const LABEL_OFFSETS: Array<{ dx: number; dy: number; distance: number }> = (() => {
  const list: Array<{ dx: number; dy: number; distance: number }> = []
  for (let dy = -LABEL_SEARCH_RADIUS; dy <= LABEL_SEARCH_RADIUS; dy += LABEL_SEARCH_STEP) {
    for (let dx = -LABEL_SEARCH_RADIUS; dx <= LABEL_SEARCH_RADIUS; dx += LABEL_SEARCH_STEP) {
      list.push({ dx, dy, distance: dx * dx + dy * dy })
    }
  }
  return list.sort((left, right) => left.distance - right.distance)
})()

function edgeLabelText(edge: PaperMainlineEdgeItem): string {
  const label = (edge.label ?? '').trim()
  if (label) {
    return label
  }
  return edge.edgeType === 'VERIFY' ? '验证关联' : ''
}

/** 估算连线小标签在画布世界坐标中的尺寸，用于避让节点卡片 */
function estimateEdgeLabelSize(text: string): { width: number; height: number } {
  let width = 0
  for (const char of text) {
    width += /[\u4e00-\u9fa5]/.test(char) ? 12 : 6.5
  }
  return { width: Math.ceil(width) + 16, height: 20 }
}

function rectsOverlap(left: LayoutRect, right: LayoutRect): boolean {
  return (
    left.left < right.right &&
    left.right > right.left &&
    left.top < right.bottom &&
    left.bottom > right.top
  )
}

/**
 * 连线小标签避让：从连线自然中点开始，按由近到远搜索不与任何节点卡片、
 * 阶段标题及画布边界重叠的空白位置，保证选中连线时标签完整可见且不遮挡节点。
 */
function findFreeEdgeLabelPosition(
  anchorX: number,
  anchorY: number,
  width: number,
  height: number,
  obstacles: LayoutRect[],
  worldWidth: number,
  worldHeight: number,
): { x: number; y: number } {
  const halfWidth = width / 2
  const halfHeight = height / 2
  for (const offset of LABEL_OFFSETS) {
    const centerX = anchorX + offset.dx
    const centerY = anchorY + offset.dy
    const rect: LayoutRect = {
      left: centerX - halfWidth,
      top: centerY - halfHeight,
      right: centerX + halfWidth,
      bottom: centerY + halfHeight,
    }
    if (
      rect.left < 2 ||
      rect.top < 2 ||
      rect.right > worldWidth - 2 ||
      rect.bottom > worldHeight - 2
    ) {
      continue
    }
    if (!obstacles.some((obstacle) => rectsOverlap(rect, obstacle))) {
      return { x: centerX, y: centerY }
    }
  }
  return { x: anchorX, y: anchorY }
}

export function buildPaperMainlineLayout(mainline: PaperMainlineDetail | null): PaperMainlineLayout {
  if (!mainline || mainline.nodes.length === 0) {
    return EMPTY_LAYOUT
  }
  const nodes: PaperMainlineLayoutNode[] = []
  const bands: PaperMainlineLayoutBand[] = []
  const positioned = new Map<number, PaperMainlineLayoutNode>()
  const sortedNodes = [...mainline.nodes].sort((left, right) => {
    const orderDiff = (left.sortOrder ?? 0) - (right.sortOrder ?? 0)
    return orderDiff !== 0 ? orderDiff : left.id - right.id
  })
  // 列数由节点最多的阶段决定：控制在尽量少行（不超过 MAX_PER_ROW 列）的前提下均分列数，
  // 让流程在横向展开，避免固定 3 列时阶段被拉成长竖列。
  const stageNodeCounts = PAPER_MAINLINE_STAGES.map(
    (definition) => sortedNodes.filter((node) => node.stage === definition.stage).length,
  )
  const maxStageNodeCount = Math.max(0, ...stageNodeCounts)
  const stageRows = Math.max(1, Math.ceil(maxStageNodeCount / MAX_PER_ROW))
  const perRow = Math.min(
    MAX_PER_ROW,
    Math.max(MIN_PER_ROW, Math.ceil(maxStageNodeCount / stageRows)),
  )
  const contentWidth = perRow * NODE_WIDTH + (perRow - 1) * NODE_GAP_X
  let cursorY = CANVAS_PADDING
  PAPER_MAINLINE_STAGES.forEach((definition, stageIndex) => {
    const stageNodes = sortedNodes.filter((node) => node.stage === definition.stage)
    const rows = chunk(stageNodes, perRow)
    const contentHeight =
      rows.length === 0
        ? BAND_EMPTY_HEIGHT
        : rows.length * NODE_HEIGHT + (rows.length - 1) * NODE_GAP_Y
    const bandHeight = contentHeight + BAND_PADDING_TOP + BAND_PADDING_BOTTOM
    const bandX = CANVAS_PADDING
    bands.push({
      stage: definition.stage,
      label: definition.label,
      summary: definition.summary,
      x: bandX,
      y: cursorY,
      width: STAGE_LABEL_WIDTH + contentWidth,
      height: bandHeight,
      empty: rows.length === 0,
    })
    rows.forEach((row, rowIndex) => {
      const rowWidth = row.length * NODE_WIDTH + (row.length - 1) * NODE_GAP_X
      const startX = bandX + STAGE_LABEL_WIDTH + (contentWidth - rowWidth) / 2
      const rowTop = cursorY + BAND_PADDING_TOP + rowIndex * (NODE_HEIGHT + NODE_GAP_Y)
      row.forEach((node, columnIndex) => {
        const left = startX + columnIndex * (NODE_WIDTH + NODE_GAP_X)
        const layoutNode: PaperMainlineLayoutNode = {
          node,
          x: left + NODE_WIDTH / 2,
          y: rowTop + NODE_HEIGHT / 2,
          width: NODE_WIDTH,
          height: NODE_HEIGHT,
          rowIndex,
          stageIndex,
        }
        nodes.push(layoutNode)
        positioned.set(node.id, layoutNode)
      })
    })
    cursorY += bandHeight + STAGE_GAP
  })

  const edges: PaperMainlineLayoutEdge[] = []
  for (const edge of mainline.edges) {
    const source = positioned.get(edge.sourceNodeId)
    const target = positioned.get(edge.targetNodeId)
    if (!source || !target) {
      continue
    }
    const isVerify = edge.edgeType === 'VERIFY'
    const sameRow = Math.abs(source.y - target.y) < 1
    let path = ''
    let labelX = (source.x + target.x) / 2
    let labelY = (source.y + target.y) / 2
    if (sameRow && Math.abs(source.x - target.x) > 1) {
      // 同一泳道同一行：左右水平连接
      const growsRight = target.x > source.x
      const startX = growsRight ? source.x + NODE_WIDTH / 2 : source.x - NODE_WIDTH / 2
      const endX = growsRight ? target.x - NODE_WIDTH / 2 : target.x + NODE_WIDTH / 2
      path = `M ${startX} ${source.y} L ${endX} ${target.y}`
      labelX = (startX + endX) / 2
      labelY = source.y - 12
      edges.push({
        edge,
        path,
        labelX,
        labelY,
        directed: true,
        kind: 'same-row',
        sourceTitle: source.node.title,
        targetTitle: target.node.title,
      })
      continue
    }
    if (isVerify || target.y < source.y) {
      // 验证关联：由下方实验结果向上指向方法/模块，右侧弧形绕行
      const startX = source.x
      const startY = source.y - NODE_HEIGHT / 2
      const endX = target.x
      const endY = target.y + NODE_HEIGHT / 2
      const direction = endX >= startX ? 1 : -1
      const bend = direction * Math.min(180, 70 + Math.abs(endX - startX) * 0.22)
      const c1x = startX + bend
      const c1y = startY - 46
      const c2x = endX + bend
      const c2y = endY + 46
      path = `M ${startX} ${startY} C ${c1x} ${c1y}, ${c2x} ${c2y}, ${endX} ${endY}`
      labelX = (startX + endX) / 2 + bend * 0.72
      labelY = (startY + endY) / 2
      edges.push({
        edge,
        path,
        labelX,
        labelY,
        directed: true,
        kind: 'verify',
        sourceTitle: source.node.title,
        targetTitle: target.node.title,
      })
      continue
    }
    // 跨阶段自上而下连接
    const startX = source.x
    const startY = source.y + NODE_HEIGHT / 2
    const endX = target.x
    const endY = target.y - NODE_HEIGHT / 2
    const deltaY = Math.max(endY - startY, 24)
    const c1x = startX
    const c1y = startY + deltaY * 0.45
    const c2x = endX
    const c2y = endY - deltaY * 0.45
    path = `M ${startX} ${startY} C ${c1x} ${c1y}, ${c2x} ${c2y}, ${endX} ${endY}`
    labelX = (startX + endX) / 2
    labelY = (startY + endY) / 2
    edges.push({
      edge,
      path,
      labelX,
      labelY,
      directed: true,
      kind: 'flow',
      sourceTitle: source.node.title,
      targetTitle: target.node.title,
    })
  }

  const worldWidth = CANVAS_PADDING * 2 + STAGE_LABEL_WIDTH + contentWidth
  const worldHeight = cursorY - STAGE_GAP + CANVAS_PADDING

  // 连线小标签统一做避让：不压住节点卡片和阶段标题，保持完整可见
  const LABEL_OBSTACLE_PADDING = 2
  const obstacles: LayoutRect[] = [
    ...nodes.map((node) => ({
      left: node.x - node.width / 2 - LABEL_OBSTACLE_PADDING,
      top: node.y - node.height / 2 - LABEL_OBSTACLE_PADDING,
      right: node.x + node.width / 2 + LABEL_OBSTACLE_PADDING,
      bottom: node.y + node.height / 2 + LABEL_OBSTACLE_PADDING,
    })),
    ...bands.map((band) => ({
      left: band.x - LABEL_OBSTACLE_PADDING,
      top: band.y - LABEL_OBSTACLE_PADDING,
      right: band.x + STAGE_LABEL_WIDTH + LABEL_OBSTACLE_PADDING,
      bottom: band.y + 80 + LABEL_OBSTACLE_PADDING,
    })),
  ]
  for (const layoutEdge of edges) {
    const labelText = edgeLabelText(layoutEdge.edge)
    if (!labelText) {
      continue
    }
    const { width, height } = estimateEdgeLabelSize(labelText)
    const position = findFreeEdgeLabelPosition(
      layoutEdge.labelX,
      layoutEdge.labelY,
      width,
      height,
      obstacles,
      worldWidth,
      worldHeight,
    )
    layoutEdge.labelX = position.x
    layoutEdge.labelY = position.y
  }

  return {
    nodes,
    edges,
    bands,
    width: worldWidth,
    height: worldHeight,
  }
}
