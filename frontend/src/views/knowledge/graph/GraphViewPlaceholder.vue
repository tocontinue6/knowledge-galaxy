<script setup lang="ts">
import { computed } from 'vue'
import type { GraphViewDefinition } from './graphViews'

/**
 * 专业图谱视图的舞台：第三步已接入数据查询与统计，
 * 图谱可视化尚未开放；这里明确区分「暂无数据」与「可视化待接入」，不用推断数据填充。
 */
const props = defineProps<{
  view: GraphViewDefinition
  dataReady?: boolean
  nodeCount?: number
  edgeCount?: number
  truncated?: boolean
  loading?: boolean
}>()

const emit = defineEmits<{
  (event: 'switch-overview'): void
}>()

const statusTag = computed(() => {
  if (props.loading) {
    return '加载中'
  }
  if (!props.dataReady) {
    return '暂无数据'
  }
  return (props.nodeCount ?? 0) > 0 ? '统计已接入' : '暂无数据'
})

const noticeText = computed(() => {
  if (props.loading) {
    return '正在读取该视图的知识数据与统计，请稍候。'
  }
  if (!props.dataReady) {
    return '该视图的数据查询暂未返回结果，可稍后重试或返回综合探索查看已审核知识网络。'
  }
  if ((props.nodeCount ?? 0) === 0) {
    return '该视图暂无匹配的知识数据。请先在知识库中补充并审核该视图关注的知识条目。'
  }
  const summary = `已返回 ${props.nodeCount} 个节点、${props.edgeCount} 条已确认关系${props.truncated ? '（已按查询上限截断）' : ''}。`
  return `${summary}该视图的图谱可视化与图例将在后续阶段接入，此处不展示未经审核或推断的内容。`
})
</script>

<template>
  <section class="view-stage" :aria-label="`${view.label}图谱`">
    <div class="stage-inner">
      <p class="stage-eyebrow">{{ view.visualForm }}</p>
      <h3 class="stage-title">{{ view.label }}图谱</h3>
      <p class="stage-desc">{{ view.description }}</p>

      <div class="stage-notice">
        <span class="stage-tag">{{ statusTag }}</span>
        <p class="stage-notice-text">{{ noticeText }}</p>
      </div>

      <div class="stage-grid">
        <div class="stage-section">
          <p class="stage-section-title">将包含的节点类型</p>
          <div class="stage-chips">
            <span v-for="type in view.nodeTypes" :key="type" class="stage-chip">{{ type }}</span>
          </div>
        </div>
        <div class="stage-section">
          <p class="stage-section-title">将包含的关系类型</p>
          <div class="stage-chips">
            <span v-for="type in view.relationTypes" :key="type" class="stage-chip">{{ type }}</span>
          </div>
        </div>
      </div>

      <el-button plain @click="emit('switch-overview')">返回综合探索</el-button>
    </div>
  </section>
</template>

<style scoped>
.view-stage {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-8);
  overflow-y: auto;
  background-color: var(--color-bg-surface);
  background-image: radial-gradient(var(--color-border) 1px, transparent 1px);
  background-size: 28px 28px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.stage-inner {
  width: 100%;
  max-width: 640px;
  padding: var(--space-7);
  background-color: color-mix(in srgb, var(--color-bg-surface) 92%, transparent);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}

.stage-eyebrow {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.stage-title {
  margin: 0 0 var(--space-2);
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.stage-desc {
  margin: 0 0 var(--space-5);
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.stage-notice {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  margin-bottom: var(--space-5);
  background-color: var(--color-bg-subtle);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-md);
}

.stage-tag {
  align-self: flex-start;
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.stage-notice-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.stage-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-5);
  margin-bottom: var(--space-6);
}

.stage-section-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.stage-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.stage-chip {
  padding: 2px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

@media (max-width: 760px) {
  .view-stage {
    padding: var(--space-4);
  }

  .stage-inner {
    padding: var(--space-5);
  }

  .stage-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
