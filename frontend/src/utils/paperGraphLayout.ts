/**
 * 单篇论文知识图谱层级视图布局：
 * 中心论文固定居中，四个一级板块分列左右两侧并各自围绕中心论文垂直居中，
 * 保证左右两侧整体视觉对称；板块下知识按“向外 + 向下”生长，
 * 每个节点与标题占位使用固定包围盒，兄弟子树按包围盒高度依次排布，避免节点与标题重叠。
 * 展开某个分支时仅在该板块附近扩展；同一侧下方板块依次顺延，不产生垂直重叠。
 */
import type { PaperGraphNodeItem } from '@/types/paperGraph'
import {
  PAPER_GRAPH_BOARDS,
  paperGraphBoardKeyFromCode,
  type PaperGraphBoardKey,
} from './paperGraph'

export const PAPER_GRAPH_DEFAULT_CHILD_LIMIT = 2

export interface PaperGraphLayoutNode {
  node: PaperGraphNodeItem
  depth: number
  x: number
  y: number
  width: number
  height: number
  side: 'left' | 'right' | 'center'
  boardKey: PaperGraphBoardKey | null
  hasChildren: boolean
  totalChildren: number
  visibleChildren: number
  expanded: boolean
}

export interface PaperGraphLayoutMore {
  parentId: number
  hiddenCount: number
  depth: number
  x: number
  y: number
  width: number
  height: number
  side: 'left' | 'right'
  boardKey: PaperGraphBoardKey
}

export interface PaperGraphLayoutEdge {
  id: string
  sourceId: number
  targetId: number
  path: string
  boardKey: PaperGraphBoardKey | null
}

export interface PaperGraphLayout {
  nodes: PaperGraphLayoutNode[]
  moreItems: PaperGraphLayoutMore[]
  edges: PaperGraphLayoutEdge[]
  width: number
  height: number
  rootId: number | null
}

interface NodeSize {
  width: number
  height: number
}

interface BoardPlacement {
  node: PaperGraphNodeItem
  key: PaperGraphBoardKey
  side: 'left' | 'right'
  order: number
}

const ROOT_SIZE: NodeSize = { width: 300, height: 124 }
const BOARD_SIZE: NodeSize = { width: 216, height: 92 }
const KNOWLEDGE_SIZES: NodeSize[] = [
  { width: 204, height: 96 },
  { width: 186, height: 92 },
  { width: 174, height: 88 },
]
const MORE_SIZE: NodeSize = { width: 148, height: 32 }

const BOARD_OFFSET_X = 288
const HORIZONTAL_GAP = 36
const PARENT_CHILD_GAP = 22
const SIBLING_GAP = 14
const BLOCK_GAP = 32
const BOUND_PADDING = 64

const EMPTY_LAYOUT: PaperGraphLayout = {
  nodes: [],
  moreItems: [],
  edges: [],
  width: 0,
  height: 0,
  rootId: null,
}

export function emptyPaperGraphLayout(): PaperGraphLayout {
  return EMPTY_LAYOUT
}

function sizeForNode(node: PaperGraphNodeItem, depth: number): NodeSize {
  if (node.knowledgeType === 'PAPER') {
    return ROOT_SIZE
  }
  if (node.knowledgeType === 'BOARD') {
    return BOARD_SIZE
  }
  return knowledgeSizeForDepth(depth)
}

export function getPaperGraphNodeSize(node: PaperGraphNodeItem, depth = 1): NodeSize {
  return sizeForNode(node, depth)
}

function knowledgeSizeForDepth(depth: number): NodeSize {
  const index = Math.min(Math.max(depth - 1, 0), KNOWLEDGE_SIZES.length - 1)
  return KNOWLEDGE_SIZES[index]
}

function compareNodes(left: PaperGraphNodeItem, right: PaperGraphNodeItem): number {
  const orderDiff = (left.sortOrder ?? 0) - (right.sortOrder ?? 0)
  return orderDiff !== 0 ? orderDiff : left.id - right.id
}

function edgePath(
  parent: PaperGraphLayoutNode,
  child: PaperGraphLayoutNode,
): string {
  const growsLeft = child.x < parent.x
  const startX = growsLeft ? parent.x - parent.width / 2 : parent.x + parent.width / 2
  const startY = parent.y
  const endX = growsLeft ? child.x + child.width / 2 : child.x - child.width / 2
  const endY = child.y
  const delta = endX - startX
  return `M ${startX} ${startY} C ${startX + delta * 0.45} ${startY}, ${startX + delta * 0.55} ${endY}, ${endX} ${endY}`
}

export function buildPaperGraphLayout(
  nodes: PaperGraphNodeItem[],
  expandedIds: ReadonlySet<number>,
  childLimits: ReadonlyMap<number, number>,
): PaperGraphLayout {
  if (nodes.length === 0) {
    return emptyPaperGraphLayout()
  }
  const root =
    nodes.find((node) => node.knowledgeType === 'PAPER') ??
    nodes.find((node) => node.parentId === null) ??
    null
  if (!root) {
    return emptyPaperGraphLayout()
  }

  const childrenByParent = new Map<number, PaperGraphNodeItem[]>()
  for (const node of [...nodes].sort(compareNodes)) {
    if (node.parentId !== null && node.parentId !== undefined) {
      const list = childrenByParent.get(node.parentId) ?? []
      list.push(node)
      childrenByParent.set(node.parentId, list)
    }
  }

  function visibleChildInfo(node: PaperGraphNodeItem): {
    visible: PaperGraphNodeItem[]
    hidden: number
  } {
    const all = childrenByParent.get(node.id) ?? []
    if (!expandedIds.has(node.id) || all.length === 0) {
      return { visible: [], hidden: 0 }
    }
    const configured = childLimits.get(node.id) ?? PAPER_GRAPH_DEFAULT_CHILD_LIMIT
    const limit = Math.max(configured, 1)
    const visible = all.slice(0, limit)
    return { visible, hidden: Math.max(0, all.length - visible.length) }
  }

  const heightCache = new Map<number, number>()
  function measureHeight(node: PaperGraphNodeItem, depth: number): number {
    const cached = heightCache.get(node.id)
    if (cached !== undefined) {
      return cached
    }
    const size = sizeForNode(node, depth)
    const { visible, hidden } = visibleChildInfo(node)
    let height = size.height
    if (visible.length > 0 || hidden > 0) {
      let cursor = size.height + PARENT_CHILD_GAP
      for (const child of visible) {
        cursor += measureHeight(child, depth + 1) + SIBLING_GAP
      }
      if (hidden > 0) {
        cursor += MORE_SIZE.height + SIBLING_GAP
      }
      height = cursor - SIBLING_GAP
    }
    heightCache.set(node.id, height)
    return height
  }

  const rawNodes: PaperGraphLayoutNode[] = []
  const rawMoreItems: PaperGraphLayoutMore[] = []

  function buildNodeEntry(
    node: PaperGraphNodeItem,
    depth: number,
    x: number,
    y: number,
    side: 'left' | 'right',
    boardKey: PaperGraphBoardKey,
  ): PaperGraphLayoutNode {
    const size = sizeForNode(node, depth)
    const allChildren = childrenByParent.get(node.id) ?? []
    const { visible } = visibleChildInfo(node)
    return {
      node,
      depth,
      x,
      y,
      width: size.width,
      height: size.height,
      side,
      boardKey,
      hasChildren: allChildren.length > 0,
      totalChildren: allChildren.length,
      visibleChildren: visible.length,
      expanded: expandedIds.has(node.id),
    }
  }

  function placeNode(
    node: PaperGraphNodeItem,
    depth: number,
    x: number,
    yTop: number,
    side: 'left' | 'right',
    boardKey: PaperGraphBoardKey,
  ): void {
    const size = sizeForNode(node, depth)
    rawNodes.push(buildNodeEntry(node, depth, x, yTop + size.height / 2, side, boardKey))
    const { visible, hidden } = visibleChildInfo(node)
    const direction = side === 'left' ? -1 : 1
    let cursor = yTop + size.height + PARENT_CHILD_GAP
    for (const child of visible) {
      const childSize = sizeForNode(child, depth + 1)
      const childX = x + direction * (size.width / 2 + childSize.width / 2 + HORIZONTAL_GAP)
      placeNode(child, depth + 1, childX, cursor, side, boardKey)
      cursor += measureHeight(child, depth + 1) + SIBLING_GAP
    }
    if (hidden > 0) {
      const childColumn = knowledgeSizeForDepth(depth + 1)
      const moreX = x + direction * (size.width / 2 + childColumn.width / 2 + HORIZONTAL_GAP)
      rawMoreItems.push({
        parentId: node.id,
        hiddenCount: hidden,
        depth: depth + 1,
        x: moreX,
        y: cursor + MORE_SIZE.height / 2,
        width: MORE_SIZE.width,
        height: MORE_SIZE.height,
        side,
        boardKey,
      })
    }
  }

  function boardColumnHeight(board: PaperGraphNodeItem): number {
    const { visible, hidden } = visibleChildInfo(board)
    let height = 0
    for (const child of visible) {
      height += measureHeight(child, 1) + SIBLING_GAP
    }
    if (hidden > 0) {
      height += MORE_SIZE.height + SIBLING_GAP
    }
    return Math.max(0, height - SIBLING_GAP)
  }

  const rootSize = ROOT_SIZE
  rawNodes.push({
    node: root,
    depth: 0,
    x: 0,
    y: 0,
    width: rootSize.width,
    height: rootSize.height,
    side: 'center',
    boardKey: null,
    hasChildren: true,
    totalChildren: PAPER_GRAPH_BOARDS.length,
    visibleChildren: PAPER_GRAPH_BOARDS.length,
    expanded: true,
  })

  const boardOrder = new Map<PaperGraphBoardKey, number>(
    PAPER_GRAPH_BOARDS.map((board, index) => [board.key, index]),
  )
  const boardPlacements: BoardPlacement[] = []
  for (const node of nodes) {
    if (node.knowledgeType !== 'BOARD') {
      continue
    }
    const key = paperGraphBoardKeyFromCode(node.board)
    if (!key) {
      continue
    }
    const order = boardOrder.get(key) ?? 0
    const leftSide = key === 'background' || key === 'method'
    boardPlacements.push({
      node,
      key,
      side: leftSide ? 'left' : 'right',
      order,
    })
  }

  for (const side of ['left', 'right'] as const) {
    const sideBoards = boardPlacements
      .filter((board) => board.side === side)
      .sort((left, right) => left.order - right.order)
    const blocks = sideBoards.map((board) => ({
      board,
      blockHeight: Math.max(BOARD_SIZE.height, boardColumnHeight(board.node)),
    }))
    // 同一侧板块整体围绕中心论文（y = 0）垂直居中，左右两侧高度不同也保持上下对称
    const totalHeight =
      blocks.reduce((sum, block) => sum + block.blockHeight, 0) +
      BLOCK_GAP * Math.max(blocks.length - 1, 0)
    let blockTop = -totalHeight / 2
    const direction = side === 'left' ? -1 : 1
    for (const { board, blockHeight } of blocks) {
      const columnHeight = boardColumnHeight(board.node)
      const boardX = side === 'left' ? -BOARD_OFFSET_X : BOARD_OFFSET_X
      const centerY = blockTop + blockHeight / 2
      rawNodes.push(buildNodeEntry(board.node, 0, boardX, centerY, side, board.key))
      const { visible, hidden } = visibleChildInfo(board.node)
      let cursor = centerY - columnHeight / 2
      for (const child of visible) {
        const childSize = sizeForNode(child, 1)
        const childX = boardX + direction * (BOARD_SIZE.width / 2 + childSize.width / 2 + HORIZONTAL_GAP)
        placeNode(child, 1, childX, cursor, side, board.key)
        cursor += measureHeight(child, 1) + SIBLING_GAP
      }
      if (hidden > 0) {
        const childColumn = knowledgeSizeForDepth(1)
        const moreX = boardX + direction * (BOARD_SIZE.width / 2 + childColumn.width / 2 + HORIZONTAL_GAP)
        rawMoreItems.push({
          parentId: board.node.id,
          hiddenCount: hidden,
          depth: 1,
          x: moreX,
          y: cursor + MORE_SIZE.height / 2,
          width: MORE_SIZE.width,
          height: MORE_SIZE.height,
          side,
          boardKey: board.key,
        })
      }
      blockTop += blockHeight + BLOCK_GAP
    }
  }

  let minX = Number.POSITIVE_INFINITY
  let minY = Number.POSITIVE_INFINITY
  let maxX = Number.NEGATIVE_INFINITY
  let maxY = Number.NEGATIVE_INFINITY
  for (const node of rawNodes) {
    minX = Math.min(minX, node.x - node.width / 2)
    maxX = Math.max(maxX, node.x + node.width / 2)
    minY = Math.min(minY, node.y - node.height / 2)
    maxY = Math.max(maxY, node.y + node.height / 2)
  }
  for (const item of rawMoreItems) {
    minX = Math.min(minX, item.x - item.width / 2)
    maxX = Math.max(maxX, item.x + item.width / 2)
    minY = Math.min(minY, item.y - item.height / 2)
    maxY = Math.max(maxY, item.y + item.height / 2)
  }
  if (!Number.isFinite(minX)) {
    return emptyPaperGraphLayout()
  }
  const offsetX = BOUND_PADDING - minX
  const offsetY = BOUND_PADDING - minY
  const layoutNodes = rawNodes.map((node) => ({
    ...node,
    x: node.x + offsetX,
    y: node.y + offsetY,
  }))
  const layoutMore = rawMoreItems.map((item) => ({
    ...item,
    x: item.x + offsetX,
    y: item.y + offsetY,
  }))
  const positionedById = new Map<number, PaperGraphLayoutNode>()
  for (const item of layoutNodes) {
    positionedById.set(item.node.id, item)
  }
  const edges: PaperGraphLayoutEdge[] = []
  for (const item of layoutNodes) {
    if (item.node.id === root.id || item.node.parentId === null || item.node.parentId === undefined) {
      continue
    }
    const parent = positionedById.get(item.node.parentId)
    if (!parent) {
      continue
    }
    edges.push({
      id: `edge-${parent.node.id}-${item.node.id}`,
      sourceId: parent.node.id,
      targetId: item.node.id,
      path: edgePath(parent, item),
      boardKey: item.boardKey ?? parent.boardKey,
    })
  }

  return {
    nodes: layoutNodes,
    moreItems: layoutMore,
    edges,
    width: maxX - minX + BOUND_PADDING * 2,
    height: maxY - minY + BOUND_PADDING * 2,
    rootId: root.id,
  }
}
