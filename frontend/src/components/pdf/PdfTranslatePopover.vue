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
  state: 'loading' | 'success' | 'error'
  translation: string
  error: string
}

const props = defineProps<Props>()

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

    <div class="popover-body">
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
  background-color: #fffdfa;
  border: 1px solid rgba(28, 32, 38, 0.1);
  border-radius: 12px;
  box-shadow:
    0 2px 8px rgba(28, 32, 38, 0.08),
    0 18px 42px -18px rgba(28, 32, 38, 0.5);
  transform: translateX(-50%);
}

.popover-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 10px 6px 12px;
  border-bottom: 1px solid rgba(28, 32, 38, 0.07);
}

.popover-title {
  font-family: var(--font-family-mono, monospace);
  font-size: 10px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.12em;
  color: #8a8272;
  text-transform: uppercase;
}

.popover-lang {
  flex: 1;
  font-family: var(--font-family-mono, monospace);
  font-size: 10px;
  color: #b3ac9d;
}

.popover-close {
  padding: 0 2px;
  font-size: 16px;
  line-height: 1;
  color: #99917f;
  cursor: pointer;
  background: transparent;
  border: none;
}

.popover-close:hover {
  color: #2b2a26;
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
  font-size: 13px;
  line-height: 1.75;
  color: #2b2a26;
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
  background-color: #b3ac9d;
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
  font-size: 12px;
  color: #99917f;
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
  font-size: 12px;
  line-height: 1.6;
  color: #c0392b;
}

.retry-button {
  flex: none;
  padding: 3px 9px;
  font-family: inherit;
  font-size: 12px;
  color: #2b2a26;
  cursor: pointer;
  background-color: #f3efe6;
  border: 1px solid rgba(28, 32, 38, 0.12);
  border-radius: 6px;
}

.retry-button:hover {
  background-color: #ebe5d8;
}

.popover-foot {
  display: flex;
  justify-content: flex-end;
  gap: 4px;
  flex: none;
  padding: 6px 10px 8px;
  border-top: 1px solid rgba(28, 32, 38, 0.07);
}

.foot-action {
  padding: 3px 8px;
  font-family: inherit;
  font-size: 12px;
  color: #5f584a;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 6px;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.foot-action:hover:not(:disabled) {
  color: #2b2a26;
  background-color: rgba(28, 32, 38, 0.06);
}

.foot-action:disabled {
  color: #c9c2b3;
  cursor: not-allowed;
}
</style>
