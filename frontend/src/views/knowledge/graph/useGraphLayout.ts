import { onUnmounted, ref, watch, type Ref } from 'vue'
import type { GraphEdge, GraphNode } from '@/types/graph'

export type LayoutMode = 'force' | 'tree' | 'radial'

export interface GraphPoint {
  x: number
  y: number
}

interface SimNode extends GraphPoint {
  id: number
  vx: number
  vy: number
  pinned: boolean
}

const NODE_PADDING = 72
const FORCE_ITERATIONS = 280
const REPULSION = 5200
const SPRING_LENGTH = 128
const SPRING_STRENGTH = 0.018
const CENTER_GRAVITY = 0.004
const DAMPING = 0.86

/**
 * 图谱布局：力导向、树状、放射三种模式共享同一份节点与边数据。
 * 布局同步计算最终坐标，渲染层用 CSS transition 呈现过渡，避免长时间抖动。
 */
export function useGraphLayout(
  nodes: Ref<GraphNode[]>,
  edges: Ref<GraphEdge[]>,
  layout: Ref<LayoutMode>,
  size: Ref<{ width: number; height: number }>,
) {
  const positions = ref<Record<number, GraphPoint>>({})
  const pinned = new Map<number, boolean>()

  function compute(): void {
    const nodeList = nodes.value
    const width = Math.max(size.value.width, 320)
    const height = Math.max(size.value.height, 260)
    if (nodeList.length === 0) {
      positions.value = {}
      return
    }
    if (layout.value === 'tree') {
      positions.value = treeLayout(nodeList, edges.value, width, height)
      return
    }
    if (layout.value === 'radial') {
      positions.value = radialLayout(nodeList, edges.value, width, height)
      return
    }
    positions.value = forceLayout(nodeList, edges.value, width, height)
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

  function forceLayout(
    nodeList: GraphNode[],
    edgeList: GraphEdge[],
    width: number,
    height: number,
  ): Record<number, GraphPoint> {
    const centerX = width / 2
    const centerY = height / 2
    const radius = Math.min(width, height) * 0.32
    const simNodes: SimNode[] = nodeList.map((node, index) => {
      const angle = (Math.PI * 2 * index) / Math.max(nodeList.length, 1)
      const existing = positions.value[node.id]
      return {
        id: node.id,
        x: existing?.x ?? centerX + Math.cos(angle) * radius,
        y: existing?.y ?? centerY + Math.sin(angle) * radius,
        vx: 0,
        vy: 0,
        pinned: pinned.get(node.id) ?? false,
      }
    })
    const indexById = new Map(simNodes.map((node, index) => [node.id, index]))
    const links = edgeList
      .map((edge) => ({ source: indexById.get(edge.sourceId), target: indexById.get(edge.targetId) }))
      .filter((link): link is { source: number; target: number } =>
        link.source !== undefined && link.target !== undefined)

    for (let iteration = 0; iteration < FORCE_ITERATIONS; iteration += 1) {
      for (let i = 0; i < simNodes.length; i += 1) {
        for (let j = i + 1; j < simNodes.length; j += 1) {
          const a = simNodes[i]
          const b = simNodes[j]
          let dx = b.x - a.x
          let dy = b.y - a.y
          let distanceSquared = dx * dx + dy * dy
          if (distanceSquared < 1) {
            dx = (i % 2 === 0 ? 1 : -1) * (1 + i * 0.01)
            dy = (j % 2 === 0 ? 1 : -1) * (1 + j * 0.01)
            distanceSquared = dx * dx + dy * dy
          }
          const distance = Math.sqrt(distanceSquared)
          const force = REPULSION / distanceSquared
          const fx = (dx / distance) * force
          const fy = (dy / distance) * force
          if (!a.pinned) {
            a.vx -= fx
            a.vy -= fy
          }
          if (!b.pinned) {
            b.vx += fx
            b.vy += fy
          }
        }
      }
      for (const link of links) {
        const a = simNodes[link.source]
        const b = simNodes[link.target]
        const dx = b.x - a.x
        const dy = b.y - a.y
        const distance = Math.max(Math.sqrt(dx * dx + dy * dy), 1)
        const force = (distance - SPRING_LENGTH) * SPRING_STRENGTH
        const fx = (dx / distance) * force
        const fy = (dy / distance) * force
        if (!a.pinned) {
          a.vx += fx
          a.vy += fy
        }
        if (!b.pinned) {
          b.vx -= fx
          b.vy -= fy
        }
      }
      for (const node of simNodes) {
        if (node.pinned) {
          node.vx = 0
          node.vy = 0
          continue
        }
        node.vx += (centerX - node.x) * CENTER_GRAVITY
        node.vy += (centerY - node.y) * CENTER_GRAVITY
        node.vx *= DAMPING
        node.vy *= DAMPING
        node.x += node.vx
        node.y += node.vy
      }
    }
    const result: Record<number, GraphPoint> = {}
    for (const node of simNodes) {
      result[node.id] = {
        x: clamp(node.x, NODE_PADDING * 0.5, width - NODE_PADDING * 0.5),
        y: clamp(node.y, NODE_PADDING * 0.5, height - NODE_PADDING * 0.5),
      }
    }
    return result
  }

  function buildLevels(nodeList: GraphNode[], edgeList: GraphEdge[]): Map<number, number> {
    const adjacency = new Map<number, number[]>()
    nodeList.forEach((node) => adjacency.set(node.id, []))
    edgeList.forEach((edge) => {
      adjacency.get(edge.sourceId)?.push(edge.targetId)
      adjacency.get(edge.targetId)?.push(edge.sourceId)
    })
    const degrees = nodeList.map((node) => ({
      id: node.id,
      degree: adjacency.get(node.id)?.length ?? 0,
    }))
    degrees.sort((a, b) => b.degree - a.degree)
    const levels = new Map<number, number>()
    const queue: Array<{ id: number; level: number }> = []
    if (degrees.length > 0) {
      queue.push({ id: degrees[0].id, level: 0 })
      levels.set(degrees[0].id, 0)
    }
    while (queue.length > 0) {
      const current = queue.shift()
      if (!current) {
        break
      }
      for (const neighbor of adjacency.get(current.id) ?? []) {
        if (!levels.has(neighbor)) {
          levels.set(neighbor, current.level + 1)
          queue.push({ id: neighbor, level: current.level + 1 })
        }
      }
    }
    for (const node of nodeList) {
      if (!levels.has(node.id)) {
        levels.set(node.id, 0)
      }
    }
    return levels
  }

  function clamp(value: number, min: number, max: number): number {
    return Math.min(Math.max(value, min), max)
  }

  function startDrag(id: number): void {
    pinned.set(id, true)
  }

  function dragTo(id: number, x: number, y: number): void {
    const point = positions.value[id]
    if (!point) {
      return
    }
    positions.value = { ...positions.value, [id]: { x, y } }
  }

  function endDrag(): void {
    pinned.clear()
  }

  watch([nodes, edges, layout, size], compute, { deep: true, immediate: true })
  onUnmounted(() => pinned.clear())

  return { positions, reset: compute, startDrag, dragTo, endDrag }
}
