import { onUnmounted, ref, watch, type Ref } from 'vue'
import type { GraphEdge, GraphNode } from '@/types/graph'
import {
  computeNodeLevels,
  estimateTextWidth,
  knowledgeTypeStyle,
  NODE_LABEL_LINE_HEIGHT,
  nodeRadiusOf,
  truncateNodeLabel,
} from './graphVisuals'

export type LayoutMode =
  | 'force'
  | 'semantic'
  | 'tree'
  | 'radial'
  | 'cluster'
  | 'flow'
  | 'group'
  | 'evidence'

/** 流程图方向：纵向自上而下或横向自左向右 */
export type FlowOrientation = 'horizontal' | 'vertical'

export interface FlowLayoutOptions {
  /** 流程方向，默认纵向 */
  orientation?: Ref<FlowOrientation>
  /** 节点所属阶段；未提供时按 PART_OF / PREREQUISITE 层级推算 */
  stageOf?: (node: GraphNode) => number
}

export interface GraphPoint {
  x: number
  y: number
  /** 标签相对节点的摆放方向：默认在下方，空间不足时改到上方 */
  labelPlacement?: 'top' | 'bottom'
}

/** 节点排版尺寸：半径来自层级与连接度，标签宽度来自截断后的文本 */
interface NodeMetric {
  radius: number
  labelWidth: number
  labelText: string
  group: string
  priority: number
}

interface LayoutNode extends GraphPoint, NodeMetric {
  id: number
  /** 用户手动摆放的节点在重排时保持固定，只让其他节点避让 */
  fixed?: boolean
}

interface SimNode extends LayoutNode {
  vx: number
  vy: number
}

interface SimLink {
  source: number
  target: number
}

interface LabelRect {
  x: number
  y: number
  width: number
  height: number
}

interface Simulation {
  nodes: SimNode[]
  links: SimLink[]
  anchors: Map<number, GraphPoint> | null
}

const NODE_PADDING = 88
/** 画布安全边距：左右留出标签宽度，顶部避开定位工具条，底部留出节点标签 */
const SAFE_SIDE = 80
const FORCE_ITERATIONS = 280
const REPULSION = 6800
const SPRING_LENGTH = 140
const SPRING_STRENGTH = 0.02
const CENTER_GRAVITY = 0.0032
const GROUP_GRAVITY = 0.016
const DAMPING = 0.84
const MAX_SPEED = 48
const COLLISION_GAP = 14
const CROSS_GROUP_GAP = 14
const COLLISION_ITERATIONS = 48
const LABEL_GAP = 6
const COMPONENT_PADDING = 56
/** 流程卡片尺寸与间距，与 GraphCanvas 的 card 形态保持一致 */
const FLOW_CARD_WIDTH = 156
const FLOW_CARD_HEIGHT = 54
const FLOW_MAIN_GAP = 72
const FLOW_CROSS_GAP = 64
const GOLDEN_ANGLE = 2.399963229728653

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max)
}

/** 节点间距：在两者半径之外，再按标签宽度动态补充，跨语义分组时留出额外空间 */
function distanceGap(a: NodeMetric, b: NodeMetric, semantic: boolean): number {
  const labelBias = Math.min((a.labelWidth + b.labelWidth) / 2, 150) * 0.06
  const base = COLLISION_GAP + labelBias
  return semantic && a.group !== b.group ? base + CROSS_GROUP_GAP : base
}

function labelRectOf(node: LayoutNode, placement: 'top' | 'bottom'): LabelRect {
  return {
    x: node.x - node.labelWidth / 2,
    y:
      placement === 'top'
        ? node.y - node.radius - LABEL_GAP - NODE_LABEL_LINE_HEIGHT
        : node.y + node.radius + LABEL_GAP,
    width: node.labelWidth,
    height: NODE_LABEL_LINE_HEIGHT,
  }
}

function rectsOverlap(a: LabelRect, b: LabelRect, margin: number): boolean {
  return (
    a.x < b.x + b.width + margin &&
    a.x + a.width + margin > b.x &&
    a.y < b.y + b.height + margin &&
    a.y + a.height + margin > b.y
  )
}

function circleIntersectsRect(
  circle: { x: number; y: number; radius: number },
  rect: LabelRect,
  margin: number,
): boolean {
  const closestX = clamp(circle.x, rect.x, rect.x + rect.width)
  const closestY = clamp(circle.y, rect.y, rect.y + rect.height)
  const dx = circle.x - closestX
  const dy = circle.y - closestY
  const radius = circle.radius + margin
  return dx * dx + dy * dy < radius * radius
}

/** 节点碰撞求解：按节点尺寸与标签长度动态计算最小间距，用户固定的节点只让其他节点避让 */
function resolveCollisions(entries: LayoutNode[], semantic: boolean): void {
  const count = entries.length
  if (count < 2) {
    return
  }
  for (let iteration = 0; iteration < COLLISION_ITERATIONS; iteration += 1) {
    let moved = false
    for (let i = 0; i < count; i += 1) {
      const a = entries[i]
      for (let j = i + 1; j < count; j += 1) {
        const b = entries[j]
        let dx = b.x - a.x
        let dy = b.y - a.y
        let distance = Math.hypot(dx, dy)
        if (distance < 0.001) {
          dx = 1
          dy = 0
          distance = 1
        }
        const nx = dx / distance
        const ny = dy / distance
        const minDistance = a.radius + b.radius + distanceGap(a, b, semantic)
        if (distance < minDistance) {
          const overlap = minDistance - distance
          if (a.fixed && b.fixed) {
            // 两个节点都由用户摆放时保留用户意图，不再强制分开
          } else if (a.fixed) {
            b.x += nx * overlap
            b.y += ny * overlap
          } else if (b.fixed) {
            a.x -= nx * overlap
            a.y -= ny * overlap
          } else {
            const push = overlap / 2
            a.x -= nx * push
            a.y -= ny * push
            b.x += nx * push
            b.y += ny * push
          }
          moved = true
        }
      }
    }
    if (!moved) {
      break
    }
  }
}

/** 布局结果整体居中，四周保留半径与标签占位，避免初始化后贴边或被裁切 */
function centerLayout(entries: LayoutNode[], width: number, height: number): void {
  if (entries.length === 0) {
    return
  }
  let minX = Number.POSITIVE_INFINITY
  let maxX = Number.NEGATIVE_INFINITY
  let minY = Number.POSITIVE_INFINITY
  let maxY = Number.NEGATIVE_INFINITY
  for (const entry of entries) {
    minX = Math.min(minX, entry.x - entry.radius)
    maxX = Math.max(maxX, entry.x + entry.radius)
    minY = Math.min(minY, entry.y - entry.radius - LABEL_GAP - NODE_LABEL_LINE_HEIGHT)
    maxY = Math.max(maxY, entry.y + entry.radius + LABEL_GAP + NODE_LABEL_LINE_HEIGHT)
  }
  const offsetX = width / 2 - (minX + maxX) / 2
  const offsetY = height / 2 - (minY + maxY) / 2
  for (const entry of entries) {
    entry.x += offsetX
    entry.y += offsetY
  }
}

/**
 * 标签碰撞检测：按节点重要度优先保留，先尝试放在节点下方，空间不足时改到上方；
 * 两个位置都会与已保留标签或任意节点圆重叠时隐藏该标签，悬浮和选中时仍可查看。
 */
function resolveLabelPlacement(entries: LayoutNode[]): {
  hidden: number[]
  placements: Record<number, 'top' | 'bottom'>
} {
  const accepted: LabelRect[] = []
  const hidden: number[] = []
  const placements: Record<number, 'top' | 'bottom'> = {}
  const sorted = [...entries].sort((a, b) => b.priority - a.priority || a.id - b.id)
  for (const entry of sorted) {
    const candidates: Array<'top' | 'bottom'> = ['bottom', 'top']
    let placed = false
    for (const placement of candidates) {
      const rect = labelRectOf(entry, placement)
      const overlapsLabel = accepted.some((item) => rectsOverlap(rect, item, 2))
      const overlapsNode = entries.some(
        (other) => other.id !== entry.id && circleIntersectsRect(other, rect, 2),
      )
      if (!overlapsLabel && !overlapsNode) {
        accepted.push(rect)
        placements[entry.id] = placement
        placed = true
        break
      }
    }
    if (!placed) {
      hidden.push(entry.id)
    }
  }
  return { hidden, placements }
}

function buildMetrics(nodeList: GraphNode[], levels: Map<number, number>): Map<number, NodeMetric> {
  const metrics = new Map<number, NodeMetric>()
  for (const node of nodeList) {
    const radius = nodeRadiusOf(node, levels.get(node.id) ?? 0)
    const labelText = truncateNodeLabel(node.title)
    metrics.set(node.id, {
      radius,
      labelText,
      labelWidth: Math.max(estimateTextWidth(labelText) + 8, 26),
      group: knowledgeTypeStyle(node.knowledgeType).group,
      priority: node.degree * 3 + node.sourceCount * 1.5 + radius / 8,
    })
  }
  return metrics
}

function connectedComponents(nodeList: GraphNode[], edgeList: GraphEdge[]): number[][] {
  const indexById = new Map(nodeList.map((node, index) => [node.id, index]))
  const adjacency = nodeList.map(() => [] as number[])
  for (const edge of edgeList) {
    const source = indexById.get(edge.sourceId)
    const target = indexById.get(edge.targetId)
    if (source === undefined || target === undefined || source === target) {
      continue
    }
    adjacency[source].push(target)
    adjacency[target].push(source)
  }
  const visited = new Array<boolean>(nodeList.length).fill(false)
  const components: number[][] = []
  for (let start = 0; start < nodeList.length; start += 1) {
    if (visited[start]) {
      continue
    }
    const component: number[] = []
    const queue: number[] = [start]
    visited[start] = true
    while (queue.length > 0) {
      const current = queue.pop()
      if (current === undefined) {
        break
      }
      component.push(current)
      for (const neighbor of adjacency[current]) {
        if (!visited[neighbor]) {
          visited[neighbor] = true
          queue.push(neighbor)
        }
      }
    }
    components.push(component)
  }
  return components
}

/** 按知识类型分组，在圆周上分配软分组的锚点；分组只做弱引力，不生成固定网格 */
function buildGroupAnchors(
  simNodes: SimNode[],
  centerX: number,
  centerY: number,
  anchorRadius: number,
): Map<number, GraphPoint> {
  const anchors = new Map<number, GraphPoint>()
  const groups = [...new Set(simNodes.map((node) => node.group))].sort()
  const step = (Math.PI * 2) / Math.max(groups.length, 1)
  const groupPoints = new Map<string, GraphPoint>()
  groups.forEach((group, index) => {
    if (groups.length === 1) {
      groupPoints.set(group, { x: centerX, y: centerY })
      return
    }
    const angle = -Math.PI / 2 + step * index
    groupPoints.set(group, {
      x: centerX + Math.cos(angle) * anchorRadius,
      y: centerY + Math.sin(angle) * anchorRadius,
    })
  })
  simNodes.forEach((node) => {
    anchors.set(node.id, groupPoints.get(node.group) ?? { x: centerX, y: centerY })
  })
  return anchors
}

function createSimulation(
  indices: number[],
  nodeList: GraphNode[],
  edgeList: GraphEdge[],
  metrics: Map<number, NodeMetric>,
  centerX: number,
  centerY: number,
  semantic: boolean,
  useExisting: boolean,
  anchorRadius: number,
  existingPositions: Record<number, GraphPoint>,
): Simulation {
  const indexByNodeId = new Map(nodeList.map((node, index) => [node.id, index]))
  const localIndex = new Map(indices.map((globalIndex, local) => [globalIndex, local]))
  const nodes: SimNode[] = indices.map((globalIndex, position) => {
    const node = nodeList[globalIndex]
    const metric = metrics.get(node.id) as NodeMetric
    const existing = useExisting ? existingPositions[node.id] : undefined
    const anchor = { x: centerX, y: centerY }
    const angle = position * GOLDEN_ANGLE
    const spread = 34 + (position % 8) * 20
    return {
      id: node.id,
      x: existing?.x ?? anchor.x + Math.cos(angle) * spread,
      y: existing?.y ?? anchor.y + Math.sin(angle) * spread,
      vx: 0,
      vy: 0,
      ...metric,
    }
  })
  const anchors = semantic ? buildGroupAnchors(nodes, centerX, centerY, anchorRadius) : null
  // 语义分组首次排布时把节点放到所属分组锚点附近，后续仍由力导向自由调整
  if (semantic && anchors) {
    nodes.forEach((node, position) => {
      if (useExisting && existingPositions[node.id]) {
        return
      }
      const anchor = anchors.get(node.id)
      if (!anchor) {
        return
      }
      const angle = position * GOLDEN_ANGLE
      const spread = 30 + (position % 7) * 18
      node.x = anchor.x + Math.cos(angle) * spread
      node.y = anchor.y + Math.sin(angle) * spread
    })
  }
  const links: SimLink[] = []
  for (const edge of edgeList) {
    const sourceGlobal = indexByNodeId.get(edge.sourceId)
    const targetGlobal = indexByNodeId.get(edge.targetId)
    if (sourceGlobal === undefined || targetGlobal === undefined) {
      continue
    }
    const source = localIndex.get(sourceGlobal)
    const target = localIndex.get(targetGlobal)
    if (source === undefined || target === undefined || source === target) {
      continue
    }
    links.push({ source, target })
  }
  return { nodes, links, anchors }
}

function simulate(simulation: Simulation, centerX: number, centerY: number, semantic: boolean): void {
  const { nodes, links, anchors } = simulation
  const count = nodes.length
  if (count === 0) {
    return
  }
  if (count === 1) {
    nodes[0].x = centerX
    nodes[0].y = centerY
    return
  }
  // 大规模图谱减少迭代次数，控制同步布局的计算耗时
  const iterations = Math.min(
    FORCE_ITERATIONS,
    Math.max(110, Math.round(60000 / count)),
  )
  for (let iteration = 0; iteration < iterations; iteration += 1) {
    const decay = 1 - (iteration / iterations) * 0.3
    for (let i = 0; i < count; i += 1) {
      const a = nodes[i]
      for (let j = i + 1; j < count; j += 1) {
        const b = nodes[j]
        let dx = b.x - a.x
        let dy = b.y - a.y
        let distance = Math.hypot(dx, dy)
        if (distance < 0.001) {
          dx = 1
          dy = 0
          distance = 1
        }
        const nx = dx / distance
        const ny = dy / distance
        let force = (REPULSION * decay) / Math.max(distance * distance, 900)
        if (semantic && a.group !== b.group) {
          force *= 1.2
        }
        a.vx -= nx * force
        a.vy -= ny * force
        b.vx += nx * force
        b.vy += ny * force
        // 碰撞约束：不是单纯增大斥力，而是按节点尺寸和标签长度给出最小间距
        const minDistance = a.radius + b.radius + distanceGap(a, b, semantic)
        if (distance < minDistance) {
          const push = (minDistance - distance) / 2
          a.x -= nx * push
          a.y -= ny * push
          b.x += nx * push
          b.y += ny * push
        }
      }
    }
    for (const link of links) {
      const a = nodes[link.source]
      const b = nodes[link.target]
      const dx = b.x - a.x
      const dy = b.y - a.y
      const distance = Math.max(Math.hypot(dx, dy), 0.001)
      const rest = SPRING_LENGTH + (a.radius + b.radius) * 0.9
      const force = (distance - rest) * SPRING_STRENGTH
      const nx = dx / distance
      const ny = dy / distance
      a.vx += nx * force
      a.vy += ny * force
      b.vx -= nx * force
      b.vy -= ny * force
    }
    for (const node of nodes) {
      node.vx += (centerX - node.x) * CENTER_GRAVITY
      node.vy += (centerY - node.y) * CENTER_GRAVITY
      const anchor = anchors?.get(node.id)
      if (anchor) {
        node.vx += (anchor.x - node.x) * GROUP_GRAVITY
        node.vy += (anchor.y - node.y) * GROUP_GRAVITY
      }
      node.vx = clamp(node.vx * DAMPING, -MAX_SPEED, MAX_SPEED)
      node.vy = clamp(node.vy * DAMPING, -MAX_SPEED, MAX_SPEED)
      node.x += node.vx
      node.y += node.vy
    }
  }
}

/**
 * 图谱布局：力导向、语义软分组、树状、放射、主题聚类、流程图、类型聚类与证据网络
 * 共享同一份节点与边数据。布局同步计算最终坐标，渲染层用 CSS transition 呈现过渡。
 */
export function useGraphLayout(
  nodes: Ref<GraphNode[]>,
  edges: Ref<GraphEdge[]>,
  layout: Ref<LayoutMode>,
  size: Ref<{ width: number; height: number }>,
  flowOptions?: FlowLayoutOptions,
) {
  const positions = ref<Record<number, GraphPoint>>({})
  /** 碰撞检测判定需要隐藏的标签，缩放和悬浮时仍可重新显示 */
  const hiddenLabelIds = ref<number[]>([])
  /** 每次布局完成的版本号，画布据此把全部节点自动适配到可视区域 */
  const layoutRevision = ref(0)
  /** 用户手动拖动后的节点位置，普通交互触发的重排不会覆盖 */
  const manualPositions = new Map<number, GraphPoint>()

  function compute(options?: { resetManual?: boolean; useExisting?: boolean }): void {
    const nodeList = nodes.value
    const width = Math.max(size.value.width, 200)
    const height = Math.max(size.value.height, 240)
    if (options?.resetManual) {
      manualPositions.clear()
    }
    if (nodeList.length === 0) {
      positions.value = {}
      hiddenLabelIds.value = []
      layoutRevision.value += 1
      return
    }
    const visibleIds = new Set(nodeList.map((node) => node.id))
    for (const id of [...manualPositions.keys()]) {
      if (!visibleIds.has(id)) {
        manualPositions.delete(id)
      }
    }

    const levels = computeNodeLevels(nodeList, edges.value)
    if (layout.value === 'flow') {
      const flowPoints = flowLayout(nodeList, edges.value, width, height)
      manualPositions.forEach((point, id) => {
        if (flowPoints[id]) {
          flowPoints[id] = { x: point.x, y: point.y }
        }
      })
      positions.value = flowPoints
      hiddenLabelIds.value = []
      layoutRevision.value += 1
      return
    }

    const useExisting = options?.useExisting ?? true
    let points: Record<number, GraphPoint>
    if (layout.value === 'tree') {
      points = treeLayout(nodeList, edges.value, width, height)
    } else if (layout.value === 'radial') {
      points = radialLayout(nodeList, edges.value, width, height)
    } else if (layout.value === 'cluster') {
      points = clusterLayout(nodeList, edges.value, width, height, levels)
    } else if (layout.value === 'group') {
      points = groupLayout(nodeList, width, height)
    } else if (layout.value === 'evidence') {
      points = evidenceLayout(nodeList, edges.value, width, height, levels)
    } else {
      points = forceLayout(
        nodeList,
        edges.value,
        width,
        height,
        levels,
        layout.value === 'semantic',
        useExisting,
      )
    }

    const entries = toLayoutNodes(nodeList, points, levels)
    manualPositions.forEach((point, id) => {
      const entry = entries.find((item) => item.id === id)
      if (entry) {
        entry.x = point.x
        entry.y = point.y
        entry.fixed = true
      }
    })
    resolveCollisions(entries, layout.value === 'semantic')
    if (manualPositions.size === 0) {
      centerLayout(entries, width, height)
    }
    const labelResult = resolveLabelPlacement(entries)
    const result: Record<number, GraphPoint> = {}
    entries.forEach((entry) => {
      result[entry.id] = {
        x: entry.x,
        y: entry.y,
        labelPlacement: labelResult.placements[entry.id] ?? 'bottom',
      }
    })
    hiddenLabelIds.value = labelResult.hidden
    positions.value = result
    layoutRevision.value += 1
  }

  function toLayoutNodes(
    nodeList: GraphNode[],
    points: Record<number, GraphPoint>,
    levels: Map<number, number>,
  ): LayoutNode[] {
    const metrics = buildMetrics(nodeList, levels)
    return nodeList.map((node) => {
      const point = points[node.id] ?? { x: 0, y: 0 }
      const metric = metrics.get(node.id) as NodeMetric
      return { id: node.id, x: point.x, y: point.y, ...metric }
    })
  }

  /**
   * 证据网络布局：结论类节点居中，支持/验证证据在左，反驳/限制证据在右，
   * 其余关联节点置于顶部。节点位置由关系语义决定，不改变任何数据。
   */
  function evidenceLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
    levels: Map<number, number>,
  ): Record<number, GraphPoint> {
    const coreTypes = new Set(['FINDING', 'RESEARCH_CONCLUSION', 'HYPOTHESIS'])
    const coreIds = new Set(
      nodeList.filter((node) => coreTypes.has(node.knowledgeType)).map((node) => node.id),
    )
    if (coreIds.size === 0) {
      return forceLayout(nodeList, edgeList, width, height, levels, false, true)
    }

    const zoneOf = new Map<number, 'left' | 'right' | 'other'>()
    nodeList.forEach((node) => {
      if (!coreIds.has(node.id)) {
        zoneOf.set(node.id, 'other')
      }
    })
    edgeList.forEach((edge) => {
      const sourceCore = coreIds.has(edge.sourceId)
      const targetCore = coreIds.has(edge.targetId)
      if (sourceCore === targetCore) {
        return
      }
      const otherId = sourceCore ? edge.targetId : edge.sourceId
      if (otherId === undefined || coreIds.has(otherId)) {
        return
      }
      const type = edge.relationType
      let zone: 'left' | 'right' | 'other' = 'other'
      if (
        type === 'SUPPORTS' ||
        type === 'VERIFIES' ||
        type === 'DERIVES' ||
        type === 'DERIVED_FROM' ||
        type === 'CAUSES'
      ) {
        zone = 'left'
      } else if (type === 'REFUTES' || type === 'CONTRASTS' || type === 'LIMITS') {
        zone = 'right'
      }
      const current = zoneOf.get(otherId)
      // 同一节点既有支持又有反驳时，优先放在反驳一侧，避免冲突证据被弱化
      if (zone === 'right' || current === undefined || current === 'other') {
        zoneOf.set(otherId, zone)
      }
    })

    const coreList = [...coreIds].sort((a, b) => a - b)
    const leftList: number[] = []
    const rightList: number[] = []
    const otherList: number[] = []
    nodeList.forEach((node) => {
      if (coreIds.has(node.id)) {
        return
      }
      const zone = zoneOf.get(node.id) ?? 'other'
      if (zone === 'left') {
        leftList.push(node.id)
      } else if (zone === 'right') {
        rightList.push(node.id)
      } else {
        otherList.push(node.id)
      }
    })
    leftList.sort((a, b) => a - b)
    rightList.sort((a, b) => a - b)
    otherList.sort((a, b) => a - b)

    const centerX = width / 2
    const sideX = Math.max(Math.min(width * 0.2, centerX - 120), 76)
    const rightX = Math.min(Math.max(width * 0.8, centerX + 120), width - 76)
    const mainTop = 132
    const mainBottom = Math.max(height - 72, mainTop + 80)

    const result: Record<number, GraphPoint> = {}
    const distributeColumn = (ids: number[], x: number): void => {
      if (ids.length === 0) {
        return
      }
      if (ids.length === 1) {
        result[ids[0]] = { x, y: (mainTop + mainBottom) / 2 }
        return
      }
      const gap = Math.min(92, Math.max(62, (mainBottom - mainTop) / (ids.length - 1)))
      const total = gap * (ids.length - 1)
      const start = Math.max(mainTop, (mainTop + mainBottom) / 2 - total / 2)
      ids.forEach((id, index) => {
        result[id] = { x, y: start + index * gap }
      })
    }
    distributeColumn(coreList, centerX)
    distributeColumn(leftList, sideX)
    distributeColumn(rightList, rightX)

    if (otherList.length > 0) {
      const rowY = 46
      const gap = Math.min(120, Math.max(88, (width - 120) / Math.max(otherList.length - 1, 1)))
      const total = gap * (otherList.length - 1)
      const start = Math.max(56, width / 2 - total / 2)
      otherList.forEach((id, index) => {
        result[id] = { x: start + index * gap, y: rowY }
      })
    }

    nodeList.forEach((node) => {
      if (!result[node.id]) {
        result[node.id] = { x: centerX, y: (mainTop + mainBottom) / 2 }
      }
    })
    return result
  }

  /**
   * 按实体类型聚类：每个类型占一个网格单元，类型内节点环状展开。
   * 适用于技术方法图谱，不依赖研究主题锚点。
   */
  function groupLayout(
    nodeList: GraphNode[],
    width: number,
    height: number,
  ): Record<number, GraphPoint> {
    const groups = new Map<string, number[]>()
    nodeList.forEach((node) => {
      const bucket = groups.get(node.knowledgeType) ?? []
      bucket.push(node.id)
      groups.set(node.knowledgeType, bucket)
    })
    const entries = [...groups.entries()].sort(
      (a, b) => b[1].length - a[1].length || a[0].localeCompare(b[0]),
    )
    if (entries.length === 0) {
      return {}
    }
    const columns = Math.ceil(Math.sqrt(entries.length))
    const rows = Math.ceil(entries.length / columns)
    const padding = 64
    const cellWidth = Math.max((width - padding * 2) / columns, 160)
    const cellHeight = Math.max((height - padding * 2) / rows, 140)
    const result: Record<number, GraphPoint> = {}
    entries.forEach(([, ids], index) => {
      const column = index % columns
      const row = Math.floor(index / columns)
      const centerX = padding + cellWidth * (column + 0.5)
      const centerY = padding + cellHeight * (row + 0.5)
      const maxRadius = Math.min(cellWidth, cellHeight) * 0.36
      result[ids[0]] = { x: centerX, y: centerY }
      const ringCount = Math.max(Math.ceil((ids.length - 1) / 8), 1)
      let cursor = 1
      let ring = 1
      while (cursor < ids.length) {
        const count = Math.min(8, ids.length - cursor)
        const radius = Math.min((maxRadius * ring) / ringCount, maxRadius)
        for (let i = 0; i < count; i += 1) {
          const angle = (Math.PI * 2 * i) / count + ring * 0.4
          result[ids[cursor + i]] = {
            x: centerX + Math.cos(angle) * radius,
            y: centerY + Math.sin(angle) * radius,
          }
        }
        cursor += count
        ring += 1
      }
    })
    return result
  }

  /**
   * 流程图布局：按节点阶段分列（纵向为行、横向为列），
   * 阶段内节点等距排布。阶段来自实验步骤类型映射，不从关系推断执行顺序。
   */
  function flowLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
  ): Record<number, GraphPoint> {
    const orientation = flowOptions?.orientation?.value ?? 'vertical'
    const levels = flowOptions?.stageOf ? null : buildLevels(nodeList, edgeList)
    const stageIndexOf = (node: GraphNode): number =>
      flowOptions?.stageOf ? flowOptions.stageOf(node) : levels?.get(node.id) ?? 0

    const grouped = new Map<number, number[]>()
    for (const node of nodeList) {
      const stage = Math.max(stageIndexOf(node), 0)
      const bucket = grouped.get(stage) ?? []
      bucket.push(node.id)
      grouped.set(stage, bucket)
    }
    // 只排列实际存在的阶段，避免缺失步骤在流程中留下大段空档
    const stages = [...grouped.keys()].sort((a, b) => a - b)
    const rankOf = new Map(stages.map((stage, index) => [stage, index]))
    const stageCount = stages.length
    const maxCount = Math.max(...stages.map((stage) => grouped.get(stage)?.length ?? 0), 1)
    const isVertical = orientation === 'vertical'
    const cardMain = isVertical ? FLOW_CARD_HEIGHT : FLOW_CARD_WIDTH
    const cardCross = isVertical ? FLOW_CARD_WIDTH : FLOW_CARD_HEIGHT
    const mainSize = isVertical ? height : width
    const crossSize = isVertical ? width : height
    const mainMargin = isVertical ? 40 : SAFE_SIDE + 16
    const crossMargin = isVertical ? SAFE_SIDE + 16 : 48
    const baseMainGap = cardMain + FLOW_MAIN_GAP
    const baseCrossGap = cardCross + FLOW_CROSS_GAP
    const fitMainGap =
      stageCount > 1 ? (mainSize - mainMargin * 2 - cardMain) / (stageCount - 1) : baseMainGap
    const fitCrossGap =
      maxCount > 1 ? (crossSize - crossMargin * 2 - cardCross) / (maxCount - 1) : baseCrossGap
    // 画布足够时用基础间距；不足时压缩到卡片不重叠的最小间距，再由画布缩放/拖动查看
    const mainGap = Math.min(baseMainGap, Math.max(cardMain + 16, fitMainGap))
    const crossGap = Math.min(baseCrossGap, Math.max(cardCross + 12, fitCrossGap))
    const contentMain = (stageCount - 1) * mainGap + cardMain
    const contentCross = (maxCount - 1) * crossGap + cardCross
    const contentWidth = isVertical ? contentCross : contentMain
    const contentHeight = isVertical ? contentMain : contentCross
    const originX = Math.max((width - contentWidth) / 2, 8)
    const originY = Math.max((height - contentHeight) / 2, 8)

    const result: Record<number, GraphPoint> = {}
    for (const stage of stages) {
      const ids = grouped.get(stage) ?? []
      const rank = rankOf.get(stage) ?? 0
      if (isVertical) {
        const rowWidth = (ids.length - 1) * crossGap + cardCross
        const startX = originX + (contentCross - rowWidth) / 2 + cardCross / 2
        const y = originY + cardMain / 2 + rank * mainGap
        ids.forEach((id, index) => {
          result[id] = { x: startX + index * crossGap, y }
        })
      } else {
        const columnHeight = (ids.length - 1) * crossGap + cardCross
        const startY = originY + (contentCross - columnHeight) / 2 + cardCross / 2
        const x = originX + cardMain / 2 + rank * mainGap
        ids.forEach((id, index) => {
          result[id] = { x, y: startY + index * crossGap }
        })
      }
    }
    return result
  }

  /** 主题聚类：以研究主题/研究问题/研究领域为锚点，按最近邻归属分组并环状排布 */
  function clusterLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
    levels: Map<number, number>,
  ): Record<number, GraphPoint> {
    const anchorTypes = new Set(['RESEARCH_TOPIC', 'RESEARCH_PROBLEM', 'RESEARCH_FIELD'])
    const anchors = nodeList.filter((node) => anchorTypes.has(node.knowledgeType))
    if (anchors.length === 0) {
      return forceLayout(nodeList, edgeList, width, height, levels, false, true)
    }

    const adjacency = new Map<number, number[]>()
    nodeList.forEach((node) => adjacency.set(node.id, []))
    edgeList.forEach((edge) => {
      adjacency.get(edge.sourceId)?.push(edge.targetId)
      adjacency.get(edge.targetId)?.push(edge.sourceId)
    })

    const owner = new Map<number, number>()
    const queue: Array<{ id: number; anchorIndex: number }> = []
    anchors.forEach((anchor, index) => {
      owner.set(anchor.id, index)
      queue.push({ id: anchor.id, anchorIndex: index })
    })
    while (queue.length > 0) {
      const current = queue.shift()
      if (!current) {
        break
      }
      for (const neighbor of adjacency.get(current.id) ?? []) {
        if (owner.has(neighbor)) {
          continue
        }
        owner.set(neighbor, current.anchorIndex)
        queue.push({ id: neighbor, anchorIndex: current.anchorIndex })
      }
    }

    const groups: number[][] = anchors.map((anchor) => [anchor.id])
    const unassigned: number[] = []
    const anchorIds = new Set(anchors.map((anchor) => anchor.id))
    nodeList.forEach((node) => {
      if (anchorIds.has(node.id)) {
        return
      }
      const index = owner.get(node.id)
      if (index === undefined) {
        unassigned.push(node.id)
      } else {
        groups[index].push(node.id)
      }
    })

    const positionsResult: Record<number, GraphPoint> = {}
    const totalGroups = groups.length + (unassigned.length > 0 ? 1 : 0)
    const columns = Math.ceil(Math.sqrt(totalGroups))
    const rows = Math.ceil(totalGroups / columns)
    const padding = 56
    const cellWidth = (width - padding * 2) / columns
    const cellHeight = (height - padding * 2) / rows

    const placeGroup = (ids: number[], centerX: number, centerY: number): void => {
      const [anchorId, ...members] = ids
      positionsResult[anchorId] = { x: centerX, y: centerY }
      const maxRadius = Math.min(cellWidth, cellHeight) * 0.42
      let cursor = 0
      let ring = 1
      while (cursor < members.length) {
        const radius = Math.min(maxRadius * 0.5 * ring, maxRadius)
        const perRing = Math.max(6, Math.floor((Math.PI * 2 * radius) / 84))
        const count = Math.min(perRing, members.length - cursor)
        for (let i = 0; i < count; i += 1) {
          const angle = (Math.PI * 2 * i) / count + ring * 0.42
          positionsResult[members[cursor + i]] = {
            x: centerX + Math.cos(angle) * radius,
            y: centerY + Math.sin(angle) * radius,
          }
        }
        cursor += count
        ring += 1
      }
    }

    groups.forEach((ids, index) => {
      const column = index % columns
      const row = Math.floor(index / columns)
      placeGroup(ids, padding + cellWidth * (column + 0.5), padding + cellHeight * (row + 0.5))
    })

    if (unassigned.length > 0) {
      const index = groups.length
      const column = index % columns
      const row = Math.floor(index / columns)
      const centerX = padding + cellWidth * (column + 0.5)
      const centerY = padding + cellHeight * (row + 0.5)
      const maxRadius = Math.min(cellWidth, cellHeight) * 0.42
      let cursor = 0
      let ring = 1
      while (cursor < unassigned.length) {
        const radius = Math.min(maxRadius * 0.5 * ring, maxRadius)
        const perRing = Math.max(6, Math.floor((Math.PI * 2 * radius) / 84))
        const count = Math.min(perRing, unassigned.length - cursor)
        for (let i = 0; i < count; i += 1) {
          const angle = (Math.PI * 2 * i) / count + ring * 0.42
          positionsResult[unassigned[cursor + i]] = {
            x: centerX + Math.cos(angle) * radius,
            y: centerY + Math.sin(angle) * radius,
          }
        }
        cursor += count
        ring += 1
      }
    }

    nodeList.forEach((node) => {
      if (!positionsResult[node.id]) {
        positionsResult[node.id] = { x: width / 2, y: height / 2 }
      }
    })
    return positionsResult
  }

  function treeLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
  ): Record<number, GraphPoint> {
    const levels = buildLevels(nodeList, edgeList)
    const grouped = new Map<number, number[]>()
    let maxLevel = 0
    for (const node of nodeList) {
      const level = levels.get(node.id) ?? 0
      maxLevel = Math.max(maxLevel, level)
      const bucket = grouped.get(level) ?? []
      bucket.push(node.id)
      grouped.set(level, bucket)
    }
    const usableWidth = width - NODE_PADDING * 2
    const usableHeight = height - NODE_PADDING * 2
    const result: Record<number, GraphPoint> = {}
    for (const [level, ids] of grouped.entries()) {
      const x = NODE_PADDING + (maxLevel === 0 ? usableWidth / 2 : (usableWidth * level) / maxLevel)
      ids.forEach((id, index) => {
        const y = NODE_PADDING + (usableHeight * (index + 1)) / (ids.length + 1)
        result[id] = { x, y }
      })
    }
    return result
  }

  function radialLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
  ): Record<number, GraphPoint> {
    const levels = buildLevels(nodeList, edgeList)
    const centerX = width / 2
    const centerY = height / 2
    const maxRadius = Math.min(width, height) / 2 - NODE_PADDING
    const grouped = new Map<number, number[]>()
    let maxLevel = 1
    for (const node of nodeList) {
      const level = levels.get(node.id) ?? 0
      maxLevel = Math.max(maxLevel, level)
      const bucket = grouped.get(level) ?? []
      bucket.push(node.id)
      grouped.set(level, bucket)
    }
    const result: Record<number, GraphPoint> = {}
    for (const [level, ids] of grouped.entries()) {
      if (level === 0) {
        ids.forEach((id, index) => {
          result[id] = { x: centerX + index * 8, y: centerY + index * 8 }
        })
        continue
      }
      const radius = (maxRadius * level) / maxLevel
      ids.forEach((id, index) => {
        const angle = (Math.PI * 2 * index) / ids.length - Math.PI / 2
        result[id] = {
          x: centerX + Math.cos(angle) * radius,
          y: centerY + Math.sin(angle) * radius,
        }
      })
    }
    return result
  }

  /**
   * 力导向布局：节点斥力 + 关系引力 + 碰撞约束 + 中心约束。
   * 多个互不关联的连通分量先各自布局，再按包围盒整体排布，避免分量被拉散或堆叠。
   */
  function forceLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
    levels: Map<number, number>,
    semantic: boolean,
    useExisting: boolean,
  ): Record<number, GraphPoint> {
    if (nodeList.length === 0) {
      return {}
    }
    const metrics = buildMetrics(nodeList, levels)
    const components = connectedComponents(nodeList, edgeList)
    const anchorRadius = Math.min(width, height) * 0.3
    const result: Record<number, GraphPoint> = {}
    // 语义分组模式把全图放在同一力场中，孤立节点也按语义锚点聚集；
    // 纯力导向模式才对互不关联的连通分量分别布局后整体排布。
    if (!semantic && components.length > 1) {
      const boxes = components.map((component) => {
        const simulation = createSimulation(
          component,
          nodeList,
          edgeList,
          metrics,
          0,
          0,
          semantic,
          false,
          Math.max(70, Math.min(320, Math.sqrt(component.length) * 50)),
          positions.value,
        )
        simulate(simulation, 0, 0, semantic)
        let minX = Number.POSITIVE_INFINITY
        let maxX = Number.NEGATIVE_INFINITY
        let minY = Number.POSITIVE_INFINITY
        let maxY = Number.NEGATIVE_INFINITY
        simulation.nodes.forEach((node) => {
          minX = Math.min(minX, node.x - node.radius)
          maxX = Math.max(maxX, node.x + node.radius)
          minY = Math.min(minY, node.y - node.radius)
          maxY = Math.max(maxY, node.y + node.radius + LABEL_GAP + NODE_LABEL_LINE_HEIGHT)
        })
        return {
          nodes: simulation.nodes,
          minX,
          minY,
          boxWidth: Math.max(maxX - minX, 1),
          boxHeight: Math.max(maxY - minY, 1),
        }
      })
      const targetWidth = Math.max(width - SAFE_SIDE * 1.5, 420)
      const sortedBoxes = [...boxes].sort(
        (a, b) => b.boxWidth * b.boxHeight - a.boxWidth * a.boxHeight,
      )
      let cursorX = 0
      let cursorY = 0
      let rowHeight = 0
      for (const box of sortedBoxes) {
        if (cursorX > 0 && cursorX + box.boxWidth > targetWidth) {
          cursorX = 0
          cursorY += rowHeight + COMPONENT_PADDING
          rowHeight = 0
        }
        const offsetX = cursorX - box.minX
        const offsetY = cursorY - box.minY
        box.nodes.forEach((node) => {
          result[node.id] = { x: node.x + offsetX, y: node.y + offsetY }
        })
        cursorX += box.boxWidth + COMPONENT_PADDING
        rowHeight = Math.max(rowHeight, box.boxHeight)
      }
      return result
    }

    const simulation = createSimulation(
      nodeList.map((_, index) => index),
      nodeList,
      edgeList,
      metrics,
      width / 2,
      height / 2,
      semantic,
      useExisting,
      anchorRadius,
      positions.value,
    )
    simulate(simulation, width / 2, height / 2, semantic)
    simulation.nodes.forEach((node) => {
      result[node.id] = { x: node.x, y: node.y }
    })
    return result
  }

  /** 层级：PART_OF / PREREQUISITE 决定知识层次，其余关系沿无向边扩散 */
  function buildLevels(nodeList: GraphNode[], edgeList: GraphEdge[]): Map<number, number> {
    return computeNodeLevels(nodeList, edgeList)
  }

  function startDrag(_id: number): void {
    // 首次拖动时由 dragTo 记录手动位置，拖动期间不触发自动重排
  }

  function dragTo(id: number, x: number, y: number): void {
    const point = positions.value[id]
    if (!point) {
      return
    }
    manualPositions.set(id, { x, y })
    positions.value = { ...positions.value, [id]: { ...point, x, y } }
  }

  function endDrag(): void {
    if (nodes.value.length === 0) {
      return
    }
    const levels = computeNodeLevels(nodes.value, edges.value)
    const entries = toLayoutNodes(nodes.value, positions.value, levels)
    manualPositions.forEach((point, id) => {
      const entry = entries.find((item) => item.id === id)
      if (entry) {
        entry.x = point.x
        entry.y = point.y
        entry.fixed = true
      }
    })
    const labelResult = resolveLabelPlacement(entries)
    hiddenLabelIds.value = labelResult.hidden
    const next: Record<number, GraphPoint> = { ...positions.value }
    entries.forEach((entry) => {
      const point = next[entry.id]
      if (point) {
        next[entry.id] = {
          ...point,
          labelPlacement: labelResult.placements[entry.id] ?? 'bottom',
        }
      }
    })
    positions.value = next
  }

  /** 重新布局：清除手动位置，重新计算并让画布重新适配可视区域 */
  function relayout(): void {
    compute({ resetManual: true, useExisting: false })
  }

  watch([nodes, edges, size], () => compute(), { deep: true, immediate: true })
  watch(layout, () => compute({ resetManual: true, useExisting: false }))
  watch(
    () => flowOptions?.orientation?.value,
    () => compute(),
  )
  onUnmounted(() => manualPositions.clear())

  return {
    positions,
    hiddenLabelIds,
    layoutRevision,
    reset: relayout,
    relayout,
    startDrag,
    dragTo,
    endDrag,
  }
}
