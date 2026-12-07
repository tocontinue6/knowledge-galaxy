<script setup lang="ts">
import type { ToolCallView } from '@/types/assistant'

interface Props {
  status: string
  stage: string
  tools: ToolCallView[]
}

defineProps<Props>()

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

    <div v-if="tools.length === 0" class="panel-empty">
      工具调用开始后会在这里显示名称与耗时，不展示模型内部推理过程。
    </div>
    <ul v-else class="tool-list">
      <li v-for="tool in tools" :key="tool.toolCallId" class="tool-item">
        <div class="tool-main">
          <span class="tool-name">{{ tool.toolName }}</span>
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
</style>
