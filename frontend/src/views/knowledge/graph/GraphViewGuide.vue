<script setup lang="ts">
import { computed } from 'vue'
import { RELATION_TYPE_LABELS } from '@/types/graph'
import { KNOWLEDGE_TYPE_GROUPS, relationStyleOf } from './graphVisuals'
import type { GraphViewDefinition } from './graphViews'

/**
 * 右侧动态指南：未选中节点或关系时展示当前视图的定位、图例与操作提示。
 * 已接入数据的视图展示真实图例；尚未接入的专业视图只说明关注范围，不伪造图例数据。
 */
const props = defineProps<{
  view: GraphViewDefinition
}>()

const dataReady = computed(() => props.view.dataReady)
</script>

<template>
  <div class="guide">
    <div class="guide-head">
      <span class="guide-eyebrow">{{ dataReady ? '阅读指南' : '视图说明' }}</span>
      <h3 class="guide-title">{{ dataReady ? '关系网络' : view.label }}</h3>
    </div>

    <p v-if="dataReady" class="guide-desc">
      节点越大表示层级越高、连接越多；颜色按知识类型分组；箭头方向表示关系方向，「相关」「冲突」为双向箭头。
      点击节点查看知识详情与直接关联；拖动节点调整位置；滚轮缩放，拖动画布平移。
      虚线节点为待审核知识，虚线边为待审核关系。
    </p>
    <p v-else class="guide-desc">{{ view.description }}</p>

    <div v-if="dataReady" class="guide-section">
      <p class="guide-section-title">知识类型（颜色）</p>
      <div class="guide-list">
        <span v-for="group in KNOWLEDGE_TYPE_GROUPS" :key="group.group" class="guide-item">
          <span class="guide-dot" :style="{ backgroundColor: group.color }"></span>
          <span>{{ group.group }}</span>
        </span>
      </div>
    </div>

    <div v-if="dataReady" class="guide-section">
      <p class="guide-section-title">关系类型（箭头=方向）</p>
      <div class="guide-list is-spread">
        <span v-for="(label, key) in RELATION_TYPE_LABELS" :key="key" class="guide-item">
          <span class="guide-key">
            <span class="guide-edge" :style="{ backgroundColor: relationStyleOf(key).color }"></span>
            {{ key }}
          </span>
          <span class="guide-label">
            {{ label }}<template v-if="relationStyleOf(key).bidirectional"> ⇄</template>
          </span>
        </span>
      </div>
    </div>

    <template v-if="!dataReady">
      <div class="guide-section">
        <p class="guide-section-title">关注的节点类型</p>
        <div class="guide-chips">
          <span v-for="type in view.nodeTypes" :key="type" class="guide-chip">{{ type }}</span>
        </div>
      </div>
      <div class="guide-section">
        <p class="guide-section-title">关注的关系类型</p>
        <div class="guide-chips">
          <span v-for="type in view.relationTypes" :key="type" class="guide-chip">{{ type }}</span>
        </div>
      </div>
      <div class="guide-section">
        <p class="guide-section-title">数据状态</p>
        <p class="guide-note">
          该视图的数据查询与统计已接入；图例、筛选条件和图谱交互将在可视化接入后显示。
        </p>
      </div>
    </template>
  </div>
</template>

<style scoped>
.guide {
  display: flex;
  flex-direction: column;
}

.guide-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.guide-title {
  margin: var(--space-1) 0 var(--space-3);
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.guide-desc {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.guide-section {
  margin-top: var(--space-5);
}

.guide-section-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.guide-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.guide-list.is-spread .guide-item {
  justify-content: space-between;
}

.guide-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.guide-dot {
  display: inline-block;
  width: 11px;
  height: 11px;
  border-radius: 50%;
}

.guide-edge {
  display: inline-block;
  width: 16px;
  height: 3px;
  border-radius: 1px;
}

.guide-key {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.guide-label {
  color: var(--color-text-secondary);
}

.guide-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.guide-chip {
  padding: 2px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.guide-note {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}
</style>
