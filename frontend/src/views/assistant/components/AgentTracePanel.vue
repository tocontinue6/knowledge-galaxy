<script setup lang="ts">
import type { PlanStepItem, ToolCallView } from '@/types/assistant'

interface Props {
  status: string
  stage: string
  tools: ToolCallView[]
  /** 计划来源：MODEL / RULE */
  planner?: string
  /** 模型计划失败后回退规则计划 */
  degraded?: boolean
  steps?: PlanStepItem[]
}

const props = withDefaults(defineProps<Props>(), {
  planner: '',
  degraded: false,
  steps: () => [],
})

const STATUS_TEXT: Record<string, string> = {
  PENDING: '排队中',
  RUNNING: '执行中',
  COMPLETED: '已完成',
  FAILED: '失败',
  CANCELLED: '已取消',
  WAITING_USER_CONFIRMATION: '等待确认',
}

function statusText(status: string): string {
  return STATUS_TEXT[status] ?? status
}

function toolStatusText(status: string): string {
  return STATUS_TEXT[status] ?? status
}

function plannerLabel(): string {
  const source = props.planner === 'MODEL' ? '模型编排' : props.planner === 'RULE' ? '规则编排' : '未编排'
  return props.degraded ? `${source}（已降级）` : source
}

const TOOL_METRIC_LABELS: Record<string, string> = {
  hitCount: '命中',
  count: '条数',
  nodeCount: '节点',
  edgeCount: '边',
  pathCount: '路径',
  evidenceCount: '证据',
  groupCount: '分组',
  paperCount: '论文',
}

/** 工具结果摘要：取第一个数值指标展示，失败时展示错误文案 */
function toolMeta(tool: ToolCallView): string {
  const summary = tool.summary
  if (!summary) {
    return ''
  }
  for (const [key, label] of Object.entries(TOOL_METRIC_LABELS)) {
    const value = summary[key]
    if (typeof value === 'number') {
      return `${label} ${value}${summary.truncated ? ' · 已截断' : ''}`
    }
  }
  return typeof summary.error === 'string' ? summary.error : ''
}
</script>

<template>
  <div class="agent-panel">
    <div class="agent-summary">
      <span class="agent-label">运行状态</span>
      <el-tag size="small" :type="status === 'FAILED' ? 'danger' : status === 'CANCELLED' ? 'info' : 'success'">
        {{ statusText(status) || '暂无运行' }}
      </el-tag>
    </div>
    <p v-if="stage" class="agent-stage">当前阶段：{{ stage }}</p>

    <div v-if="steps.length > 0" class="plan-block" data-feature="agent.tool-detail">
      <div class="plan-head">
        <span class="plan-label">工具计划</span>
        <span class="plan-badge" :class="{ 'is-degraded': degraded }">{{ plannerLabel() }}</span>
      </div>
      <ol class="plan-list">
        <li v-for="step in steps" :key="step.index" class="plan-item">
          <span class="plan-index">{{ step.index }}</span>
          <span class="plan-tool">{{ step.tool }}</span>
          <span class="plan-reason">{{ step.reason }}</span>
        </li>
      </ol>
    </div>

    <div v-if="tools.length === 0" class="panel-empty">
      工具调用开始后会在这里显示名称与耗时，不展示模型内部推理过程。
    </div>
    <ul v-else class="tool-list">
      <li v-for="tool in tools" :key="tool.toolCallId" class="tool-item">
        <div class="tool-main">
          <span class="tool-name">{{ tool.toolName }}</span>
          <span v-if="toolMeta(tool)" class="tool-meta">{{ toolMeta(tool) }}</span>
          <span class="tool-duration">
            {{ tool.durationMs === null ? '—' : `${tool.durationMs}ms` }}
          </span>
        </div>
        <span class="tool-status" :class="`tool-status--${tool.status.toLowerCase()}`">
          {{ toolStatusText(tool.status) }}
        </span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.agent-panel {
  height: 100%;
  overflow-y: auto;
}

.agent-summary {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.agent-label {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.agent-stage {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.panel-empty {
  padding: var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.tool-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.tool-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.tool-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.tool-name {
  overflow: hidden;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-duration {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.tool-meta {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-status {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.tool-status--running {
  color: var(--color-warning, #b88230);
}

.tool-status--failed {
  color: var(--color-danger);
}

.tool-status--completed {
  color: var(--color-success, #2f9e44);
}

.tool-status--waiting_confirmation {
  color: var(--color-warning, #b88230);
}

.plan-block {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.plan-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.plan-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.plan-badge {
  padding: 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.plan-badge.is-degraded {
  color: var(--color-warning, #b88230);
  border-color: currentcolor;
}

.plan-list {
  margin: var(--space-1) 0 0;
  padding: 0 0 0 var(--space-3);
  list-style: none;
}

.plan-item {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  padding: 2px 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.plan-index {
  flex: none;
  color: var(--color-text-tertiary);
}

.plan-tool {
  flex: none;
  font-family: var(--font-family-mono, monospace);
  color: var(--color-text-secondary);
}

.plan-reason {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
