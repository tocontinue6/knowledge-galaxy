<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import ChatWorkspace from '@/views/assistant/components/ChatWorkspace.vue'
import { useAssistantStore } from '@/stores/assistant'
import { isEditableTarget, matchesShortcut } from '@/composables/useShortcuts'

const route = useRoute()
const assistant = useAssistantStore()

interface DrawerFrame {
  x: number
  y: number
  width: number
  height: number
}

interface InteractionState {
  type: 'drag' | 'resize'
  direction: string
  startX: number
  startY: number
  startFrame: DrawerFrame
}

const DRAWER_MARGIN = 8
const MIN_DRAWER_WIDTH = 340
const MIN_DRAWER_HEIGHT = 420
const drawerRef = ref<HTMLElement | null>(null)
const drawerFrame = reactive<DrawerFrame>({ x: 24, y: 24, width: 480, height: 720 })
const interactionType = ref<'drag' | 'resize' | null>(null)
let interactionState: InteractionState | null = null

const drawerStyle = computed(() => ({
  left: `${drawerFrame.x}px`,
  top: `${drawerFrame.y}px`,
  width: `${drawerFrame.width}px`,
  height: `${drawerFrame.height}px`,
}))

function clampDrawerFrame(frame: DrawerFrame): DrawerFrame {
  const viewportWidth = window.innerWidth
  const viewportHeight = window.innerHeight
  const maxWidth = Math.max(280, viewportWidth - DRAWER_MARGIN * 2)
  const maxHeight = Math.max(320, viewportHeight - DRAWER_MARGIN * 2)
  const width = Math.min(Math.max(frame.width, Math.min(MIN_DRAWER_WIDTH, maxWidth)), maxWidth)
  const height = Math.min(Math.max(frame.height, Math.min(MIN_DRAWER_HEIGHT, maxHeight)), maxHeight)
  const x = Math.min(Math.max(frame.x, DRAWER_MARGIN), Math.max(DRAWER_MARGIN, viewportWidth - width - DRAWER_MARGIN))
  const y = Math.min(Math.max(frame.y, DRAWER_MARGIN), Math.max(DRAWER_MARGIN, viewportHeight - height - DRAWER_MARGIN))
  return { x, y, width, height }
}

function resetDrawerFrame(): void {
  if (typeof window === 'undefined') {
    return
  }
  const viewportWidth = window.innerWidth
  const viewportHeight = window.innerHeight
  const width = Math.min(480, viewportWidth - 32)
  const height = Math.min(720, viewportHeight - 40)
  const x = Math.max(16, viewportWidth - width - 24)
  const y = Math.max(20, Math.round((viewportHeight - height) / 2))
  Object.assign(drawerFrame, clampDrawerFrame({ x, y, width, height }))
}

function resizeCursorOf(direction: string): string {
  if (direction === 'e' || direction === 'w') {
    return 'ew-resize'
  }
  if (direction === 's') {
    return 'ns-resize'
  }
  if (direction === 'sw') {
    return 'nesw-resize'
  }
  return 'nwse-resize'
}

function isInteractiveTarget(target: EventTarget | null): boolean {
  return (
    target instanceof HTMLElement &&
    Boolean(
      target.closest(
        'button, a, input, textarea, select, [role="button"], [contenteditable="true"], .el-button, .el-dropdown, .el-select',
      ),
    )
  )
}

function handleDrawerPointerDown(event: PointerEvent): void {
  if (event.pointerType === 'mouse' && event.button !== 0) {
    return
  }
  if (window.innerWidth <= 768 || !drawerRef.value) {
    return
  }
  const target = event.target instanceof HTMLElement ? event.target : null
  if (!target) {
    return
  }
  const resizeHandle = target.closest<HTMLElement>('[data-resize]')
  if (!resizeHandle && (!target.closest('.chat-header') || isInteractiveTarget(event.target))) {
    return
  }
  event.preventDefault()
  interactionState = {
    type: resizeHandle ? 'resize' : 'drag',
    direction: resizeHandle?.dataset.resize ?? '',
    startX: event.clientX,
    startY: event.clientY,
    startFrame: { ...drawerFrame },
  }
  interactionType.value = interactionState.type
  document.body.style.userSelect = 'none'
  document.body.style.cursor = interactionState.type === 'drag' ? 'grabbing' : resizeCursorOf(interactionState.direction)
  window.addEventListener('pointermove', handleDrawerPointerMove)
  window.addEventListener('pointerup', handleDrawerPointerUp)
  window.addEventListener('pointercancel', handleDrawerPointerUp)
}

function handleDrawerPointerMove(event: PointerEvent): void {
  const state = interactionState
  if (!state) {
    return
  }
  const dx = event.clientX - state.startX
  const dy = event.clientY - state.startY
  const viewportWidth = window.innerWidth
  const viewportHeight = window.innerHeight
  const start = state.startFrame
  if (state.type === 'drag') {
    Object.assign(drawerFrame, clampDrawerFrame({
      x: start.x + dx,
      y: start.y + dy,
      width: start.width,
      height: start.height,
    }))
    return
  }
  let { x, y, width, height } = start
  if (state.direction.includes('e')) {
    width = Math.min(Math.max(start.width + dx, MIN_DRAWER_WIDTH), viewportWidth - DRAWER_MARGIN - x)
  }
  if (state.direction.includes('w')) {
    const rightEdge = start.x + start.width
    width = Math.min(Math.max(start.width - dx, MIN_DRAWER_WIDTH), rightEdge - DRAWER_MARGIN)
    x = rightEdge - width
  }
  if (state.direction.includes('s')) {
    height = Math.min(Math.max(start.height + dy, MIN_DRAWER_HEIGHT), viewportHeight - DRAWER_MARGIN - y)
  }
  Object.assign(drawerFrame, clampDrawerFrame({ x, y, width, height }))
}

function handleDrawerPointerUp(): void {
  interactionState = null
  interactionType.value = null
  document.body.style.userSelect = ''
  document.body.style.cursor = ''
  window.removeEventListener('pointermove', handleDrawerPointerMove)
  window.removeEventListener('pointerup', handleDrawerPointerUp)
  window.removeEventListener('pointercancel', handleDrawerPointerUp)
}

function handleViewportResize(): void {
  if (assistant.mode === 'drawer') {
    Object.assign(drawerFrame, clampDrawerFrame({ ...drawerFrame }))
  }
}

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
  () => assistant.mode,
  (mode, previous) => {
    if (mode === 'drawer' && previous !== 'drawer') {
      resetDrawerFrame()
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
  window.addEventListener('resize', handleViewportResize)
  if (assistant.mode === 'drawer') {
    resetDrawerFrame()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleGlobalKeydown)
  window.removeEventListener('resize', handleViewportResize)
  handleDrawerPointerUp()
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
      <aside
        ref="drawerRef"
        class="assistant-drawer"
        :class="{
          'is-dragging': interactionType === 'drag',
          'is-resizing': interactionType === 'resize',
        }"
        :style="drawerStyle"
        @pointerdown="handleDrawerPointerDown"
      >
        <ChatWorkspace
          mode="drawer"
          :project-id="assistant.context.projectId ?? undefined"
          :paper-id="assistant.context.paperId ?? undefined"
          :page-number="assistant.context.pageNumber"
          :selected-text="assistant.context.selectionText"
        />
        <span class="drawer-resize-handle is-left" data-resize="w" aria-hidden="true"></span>
        <span class="drawer-resize-handle is-right" data-resize="e" aria-hidden="true"></span>
        <span class="drawer-resize-handle is-bottom" data-resize="s" aria-hidden="true"></span>
        <span class="drawer-resize-corner" data-resize="se" title="拖动调整窗口大小" aria-hidden="true"></span>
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
  display: flex;
  flex-direction: column;
  overflow: hidden;
  pointer-events: auto;
  background-color: var(--color-ai-soft);
  border: 1px solid var(--color-ai-border);
  border-radius: 14px;
  box-shadow:
    0 20px 56px rgba(41, 53, 72, 0.18),
    0 2px 8px rgba(41, 53, 72, 0.06);
  animation: drawer-window-in 180ms var(--ease-out, ease-out);
}

@keyframes drawer-window-in {
  from {
    opacity: 0;
    transform: translateY(6px) scale(0.985);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.assistant-drawer :deep(.chat-header) {
  cursor: grab;
  user-select: none;
  touch-action: none;
}

.assistant-drawer :deep(.chat-header button),
.assistant-drawer :deep(.chat-header .el-button),
.assistant-drawer :deep(.chat-header .el-dropdown) {
  cursor: pointer;
}

.assistant-drawer.is-dragging :deep(.chat-header) {
  cursor: grabbing;
}

.drawer-resize-handle {
  position: absolute;
  z-index: 5;
  touch-action: none;
}

.drawer-resize-handle.is-left,
.drawer-resize-handle.is-right {
  top: 12px;
  bottom: 12px;
  width: 6px;
  cursor: ew-resize;
}

.drawer-resize-handle.is-left {
  left: 0;
}

.drawer-resize-handle.is-right {
  right: 0;
}

.drawer-resize-handle.is-bottom {
  right: 12px;
  bottom: 0;
  left: 12px;
  height: 6px;
  cursor: ns-resize;
}

.drawer-resize-corner {
  position: absolute;
  right: 2px;
  bottom: 2px;
  z-index: 6;
  display: flex;
  align-items: flex-end;
  justify-content: flex-end;
  width: 16px;
  height: 16px;
  padding: 3px;
  color: var(--color-text-tertiary);
  cursor: nwse-resize;
  touch-action: none;
}

.drawer-resize-corner::after {
  width: 8px;
  height: 8px;
  content: '';
  border-right: 1.5px solid currentcolor;
  border-bottom: 1.5px solid currentcolor;
  border-radius: 0 0 2px 0;
  opacity: 0.75;
}

.assistant-window-layer {
  position: fixed;
  inset: 0;
  z-index: 2100;
  display: flex;
  padding: 24px;
  background-color: rgba(41, 53, 72, 0.32);
  backdrop-filter: blur(4px);
}

.assistant-window {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}

@media (max-width: 768px) {
  .assistant-drawer {
    top: 0 !important;
    left: 0 !important;
    width: 100vw !important;
    height: 100vh !important;
    border: none;
    border-radius: 0;
  }

  .drawer-resize-handle,
  .drawer-resize-corner {
    display: none;
  }

  .assistant-window-layer {
    padding: 0;
  }

  .assistant-window {
    border: none;
    border-radius: 0;
  }
}
</style>
