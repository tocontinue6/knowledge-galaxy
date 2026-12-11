<script setup lang="ts">
import { computed, ref } from 'vue'
import type { GraphEdge, GraphNode } from '@/types/graph'
import type { GraphPoint } from './useGraphLayout'
import {
  computeNodeLevels,
  knowledgeTypeStyle,
  nodeRadiusOf,
  relationStyleOf,
} from './graphVisuals'

const props = defineProps<{
  nodes: GraphNode[]
  edges: GraphEdge[]
  positions: Record<number, GraphPoint>
  width: number
  height: number
  selectedNodeId: number | null
  selectedEdgeId: number | null
  /** 聚焦的节点集合（当前节点 + 直接关联节点，展开时包含二跳） */
  focusNodeIds?: number[]
  /** 聚焦的连线集合（两端都在聚焦集合内） */
  focusEdgeIds?: number[]
}>()

const emit = defineEmits<{
  (event: 'select-node', id: number): void
  (event: 'select-edge', id: number): void
  (event: 'background-click'): void
  (event: 'drag-node', id: number, x: number, y: number): void
  (event: 'drag-start', id: number): void
  (event: 'drag-end'): void
}>()

const svgRef = ref<SVGSVGElement | null>(null)
const transform = ref({ x: 0, y: 0, k: 1 })

interface DragState {
  id: number
  startClientX: number
  startClientY: number
  originX: number
  originY: number
}

interface PanState {
  startClientX: number
  startClientY: number
  originX: number
  originY: number
}

const dragState = ref<DragState | null>(null)
const panState = ref<PanState | null>(null)

const renderedEdges = computed(() =>
  props.edges
    .map((edge) => {
      const source = props.positions[edge.sourceId]
      const target = props.positions[edge.targetId]
      if (!source || !target) {
        return null
      }
      return {
        edge,
        source,
        target,
        labelX: (source.x + target.x) / 2,
        labelY: (source.y + target.y) / 2,
      }
    })
    .filter((item): item is NonNullable<typeof item> => item !== null),
)

/** 节点层级：PART_OF 与 PREREQUISITE 决定知识的上层/下层关系 */
const levels = computed(() => computeNodeLevels(props.nodes, props.edges))

const focusNodeSet = computed(() => new Set(props.focusNodeIds ?? []))
const focusEdgeSet = computed(() => new Set(props.focusEdgeIds ?? []))
const hasFocus = computed(() => focusNodeSet.value.size > 0 || focusEdgeSet.value.size > 0)

/** 半径 = 基础值 + 层级 + 连接度，层级越高、连接越多圈越大 */
const nodeRadius = (node: GraphNode): number => nodeRadiusOf(node, levels.value.get(node.id) ?? 0)

/** 节点配色按知识类型分组，通过 CSS 变量下发给描边与填充 */
const nodeStyle = (node: GraphNode): Record<string, string> => {
  const style = knowledgeTypeStyle(node.knowledgeType)
  return { '--node-color': style.color, '--node-tint': style.tint }
}

const nodeClass = (node: GraphNode): Record<string, boolean> => ({
  'is-pending': node.reviewStatus !== 'APPROVED',
  'is-selected': props.selectedNodeId === node.id,
  'is-neighbor': hasFocus.value && focusNodeSet.value.has(node.id)
    && props.selectedNodeId !== node.id,
  'is-dimmed': hasFocus.value && !focusNodeSet.value.has(node.id),
})

/** 边颜色按关系类型区分，对称关系（相关/冲突）用双箭头 */
const edgeStyle = (edge: GraphEdge): Record<string, string> => ({
  '--edge-color': relationStyleOf(edge.relationType).color,
})

const isBidirectional = (edge: GraphEdge): boolean =>
  relationStyleOf(edge.relationType).bidirectional

const edgeClass = (edge: GraphEdge): Record<string, boolean> => ({
  'is-pending': edge.reviewStatus !== 'APPROVED',
  'is-selected': props.selectedEdgeId === edge.id,
  'is-related': hasFocus.value && focusEdgeSet.value.has(edge.id) && props.selectedEdgeId !== edge.id,
  'is-dimmed': hasFocus.value && !focusEdgeSet.value.has(edge.id),
  'is-hierarchy': edge.relationType === 'PART_OF' || edge.relationType === 'PREREQUISITE',
})

function shortTitle(title: string): string {
  return title.length > 14 ? `${title.slice(0, 14)}…` : title
}

function handleNodePointerDown(event: PointerEvent, node: GraphNode): void {
  event.stopPropagation()
  emit('select-node', node.id)
  const point = props.positions[node.id]
  if (!point) {
    return
  }
  dragState.value = {
    id: node.id,
    startClientX: event.clientX,
    startClientY: event.clientY,
    originX: point.x,
    originY: point.y,
  }
  emit('drag-start', node.id)
  ;(event.currentTarget as Element).setPointerCapture?.(event.pointerId)
}

function handleNodePointerMove(event: PointerEvent): void {
  const state = dragState.value
  if (!state) {
    return
  }
  const deltaX = (event.clientX - state.startClientX) / transform.value.k
  const deltaY = (event.clientY - state.startClientY) / transform.value.k
  emit('drag-node', state.id, state.originX + deltaX, state.originY + deltaY)
}

function handleNodePointerUp(): void {
  if (!dragState.value) {
    return
  }
  dragState.value = null
  emit('drag-end')
}

function handleEdgeClick(event: MouseEvent, edge: GraphEdge): void {
  event.stopPropagation()
  emit('select-edge', edge.id)
}

function handleBackgroundPointerDown(event: PointerEvent): void {
  if (event.button !== 0) {
    return
  }
  emit('background-click')
  panState.value = {
    startClientX: event.clientX,
    startClientY: event.clientY,
    originX: transform.value.x,
    originY: transform.value.y,
  }
  ;(event.currentTarget as Element).setPointerCapture?.(event.pointerId)
}

function handleBackgroundPointerMove(event: PointerEvent): void {
  const state = panState.value
  if (!state) {
    return
  }
  transform.value = {
    ...transform.value,
    x: state.originX + (event.clientX - state.startClientX),
    y: state.originY + (event.clientY - state.startClientY),
  }
}

function handleBackgroundPointerUp(): void {
  panState.value = null
}

function handleWheel(event: WheelEvent): void {
  event.preventDefault()
  const svg = svgRef.value
  if (!svg) {
    return
  }
  const rect = svg.getBoundingClientRect()
  const pointerX = event.clientX - rect.left
  const pointerY = event.clientY - rect.top
  const current = transform.value
  const nextK = Math.min(Math.max(current.k * (event.deltaY < 0 ? 1.1 : 0.9), 0.35), 2.6)
  const ratio = nextK / current.k
  transform.value = {
    k: nextK,
    x: pointerX - (pointerX - current.x) * ratio,
    y: pointerY - (pointerY - current.y) * ratio,
  }
}

function zoomBy(factor: number): void {
  const current = transform.value
  const centerX = props.width / 2
  const centerY = props.height / 2
  const nextK = Math.min(Math.max(current.k * factor, 0.35), 2.6)
  const ratio = nextK / current.k
  transform.value = {
    k: nextK,
    x: centerX - (centerX - current.x) * ratio,
    y: centerY - (centerY - current.y) * ratio,
  }
}

function resetView(): void {
  transform.value = { x: 0, y: 0, k: 1 }
}

function getSvgElement(): SVGSVGElement | null {
  return svgRef.value
}

defineExpose({ zoomBy, resetView, getSvgElement })
</script>

<template>
  <div class="graph-canvas">
    <svg
      ref="svgRef"
      class="graph-svg"
      :viewBox="`0 0 ${width} ${height}`"
      :width="width"
      :height="height"
      role="img"
      aria-label="知识关系网络图"
      @pointerdown="handleBackgroundPointerDown"
      @pointermove="handleBackgroundPointerMove"
      @pointerup="handleBackgroundPointerUp"
      @pointerleave="handleBackgroundPointerUp"
      @wheel="handleWheel"
    >
      <defs>
        <marker
          id="graph-arrow"
          viewBox="0 0 10 10"
          refX="9"
          refY="5"
          markerWidth="6"
          markerHeight="6"
          orient="auto-start-reverse"
        >
          <path d="M 0 0 L 10 5 L 0 10 z" fill="currentColor" />
        </marker>
      </defs>
      <g :transform="`translate(${transform.x} ${transform.y}) scale(${transform.k})`">
        <g class="edges">
          <g
            v-for="item in renderedEdges"
            :key="item.edge.id"
            class="edge"
            :class="edgeClass(item.edge)"
            :style="edgeStyle(item.edge)"
            @click="handleEdgeClick($event, item.edge)"
          >
            <line
              :x1="item.source.x"
              :y1="item.source.y"
              :x2="item.target.x"
              :y2="item.target.y"
              :marker-start="isBidirectional(item.edge) ? 'url(#graph-arrow)' : undefined"
              marker-end="url(#graph-arrow)"
            />
            <text
              v-if="selectedEdgeId === item.edge.id && item.edge.label"
              :x="item.labelX"
              :y="item.labelY - 6"
              class="edge-label"
            >
              {{ item.edge.label }}
            </text>
          </g>
        </g>
        <g class="nodes">
          <g
            v-for="node in nodes"
            :key="node.id"
            class="node"
            :class="nodeClass(node)"
            :style="nodeStyle(node)"
            :transform="`translate(${positions[node.id]?.x ?? 0} ${positions[node.id]?.y ?? 0})`"
            @pointerdown="handleNodePointerDown($event, node)"
            @pointermove="handleNodePointerMove"
            @pointerup="handleNodePointerUp"
            @pointercancel="handleNodePointerUp"
            @click.stop="emit('select-node', node.id)"
          >
            <circle :r="nodeRadius(node)" />
            <text class="node-type" dy="4">{{ node.knowledgeType.slice(0, 1) }}</text>
            <text class="node-label" :y="nodeRadius(node) + 16">{{ shortTitle(node.title) }}</text>
            <title>{{ node.title }}</title>
          </g>
        </g>
      </g>
    </svg>

    <div class="zoom-controls">
      <button type="button" aria-label="放大" @click="zoomBy(1.2)">+</button>
      <button type="button" aria-label="缩小" @click="zoomBy(0.8)">−</button>
      <button type="button" aria-label="重置视图" @click="resetView">⤢</button>
    </div>
  </div>
</template>

<style scoped>
.graph-canvas {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  background-image: radial-gradient(var(--color-border) 1px, transparent 1px);
  background-size: 28px 28px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.graph-svg {
  display: block;
  width: 100%;
  height: 100%;
  cursor: grab;
  touch-action: none;
  user-select: none;
}

.graph-svg:active {
  cursor: grabbing;
}

.edge line {
  stroke: var(--edge-color, var(--color-border-strong));
  stroke-width: 1.3;
  color: var(--edge-color, var(--color-border-strong));
  transition: stroke var(--duration-base) var(--ease-standard);
}

.edge,
.node {
  transition: opacity var(--duration-base) var(--ease-standard);
}

/* 选中节点/关系后，无关节点与连线淡化，聚焦直接关联结构 */
.edge.is-dimmed {
  opacity: 0.08;
}

.node.is-dimmed {
  opacity: 0.14;
}

.edge.is-related line {
  stroke-width: 2.1;
}

.node.is-neighbor circle {
  stroke-width: 2.4;
}

/* 层级关系（属于/前置）加粗，强调知识的上下层结构 */
.edge.is-hierarchy line {
  stroke-width: 2;
}

.edge.is-pending line {
  stroke-dasharray: 3 5;
  opacity: 0.55;
}

.edge.is-selected line {
  stroke: var(--color-text-primary);
  stroke-width: 2.4;
  color: var(--color-text-primary);
}

.edge-label {
  font-size: 11px;
  fill: var(--color-text-secondary);
  text-anchor: middle;
  paint-order: stroke;
  stroke: var(--color-bg-surface);
  stroke-width: 4px;
}

.node {
  cursor: grab;
}

.node circle {
  fill: var(--node-tint, var(--color-bg-surface));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 1.6;
  transition: fill var(--duration-base) var(--ease-standard),
    stroke var(--duration-base) var(--ease-standard);
}

.node.is-pending circle {
  stroke-dasharray: 4 3;
  opacity: 0.72;
}

.node.is-selected circle {
  fill: var(--node-color, var(--color-text-primary));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 2;
}

.node-type {
  font-family: var(--font-family-mono);
  font-size: 10px;
  fill: var(--node-color, var(--color-text-secondary));
  text-anchor: middle;
  pointer-events: none;
}

.node.is-selected .node-type {
  fill: var(--color-text-inverse);
}

.node-label {
  font-size: 11px;
  fill: var(--color-text-secondary);
  text-anchor: middle;
  paint-order: stroke;
  stroke: var(--color-bg-surface);
  stroke-width: 4px;
  pointer-events: none;
}

.node.is-selected .node-label {
  fill: var(--color-text-primary);
  font-weight: var(--font-weight-medium);
}

.zoom-controls {
  position: absolute;
  right: var(--space-3);
  bottom: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.zoom-controls button {
  width: 28px;
  height: 28px;
  font-size: var(--font-size-base);
  color: var(--color-text-secondary);
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.zoom-controls button:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
}
</style>
