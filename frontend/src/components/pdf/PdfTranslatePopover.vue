<script setup lang="ts">
import { ElMessage } from 'element-plus'

/**
 * 划词自动翻译悬浮面板：展示译文、复制、保存为知识。
 * 面板位于文本层之外，不参与选区坐标计算；mousedown.prevent 保证点击面板不丢失选区。
 */
interface Props {
  visible: boolean
  /** 相对页面容器的锚点坐标（已由父级夹紧边界） */
  left: number
  top: number
  /** 面板展开方向：贴近阅读区底部时改为向上展开 */
  placement?: 'below' | 'above'
  /** 正文最大高度，由父级按可视区剩余空间给出 */
  bodyMaxHeight?: number
  state: 'loading' | 'success' | 'error'
  translation: string
  error: string
}

const props = withDefaults(defineProps<Props>(), {
  placement: 'below',
  bodyMaxHeight: 220,
})

const emit = defineEmits<{
  close: []
  retry: []
  save: []
}>()

async function copyTranslation(): Promise<void> {
  if (!props.translation) {
    return
  }
  try {
    await navigator.clipboard.writeText(props.translation)
    ElMessage.success('译文已复制')
  } catch {
    ElMessage.error('复制失败，请手动选择译文复制')
  }
}
</script>

<template>
  <div
    v-if="visible"
    class="translate-popover"
    :class="{ 'is-above': placement === 'above' }"
    :style="{ left: `${left}px`, top: `${top}px` }"
    @mousedown.prevent
  >
    <header class="popover-head">
      <span class="popover-title">自动翻译</span>
      <span class="popover-lang">EN → 简体中文</span>
      <button type="button" class="popover-close" aria-label="关闭翻译面板" @click="emit('close')">
        ×
      </button>
    </header>

    <div class="popover-body" :style="{ maxHeight: `${bodyMaxHeight}px` }">
      <div v-if="state === 'loading'" class="popover-loading">
        <span class="loading-dots">
          <span class="dot"></span>
          <span class="dot"></span>
          <span class="dot"></span>
        </span>
        <span class="loading-text">正在翻译…</span>
      </div>
      <div v-else-if="state === 'error'" class="popover-error">
        <p class="error-text">{{ error || '翻译失败，请稍后重试' }}</p>
        <button type="button" class="retry-button" @click="emit('retry')">重试</button>
      </div>
      <p v-else class="popover-translation">{{ translation }}</p>
    </div>

    <footer class="popover-foot">
      <button type="button" class="foot-action" :disabled="state !== 'success'" @click="copyTranslation">
        复制译文
      </button>
      <button type="button" class="foot-action" :disabled="state !== 'success'" @click="emit('save')">
        保存为知识
      </button>
    </footer>
  </div>
</template>

<style scoped>
.translate-popover {
  position: absolute;
  z-index: 5;
  display: flex;
  flex-direction: column;
  width: 340px;
  max-width: calc(100% - 24px);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
  transform: translateX(-50%);
  animation: popover-in var(--duration-base) var(--ease-out) both;
}

@keyframes popover-in {
  from {
    opacity: 0;
    transform: translateX(-50%) translateY(4px) scale(0.96);
  }
  to {
    opacity: 1;
    transform: translateX(-50%) translateY(0) scale(1);
  }
}

/* 翻到选区上方时以底边为锚点向上展开，动画终态必须与定位 transform 一致 */
.translate-popover.is-above {
  transform: translate(-50%, -100%);
  animation-name: popover-in-above;
}

@keyframes popover-in-above {
  from {
    opacity: 0;
    transform: translate(-50%, -100%) translateY(-4px) scale(0.96);
  }
  to {
    opacity: 1;
    transform: translate(-50%, -100%) translateY(0) scale(1);
  }
}

.popover-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 10px 6px 12px;
  border-bottom: 1px solid var(--color-border);
}

.popover-title {
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.12em;
  color: var(--color-text-tertiary);
  text-transform: uppercase;
}

.popover-lang {
  flex: 1;
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.popover-close {
  padding: 0 2px;
  font-size: 16px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
}

.popover-close:hover {
  color: var(--color-primary);
}

.popover-body {
  flex: 1;
  min-height: 0;
  max-height: 220px;
  padding: 10px 12px;
  overflow-y: auto;
}

.popover-translation {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.popover-loading {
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

.popover-error {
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

.popover-foot {
  display: flex;
  justify-content: flex-end;
  gap: 4px;
  flex: none;
  padding: 6px 10px 8px;
  border-top: 1px solid var(--color-border);
}

.foot-action {
  padding: 3px 8px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.foot-action:hover:not(:disabled) {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.foot-action:disabled {
  color: var(--color-text-tertiary);
  cursor: not-allowed;
  opacity: 0.6;
}
</style>
