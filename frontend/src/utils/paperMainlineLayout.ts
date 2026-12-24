/**
 * 研究主线流程图布局：标准流程图，从上到下按五阶段组织。
 * 每个阶段为一条横向泳道（左侧阶段标签，右侧节点），阶段内多行排布，节点使用矩形，
 * 连接使用箭头：普通流程连接自上而下，验证关联由实验结果指向核心研究方法。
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
const PER_ROW = 3
const STAGE_LABEL_WIDTH = 118
const BAND_PADDING_TOP = 16
const BAND_PADDING_BOTTOM = 20
const BAND_EMPTY_HEIGHT = 56
const STAGE_GAP = 36
const CANVAS_PADDING = 48
const CONTENT_WIDTH = PER_ROW * NODE_WIDTH + (PER_ROW - 1) * NODE_GAP_X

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
  let cursorY = CANVAS_PADDING
  PAPER_MAINLINE_STAGES.forEach((definition, stageIndex) => {
    const stageNodes = sortedNodes.filter((node) => node.stage === definition.stage)
    const rows = chunk(stageNodes, PER_ROW)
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
      width: STAGE_LABEL_WIDTH + CONTENT_WIDTH,
      height: bandHeight,
      empty: rows.length === 0,
    })
    rows.forEach((row, rowIndex) => {
      const rowWidth = row.length * NODE_WIDTH + (row.length - 1) * NODE_GAP_X
      const startX = bandX + STAGE_LABEL_WIDTH + (CONTENT_WIDTH - rowWidth) / 2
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

  return {
    nodes,
    edges,
    bands,
    width: CANVAS_PADDING * 2 + STAGE_LABEL_WIDTH + CONTENT_WIDTH,
    height: cursorY - STAGE_GAP + CANVAS_PADDING,
  }
}
