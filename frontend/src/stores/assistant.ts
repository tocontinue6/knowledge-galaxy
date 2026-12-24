import { reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { importReaderHistory } from '@/api/conversation'
import type { SelectionContext } from '@/types/assistant'

/** 统一 AI 助手展示形态：关闭 / 右侧抽屉 / 页内主窗口（/assistant 页面独立） */
export type AssistantMode = 'closed' | 'drawer' | 'window'

export interface AssistantContext {
  projectId: number | null
  paperId: number | null
  paperTitle: string
  pageNumber: number
  selectionText: string
  selectionPageFrom: number | null
  selectionPageTo: number | null
  /** 上下文是否来自阅读器；离开阅读页时用于清理论文与选区 */
  fromReader: boolean
}

export interface ReaderAssistantContext {
  projectId?: number | null
  paperId: number
  paperTitle?: string
  pageNumber?: number
  selectionText?: string
  selectionPageFrom?: number | null
  selectionPageTo?: number | null
}

const READER_CHAT_STORAGE_PREFIX = 'kg.reader.ai.chat.'
const MAX_IMPORT_MESSAGES = 40
const MAX_IMPORT_CONTENT = 8000

function emptyContext(): AssistantContext {
  return {
    projectId: null,
    paperId: null,
    paperTitle: '',
    pageNumber: 1,
    selectionText: '',
    selectionPageFrom: null,
    selectionPageTo: null,
    fromReader: false,
  }
}

interface LegacyReaderMessage {
  role?: unknown
  text?: unknown
  status?: unknown
  context?: {
    quote?: unknown
    pageNumber?: unknown
  }
}

/**
 * 统一 AI 助手状态：收敛抽屉/主窗口的开关、阅读器上下文、草稿与本地历史迁移标记。
 * 会话消息与运行订阅仍由工作区组件持有；同一时刻只渲染一个工作区实例。
 */
export const useAssistantStore = defineStore('assistant', () => {
  const mode = ref<AssistantMode>('closed')
  const context = reactive<AssistantContext>(emptyContext())
  /** 跨形态保留的输入草稿，抽屉展开为主窗口时不丢失 */
  const draft = ref('')
  /** 聚焦输入框的递增信号：快捷键或选区提问触发 */
  const focusTick = ref(0)
  const migratedPapers = new Set<number>()
  const migrationWarned = ref(false)

  function setContext(patch: Partial<AssistantContext>): void {
    Object.assign(context, patch)
  }

  /** 阅读器上下文变化时同步到 store，抽屉已打开时即时生效 */
  function updateReaderContext(next: ReaderAssistantContext): void {
    setContext({
      projectId: next.projectId ?? null,
      paperId: next.paperId,
      paperTitle: next.paperTitle ?? '',
      pageNumber: next.pageNumber ?? 1,
      selectionText: next.selectionText ?? '',
      selectionPageFrom: next.selectionPageFrom ?? next.pageNumber ?? null,
      selectionPageTo: next.selectionPageTo ?? next.pageNumber ?? null,
      fromReader: true,
    })
  }

  function clearPaperContext(): void {
    setContext({
      projectId: null,
      paperId: null,
      paperTitle: '',
      pageNumber: 1,
      selectionText: '',
      selectionPageFrom: null,
      selectionPageTo: null,
      fromReader: false,
    })
  }

  function openDrawer(options: { clearPaper?: boolean } = {}): void {
    if (options.clearPaper) {
      clearPaperContext()
    }
    mode.value = 'drawer'
    focusTick.value += 1
  }

  /** 阅读器打开统一抽屉：携带项目、论文、页码与选区 */
  function openReaderDrawer(next: ReaderAssistantContext): void {
    updateReaderContext(next)
    mode.value = 'drawer'
    focusTick.value += 1
  }

  function expand(): void {
    mode.value = 'window'
    focusTick.value += 1
  }

  function collapse(): void {
    mode.value = 'drawer'
    focusTick.value += 1
  }

  function close(): void {
    mode.value = 'closed'
  }

  /** Alt+A：关闭时打开抽屉；抽屉时关闭；主窗口时先收起回抽屉 */
  function toggleDrawer(): void {
    if (mode.value === 'closed') {
      openDrawer()
    } else if (mode.value === 'window') {
      collapse()
    } else {
      close()
    }
  }

  function requestFocus(): void {
    focusTick.value += 1
  }

  /** 当前阅读器选区上下文，无选区时返回 null */
  function currentSelection(): SelectionContext | null {
    const text = context.selectionText.trim()
    if (!text) {
      return null
    }
    const page = context.pageNumber || 1
    return {
      text,
      pageFrom: context.selectionPageFrom ?? page,
      pageTo: context.selectionPageTo ?? page,
    }
  }

  /**
   * 旧阅读器本地历史迁移：读取 kg.reader.ai.chat.{paperId} 并导入为后端论文会话。
   * 成功或已存在后删除本地旧键；失败保留本地数据，仅提示一次。返回失败文案，成功返回空串。
   */
  async function migrateLegacyReaderHistory(
    paperId: number,
    projectId: number | null,
  ): Promise<string> {
    if (!paperId || migratedPapers.has(paperId)) {
      return ''
    }
    migratedPapers.add(paperId)
    const storageKey = `${READER_CHAT_STORAGE_PREFIX}${paperId}`
    let raw = ''
    try {
      raw = window.localStorage.getItem(storageKey) ?? ''
    } catch {
      return ''
    }
    if (!raw) {
      return ''
    }
    let parsed: unknown
    try {
      parsed = JSON.parse(raw)
    } catch {
      return warnMigrationOnce()
    }
    if (!Array.isArray(parsed)) {
      return warnMigrationOnce()
    }
    const messages: Array<{
      role: 'USER' | 'ASSISTANT'
      content: string
      context?: SelectionContext | null
    }> = []
    for (const item of parsed as LegacyReaderMessage[]) {
      if (!item || typeof item !== 'object' || item.status === 'LOADING') {
        continue
      }
      if (item.role !== 'USER' && item.role !== 'ASSISTANT') {
        continue
      }
      if (typeof item.text !== 'string' || !item.text.trim()) {
        continue
      }
      const content = item.text.trim().slice(0, MAX_IMPORT_CONTENT)
      let selection: SelectionContext | null = null
      if (item.role === 'USER' && item.context && typeof item.context.quote === 'string') {
        const quote = item.context.quote.trim().slice(0, 4000)
        if (quote) {
          const page =
            typeof item.context.pageNumber === 'number' && item.context.pageNumber > 0
              ? Math.trunc(item.context.pageNumber)
              : null
          selection = { text: quote, pageFrom: page, pageTo: page }
        }
      }
      messages.push({ role: item.role, content, context: selection })
    }
    const trimmed = messages.slice(-MAX_IMPORT_MESSAGES)
    if (trimmed.length === 0) {
      return warnMigrationOnce()
    }
    try {
      await importReaderHistory({
        paperId,
        projectId,
        sourceKey: `reader-local:${paperId}`,
        title: '阅读器历史对话',
        messages: trimmed,
      })
      try {
        window.localStorage.removeItem(storageKey)
      } catch {
        // 删除本地键失败不影响后端迁移结果
      }
      return ''
    } catch {
      migratedPapers.delete(paperId)
      return warnMigrationOnce()
    }
  }

  function warnMigrationOnce(): string {
    if (migrationWarned.value) {
      return ''
    }
    migrationWarned.value = true
    return '历史记录迁移失败，可稍后重试'
  }

  return {
    mode,
    context,
    draft,
    focusTick,
    setContext,
    updateReaderContext,
    clearPaperContext,
    openDrawer,
    openReaderDrawer,
    expand,
    collapse,
    close,
    toggleDrawer,
    requestFocus,
    currentSelection,
    migrateLegacyReaderHistory,
  }
})
