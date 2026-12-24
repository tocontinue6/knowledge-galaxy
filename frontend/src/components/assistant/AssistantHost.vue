<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import ChatWorkspace from '@/views/assistant/components/ChatWorkspace.vue'
import { useAssistantStore } from '@/stores/assistant'
import { isEditableTarget, matchesShortcut } from '@/composables/useShortcuts'

const route = useRoute()
const assistant = useAssistantStore()

/** 科研助手页面自己渲染工作区，全局浮层在该路由隐藏，避免重复实例 */
const isAssistantPage = computed(
  () =>
    route.name === 'assistant' ||
    route.name === 'assistant-conversation' ||
    route.name === 'project-assistant',
)
const isReaderPage = computed(() => route.name === 'literature-read')
const visible = computed(() => !isAssistantPage.value && assistant.mode !== 'closed')
const overlayOpen = ref(false)
let lastFocused: HTMLElement | null = null

/** 全局快捷键：任意页面 Alt+A 控制抽屉；科研助手页聚焦页面输入框 */
function handleGlobalKeydown(event: KeyboardEvent): void {
  if (event.repeat) {
    return
  }
  if (event.key === 'Escape') {
    if (!visible.value) {
      return
    }
    if (assistant.mode === 'window') {
      event.preventDefault()
      assistant.collapse()
      return
    }
    if (assistant.mode === 'drawer') {
      event.preventDefault()
      assistant.close()
    }
    return
  }
  if (!matchesShortcut(event, 'reader.toggleAssistant')) {
    return
  }
  if (isEditableTarget(event.target) && !isAssistantPage.value) {
    return
  }
  event.preventDefault()
  if (isAssistantPage.value) {
    assistant.requestFocus()
    return
  }
  if (assistant.mode === 'closed') {
    if (!isReaderPage.value) {
      assistant.openDrawer({ clearPaper: true })
    } else {
      assistant.openDrawer()
    }
    return
  }
  assistant.toggleDrawer()
}

watch(
  () => assistant.mode,
  (mode, previous) => {
    if (previous === 'closed' && mode !== 'closed') {
      lastFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null
      overlayOpen.value = true
    } else if (mode === 'closed') {
      overlayOpen.value = false
      if (lastFocused && document.contains(lastFocused)) {
        lastFocused.focus({ preventScroll: true })
      }
      lastFocused = null
    }
  },
)

watch(
  () => route.fullPath,
  () => {
    if (isAssistantPage.value && assistant.mode !== 'closed') {
      assistant.close()
    }
  },
)

onMounted(() => {
  window.addEventListener('keydown', handleGlobalKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleGlobalKeydown)
})
</script>

<template>
  <Teleport to="body">
    <div
      v-if="visible && assistant.mode === 'drawer'"
      class="assistant-drawer-layer"
      role="dialog"
      aria-label="统一 AI 助手抽屉"
    >
      <aside class="assistant-drawer">
        <ChatWorkspace
          mode="drawer"
          :project-id="assistant.context.projectId ?? undefined"
          :paper-id="assistant.context.paperId ?? undefined"
          :page-number="assistant.context.pageNumber"
          :selected-text="assistant.context.selectionText"
        />
      </aside>
    </div>

    <div
      v-if="visible && assistant.mode === 'window' && overlayOpen"
      class="assistant-window-layer"
      role="dialog"
      aria-modal="true"
      aria-label="统一 AI 助手主窗口"
    >
      <section class="assistant-window">
        <ChatWorkspace
          mode="window"
          :project-id="assistant.context.projectId ?? undefined"
          :paper-id="assistant.context.paperId ?? undefined"
          :page-number="assistant.context.pageNumber"
          :selected-text="assistant.context.selectionText"
        />
      </section>
    </div>
  </Teleport>
</template>

<style scoped>
.assistant-drawer-layer {
  position: fixed;
  inset: 0;
  z-index: 2000;
  pointer-events: none;
}

.assistant-drawer {
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-direction: column;
  width: min(480px, 100vw);
  overflow: hidden;
  pointer-events: auto;
  background-color: var(--color-bg-surface);
  border-left: 1px solid var(--color-border);
  box-shadow: -18px 0 48px rgba(20, 32, 28, 0.16);
}

.assistant-window-layer {
  position: fixed;
  inset: 0;
  z-index: 2100;
  display: flex;
  padding: 24px;
  background-color: rgba(18, 28, 24, 0.42);
  backdrop-filter: blur(2px);
}

.assistant-window {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: 0 24px 72px rgba(12, 24, 20, 0.28);
}

@media (max-width: 768px) {
  .assistant-window-layer {
    padding: 0;
  }

  .assistant-window {
    border: none;
    border-radius: 0;
  }
}
</style>
