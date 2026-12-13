<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { GraphEdge, GraphNode } from '@/types/graph'
import { KNOWLEDGE_TYPE_LABELS } from '@/types/graph'
import type { GraphPoint } from './useGraphLayout'
import {
  computeNodeLevels,
  knowledgeTypeStyle,
  NODE_LABEL_LINE_HEIGHT,
  nodeRadiusOf,
  relationStyleOf,
  truncateNodeLabel,
} from './graphVisuals'

const props = defineProps<{
  nodes: GraphNode[]
  edges: GraphEdge[]
  positions: Record<number, GraphPoint>
  width: number
  height: number
  selectedNodeId: number | null
  selectedEdgeId: number | null
  /** 节点形态：circle 用于知识网络，card 用于流程步骤 */
  shape?: 'circle' | 'card'
  /** 聚焦的节点集合（当前节点 + 直接关联节点，展开时包含二跳） */
  focusNodeIds?: number[]
  /** 聚焦的连线集合（两端都在聚焦集合内） */
  focusEdgeIds?: number[]
  /** 关系路径高亮的节点与关系，用于探索结果回显 */
  pathNodeIds?: number[]
  pathEdgeIds?: number[]
  /** 布局碰撞检测判定需要隐藏的标签 */
  hiddenLabelIds?: number[]
  /** 布局版本号：变化时自动把全部节点适配到可视区域 */
  layoutRevision?: number
}>()

const emit = defineEmits<{
  (event: 'select-node', id: number): void
  (event: 'select-edge', id: number): void
  (event: 'background-click'): void
  (event: 'drag-node', id: number, x: number, y: number): void
  (event: 'drag-start', id: number): void
  (event: 'drag-end'): void
  (event: 'relayout'): void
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

/** 流程卡片尺寸，与 useGraphLayout 的 flow 布局保持一致 */
const CARD_WIDTH = 156
const CARD_HEIGHT = 54
const CARD_BOUNDARY = 2
const MIN_SCALE = 0.12
const MAX_SCALE = 3
/** 适配视图时给节点标签预留的纵向空间 */
const LABEL_ALLOWANCE = NODE_LABEL_LINE_HEIGHT + 16

/** 连线裁剪到卡片边缘，避免箭头被节点卡片遮挡 */
function clipToCard(center: GraphPoint, toward: GraphPoint): GraphPoint {
  const dx = toward.x - center.x
  const dy = toward.y - center.y
  if (dx === 0 && dy === 0) {
    return center
  }
  const halfWidth = CARD_WIDTH / 2 + CARD_BOUNDARY
  const halfHeight = CARD_HEIGHT / 2 + CARD_BOUNDARY
  const scaleX = dx === 0 ? Number.POSITIVE_INFINITY : halfWidth / Math.abs(dx)
  const scaleY = dy === 0 ? Number.POSITIVE_INFINITY : halfHeight / Math.abs(dy)
  const scale = Math.min(scaleX, scaleY)
  return { x: center.x + dx * scale, y: center.y + dy * scale }
}

const renderedEdges = computed(() =>
  props.edges
    .map((edge) => {
      const source = props.positions[edge.sourceId]
      const target = props.positions[edge.targetId]
      if (!source || !target) {
        return null
      }
      const isCard = props.shape === 'card'
      return {
        edge,
        start: isCard ? clipToCard(source, target) : source,
        end: isCard ? clipToCard(target, source) : target,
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
const pathNodeSet = computed(() => new Set(props.pathNodeIds ?? []))
const pathEdgeSet = computed(() => new Set(props.pathEdgeIds ?? []))
const hiddenLabelSet = computed(() => new Set(props.hiddenLabelIds ?? []))
const hasFocus = computed(() => focusNodeSet.value.size > 0 || focusEdgeSet.value.size > 0)
const hasPath = computed(() => pathNodeSet.value.size > 0 || pathEdgeSet.value.size > 0)
/** 缩放较小时或节点较多时收起常驻标签，悬停、选中、邻接与路径节点仍显示 */
const suppressLabels = computed(
  () => props.shape !== 'card' && (props.nodes.length > 60 || transform.value.k < 0.5),
)

/** 半径 = 基础值 + 层级 + 连接度，层级越高、连接越多圈越大 */
const nodeRadius = (node: GraphNode): number => nodeRadiusOf(node, levels.value.get(node.id) ?? 0)

/** 标签位置：默认在节点下方，布局检测到下方拥挤时改到上方 */
const labelY = (node: GraphNode): number => {
  const radius = nodeRadius(node)
  return props.positions[node.id]?.labelPlacement === 'top' ? -(radius + 10) : radius + 18
}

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
  'is-path': pathNodeSet.value.has(node.id),
  'is-label-hidden': hiddenLabelSet.value.has(node.id),
  'is-dimmed': (hasFocus.value || hasPath.value)
    && !focusNodeSet.value.has(node.id)
    && !pathNodeSet.value.has(node.id),
})

/** 边颜色与线型按关系类型区分，对称关系（相关/冲突）用双箭头 */
const edgeStyle = (edge: GraphEdge): Record<string, string> => {
  const style = relationStyleOf(edge.relationType)
  const css: Record<string, string> = { '--edge-color': style.color }
  if (style.dash) {
    css['--edge-dash'] = style.dash
  }
  return css
}

const isBidirectional = (edge: GraphEdge): boolean =>
  relationStyleOf(edge.relationType).bidirectional

const edgeClass = (edge: GraphEdge): Record<string, boolean> => ({
  'is-pending': edge.reviewStatus !== 'APPROVED',
  'is-selected': props.selectedEdgeId === edge.id,
  'is-related': hasFocus.value && focusEdgeSet.value.has(edge.id) && props.selectedEdgeId !== edge.id,
  'is-path': pathEdgeSet.value.has(edge.id),
  'is-dimmed': (hasFocus.value || hasPath.value)
    && !focusEdgeSet.value.has(edge.id)
    && !pathEdgeSet.value.has(edge.id),
  'is-hierarchy': edge.relationType === 'PART_OF' || edge.relationType === 'PREREQUISITE',
})

function shortTitle(title: string): string {
  return truncateNodeLabel(title)
}

function shortCardTitle(title: string): string {
  return title.length > 12 ? `${title.slice(0, 12)}…` : title
}

function cardTypeLabel(type: string): string {
  return KNOWLEDGE_TYPE_LABELS[type] ?? type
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
  const nextK = Math.min(
    Math.max(current.k * (event.deltaY < 0 ? 1.1 : 0.9), MIN_SCALE),
    MAX_SCALE,
  )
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
  const nextK = Math.min(Math.max(current.k * factor, MIN_SCALE), MAX_SCALE)
  const ratio = nextK / current.k
  transform.value = {
    k: nextK,
    x: centerX - (centerX - current.x) * ratio,
    y: centerY - (centerY - current.y) * ratio,
  }
}

/**
 * 自动适配视图：把全部节点（含标签占位）缩放平移到可视区域内。
 * 仅在布局版本变化时执行，用户拖动节点或滚轮缩放时不会重置视图。
 */
function fitToContent(): void {
  if (props.nodes.length === 0) {
    transform.value = { x: 0, y: 0, k: 1 }
    return
  }
  let minX = Number.POSITIVE_INFINITY
  let maxX = Number.NEGATIVE_INFINITY
  let minY = Number.POSITIVE_INFINITY
  let maxY = Number.NEGATIVE_INFINITY
  let counted = 0
  for (const node of props.nodes) {
    const point = props.positions[node.id]
    if (!point) {
      continue
    }
    counted += 1
    if (props.shape === 'card') {
      minX = Math.min(minX, point.x - CARD_WIDTH / 2)
      maxX = Math.max(maxX, point.x + CARD_WIDTH / 2)
      minY = Math.min(minY, point.y - CARD_HEIGHT / 2)
      maxY = Math.max(maxY, point.y + CARD_HEIGHT / 2)
    } else {
      const radius = nodeRadius(node) + 4
      minX = Math.min(minX, point.x - radius)
      maxX = Math.max(maxX, point.x + radius)
      const topLabelSpace =
        point.labelPlacement === 'top' ? NODE_LABEL_LINE_HEIGHT + 10 : 0
      minY = Math.min(minY, point.y - radius - topLabelSpace)
      maxY = Math.max(maxY, point.y + radius + LABEL_ALLOWANCE)
    }
  }
  if (counted === 0) {
    transform.value = { x: 0, y: 0, k: 1 }
    return
  }
  const padding = 28
  const contentWidth = Math.max(maxX - minX + padding * 2, 1)
  const contentHeight = Math.max(maxY - minY + padding * 2, 1)
  const scale = Math.min(1, props.width / contentWidth, props.height / contentHeight)
  const nextK = Math.min(Math.max(scale, MIN_SCALE), 1)
  const centerX = (minX + maxX) / 2
  const centerY = (minY + maxY) / 2
  transform.value = {
    k: nextK,
    x: props.width / 2 - centerX * nextK,
    y: props.height / 2 - centerY * nextK,
  }
}

function resetView(): void {
  fitToContent()
}

watch(
  () => props.layoutRevision,
  () => {
    void nextTick(fitToContent)
  },
  { immediate: true },
)

function getSvgElement(): SVGSVGElement | null {
  return svgRef.value
}

defineExpose({ zoomBy, resetView, fitToContent, getSvgElement })
</script>

<template>
  <div class="graph-canvas">
    <svg
      ref="svgRef"
      class="graph-svg"
      :class="{ 'is-label-suppressed': suppressLabels }"
      :viewBox="`0 0 ${width} ${height}`"
      :width="width"
      :height="height"
      role="img"
      :aria-label="shape === 'card' ? '实验流程步骤图' : '知识关系网络图'"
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
          markerWidth="7"
          markerHeight="7"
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
              :x1="item.start.x"
              :y1="item.start.y"
              :x2="item.end.x"
              :y2="item.end.y"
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
            <g v-if="shape === 'card'" class="node-card">
              <rect
                :x="-CARD_WIDTH / 2"
                :y="-CARD_HEIGHT / 2"
                :width="CARD_WIDTH"
                :height="CARD_HEIGHT"
                rx="8"
              />
              <text class="card-type" y="-6">{{ cardTypeLabel(node.knowledgeType) }}</text>
              <text class="card-title" y="14">{{ shortCardTitle(node.title) }}</text>
              <title>{{ node.title }}</title>
            </g>
            <g v-else class="node-inner">
              <circle :r="nodeRadius(node)" />
              <text class="node-type" dy="4">{{ node.knowledgeType.slice(0, 1) }}</text>
              <text class="node-label" :y="labelY(node)">{{ shortTitle(node.title) }}</text>
              <title>{{ node.title }}</title>
            </g>
          </g>
        </g>
      </g>
    </svg>

    <div class="zoom-controls">
      <button type="button" aria-label="放大" title="放大" @click="zoomBy(1.2)">+</button>
      <button type="button" aria-label="缩小" title="缩小" @click="zoomBy(0.8)">−</button>
      <button type="button" aria-label="适配视图" title="适配视图" @click="resetView">⤢</button>
      <button type="button" aria-label="重新布局" title="重新布局" @click="emit('relayout')">↻</button>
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
  stroke-width: 1.5;
  stroke-dasharray: var(--edge-dash, none);
  color: var(--edge-color, var(--color-border-strong));
  transition: stroke var(--duration-base) var(--ease-standard);
}

.edge,
.node {
  transition: opacity var(--duration-base) var(--ease-standard);
}

/* 选中节点/关系后，无关节点与连线淡化，聚焦直接关联结构 */
.edge.is-dimmed {
  opacity: 0.16;
}

.node.is-dimmed {
  opacity: 0.3;
}

.edge.is-related line {
  stroke-width: 2.4;
}

/* 关系路径高亮：保留探索结果在主画布上的空间线索 */
.edge.is-path line {
  stroke-width: 3.2;
  filter: drop-shadow(0 0 2px var(--edge-color, var(--color-primary)));
}

.edge.is-path.is-dimmed {
  opacity: 1;
}

.node.is-path circle,
.node.is-path .node-card rect {
  stroke-width: 3;
  filter: drop-shadow(0 0 5px var(--node-color, var(--color-primary)));
}

.node.is-path.is-dimmed {
  opacity: 1;
}

.node.is-neighbor circle {
  stroke-width: 2.8;
}

/* 层级关系（属于/前置）加粗，强调知识的上下层结构 */
.edge.is-hierarchy line {
  stroke-width: 2.3;
}

.edge.is-pending line {
  stroke-dasharray: 3 5;
  opacity: 0.55;
}

.edge.is-selected line {
  stroke: var(--color-text-primary);
  stroke-width: 2.8;
  color: var(--color-text-primary);
}

.edge-label {
  font-size: 12px;
  fill: var(--color-text-secondary);
  text-anchor: middle;
  paint-order: stroke;
  stroke: var(--color-bg-surface);
  stroke-width: 5px;
}

.node {
  cursor: grab;
}

.node-inner {
  transform-origin: 0 0;
  transition: transform var(--duration-base) var(--ease-out);
}

.node:hover .node-inner {
  transform: scale(1.06);
}

.node:hover .node-label {
  fill: var(--color-text-primary);
}

.node circle {
  fill: var(--node-tint, var(--color-bg-surface));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 1.6;
  transition: fill var(--duration-base) var(--ease-standard),
    stroke var(--duration-base) var(--ease-standard);
}

/* 流程卡片：步骤类型在上、节点标题在下，颜色仍表示知识类型 */
.node-card rect {
  fill: var(--node-tint, var(--color-bg-surface));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 1.6;
  transition: fill var(--duration-base) var(--ease-standard),
    stroke var(--duration-base) var(--ease-standard),
    stroke-width var(--duration-base) var(--ease-standard);
}

.node:hover .node-card rect {
  stroke-width: 2.4;
}

.node.is-pending .node-card rect {
  stroke-dasharray: 4 3;
  opacity: 0.72;
}

.node.is-selected .node-card rect {
  fill: var(--node-color, var(--color-text-primary));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 2;
  filter: drop-shadow(0 0 4px rgba(63, 111, 102, 0.4));
}

.card-type {
  font-family: var(--font-family-mono);
  font-size: 10px;
  fill: var(--node-color, var(--color-text-tertiary));
  text-anchor: middle;
  pointer-events: none;
}

.card-title {
  font-size: 12px;
  fill: var(--color-text-secondary);
  text-anchor: middle;
  pointer-events: none;
}

.node.is-selected .card-type,
.node.is-selected .card-title {
  fill: var(--color-text-inverse);
}

.node.is-pending circle {
  stroke-dasharray: 4 3;
  opacity: 0.72;
}

.node.is-selected circle {
  fill: var(--node-color, var(--color-text-primary));
  stroke: var(--node-color, var(--color-text-primary));
  stroke-width: 2;
  filter: drop-shadow(0 0 4px rgba(63, 111, 102, 0.4));
}

.node-type {
  font-family: var(--font-family-mono);
  font-size: 12px;
  fill: var(--node-color, var(--color-text-secondary));
  text-anchor: middle;
  pointer-events: none;
}

.node.is-selected .node-type {
  fill: var(--color-text-inverse);
}

.node-label {
  font-size: 13px;
  fill: var(--color-text-secondary);
  text-anchor: middle;
  paint-order: stroke;
  stroke: var(--color-bg-surface);
  stroke-width: 5px;
  pointer-events: none;
}

.node.is-selected .node-label {
  fill: var(--color-text-primary);
  font-weight: var(--font-weight-medium);
}

/* 大图谱或缩小视图时隐藏常驻标签，避免拥挤；悬停、选中、邻接或路径节点仍显示 */
.graph-svg.is-label-suppressed .node-label {
  opacity: 0;
  transition: opacity var(--duration-base) var(--ease-standard);
}

.graph-svg.is-label-suppressed .node:hover .node-label,
.graph-svg.is-label-suppressed .node.is-selected .node-label,
.graph-svg.is-label-suppressed .node.is-neighbor .node-label,
.graph-svg.is-label-suppressed .node.is-path .node-label {
  opacity: 1;
}

/* 布局阶段判定会与其他标签或节点重叠的标签默认隐藏，交互聚焦时再恢复 */
.node.is-label-hidden .node-label {
  opacity: 0;
  transition: opacity var(--duration-base) var(--ease-standard);
}

.node.is-label-hidden:hover .node-label,
.node.is-label-hidden.is-selected .node-label,
.node.is-label-hidden.is-neighbor .node-label,
.node.is-label-hidden.is-path .node-label {
  opacity: 1;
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
