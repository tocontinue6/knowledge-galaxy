<script setup lang="ts">
import type { AnnotationType } from '@/types/annotation'

/**
 * 选区悬浮面板：上半部分展示划词译文，下半部分是批注操作与提问入口。
 * 面板位于文本层之外，不参与选区坐标计算；mousedown.prevent 保证点击面板不丢失选区。
 */
interface Props {
  visible: boolean
  /** 相对页面容器的锚点坐标（已由父级夹紧边界） */
  left: number
  top: number
  /** 面板展开方向：贴近阅读区顶部时改为向下展开 */
  placement?: 'above' | 'below'
  /** 译文区最大高度，由父级按可视区剩余空间给出 */
  bodyMaxHeight?: number
  /** 是否展示译文区（划词命中翻译后为 true） */
  translateVisible: boolean
  state: 'loading' | 'success' | 'error'
  translation: string
  error: string
}

const props = withDefaults(defineProps<Props>(), {
  placement: 'above',
  bodyMaxHeight: 220,
})

const emit = defineEmits<{
  close: []
  retry: []
  create: [type: AnnotationType]
  ask: []
  /** 将当前译文作为批注内容保存（打开批注弹窗并预填译文） */
  annotate: []
}>()

/** 选区面板可直接发起的批注类型（区域框选与墨迹由页面工具进入） */
const CREATE_TYPES: ReadonlyArray<{ label: string; title: string; type: AnnotationType }> = [
  { label: '高亮', title: '创建高亮批注', type: 'HIGHLIGHT' },
  { label: '下划线', title: '创建下划线批注', type: 'UNDERLINE' },
]
</script>

<template>
  <div
    v-if="visible"
    class="selection-panel"
    :class="`is-${props.placement}`"
    :style="{ left: `${left}px`, top: `${top}px` }"
    @mousedown.prevent
  >
    <section v-if="translateVisible" class="translate-section">
      <header class="translate-head">
        <span class="translate-title">自动翻译</span>
        <span class="translate-lang">EN → 简体中文</span>
      </header>
      <div class="translate-body" :style="{ maxHeight: `${bodyMaxHeight}px` }">
        <div v-if="state === 'loading'" class="translate-loading">
          <span class="loading-dots">
            <span class="dot"></span>
            <span class="dot"></span>
            <span class="dot"></span>
          </span>
          <span class="loading-text">正在翻译…</span>
        </div>
        <div v-else-if="state === 'error'" class="translate-error">
          <p class="error-text">{{ error || '翻译失败，请稍后重试' }}</p>
          <button type="button" class="retry-button" @click="emit('retry')">重试</button>
        </div>
        <p v-else class="translate-text">{{ translation }}</p>
      </div>
    </section>

    <div class="toolbar-row">
      <div class="actions">
        <button
          v-for="item in CREATE_TYPES"
          :key="item.type"
          type="button"
          class="action"
          :title="item.title"
          :data-feature="`reader.annotation.${item.type.toLowerCase()}`"
          @click.stop="emit('create', item.type)"
        >
          {{ item.label }}
        </button>
        <span class="toolbar-divider"></span>
        <button type="button" class="action is-ask" title="针对选中内容提问" @click.stop="emit('ask')">
          提问
        </button>
        <button
          v-if="state === 'success' && translation.trim()"
          type="button"
          class="action is-annotate"
          title="将译文添加为标注"
          data-feature="reader.annotation.translation"
          @click.stop="emit('annotate')"
        >
          添加为标注
        </button>
      </div>
      <button type="button" class="close" aria-label="关闭" @click.stop="emit('close')">×</button>
    </div>
  </div>
</template>

<style scoped>
.selection-panel {
  position: absolute;
  z-index: 5;
  display: flex;
  flex-direction: column;
  width: 360px;
  max-width: calc(100% - 16px);
  background-color: #fffdfa;
  border: 1px solid rgba(28, 32, 38, 0.1);
  border-radius: 12px;
  box-shadow:
    0 2px 6px rgba(28, 32, 38, 0.1),
    0 16px 32px -16px rgba(28, 32, 38, 0.45);
  transform: translate(-50%, -100%);
}

/* 选区贴近页面顶部时翻转到选区下方 */
.selection-panel.is-below {
  transform: translate(-50%, 0);
}

.translate-section {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-bottom: 1px solid rgba(28, 32, 38, 0.08);
}

.translate-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 12px 6px;
}

.translate-title {
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.12em;
  color: var(--color-text-tertiary);
  text-transform: uppercase;
}

.translate-lang {
  flex: 1;
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.translate-body {
  min-height: 0;
  padding: 2px 12px 10px;
  overflow-y: auto;
}

.translate-text {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.translate-loading {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 0;
}

.loading-dots {
  display: inline-flex;
  gap: 4px;
}

.dot {
  width: 5px;
  height: 5px;
  background-color: var(--color-primary-light-5);
  border-radius: 50%;
  animation: translate-dot 1s ease-in-out infinite;
}

.dot:nth-child(2) {
  animation-delay: 0.15s;
}

.dot:nth-child(3) {
  animation-delay: 0.3s;
}

.loading-text {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

@keyframes translate-dot {
  0%,
  60%,
  100% {
    opacity: 0.35;
    transform: translateY(0);
  }
  30% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

.translate-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.error-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-danger);
}

.retry-button {
  flex: none;
  padding: 3px 9px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  cursor: pointer;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.retry-button:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.toolbar-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
  padding: 6px 8px 6px 10px;
}

.actions {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 2px;
  min-width: 0;
}

.action {
  padding: 3px 7px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 6px;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.action:hover {
  color: var(--color-text-primary);
  background-color: rgba(28, 32, 38, 0.06);
}

.action.is-ask {
  color: var(--color-primary);
  font-weight: var(--font-weight-medium);
}

.action.is-ask:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.action.is-annotate {
  color: var(--color-primary);
  font-weight: var(--font-weight-medium);
}

.action.is-annotate:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.toolbar-divider {
  width: 1px;
  height: 16px;
  margin: 0 4px;
  background-color: rgba(28, 32, 38, 0.12);
}

.close {
  flex: none;
  padding: 0 2px;
  font-size: 15px;
  line-height: 1;
  color: rgba(28, 32, 38, 0.35);
  cursor: pointer;
  background: transparent;
  border: none;
}

.close:hover {
  color: rgba(28, 32, 38, 0.7);
}
</style>
