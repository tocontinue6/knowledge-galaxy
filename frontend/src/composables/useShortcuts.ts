import { reactive } from 'vue'

/** 可配置的快捷键动作：新增动作时在此登记，设置页会自动渲染对应配置项 */
export type ShortcutActionId =
  | 'reader.toggleAssistant'
  | 'reader.toggleOutline'
  | 'graph.toggleDetailPanel'

export interface ShortcutActionMeta {
  id: ShortcutActionId
  label: string
  description: string
  /** 默认组合键，序列化格式为 Ctrl+Alt+Key */
  defaultKeys: string
  /** 生效页面分组，设置页按分组展示 */
  group: 'reader' | 'graph'
}

export interface ShortcutBinding {
  keys: string
  enabled: boolean
}

export interface ShortcutSettings {
  /** 总开关：关闭后所有快捷键都不生效 */
  enabled: boolean
  bindings: Record<ShortcutActionId, ShortcutBinding>
}

export const SHORTCUT_ACTIONS: ShortcutActionMeta[] = [
  {
    id: 'reader.toggleAssistant',
    label: '打开 / 关闭 AI 助手',
    description: '在任意页面打开统一 AI 助手抽屉；主窗口打开时收起回抽屉，科研助手页聚焦输入框',
    defaultKeys: 'Alt+A',
    group: 'reader',
  },
  {
    id: 'reader.toggleOutline',
    label: '打开 / 关闭文献目录',
    description: '在文献阅读页切换左侧目录面板，便于快速跳转章节',
    defaultKeys: 'Alt+O',
    group: 'reader',
  },
  {
    id: 'graph.toggleDetailPanel',
    label: '打开 / 关闭详情面板',
    description: '在单篇论文知识图谱页切换右侧详情面板显示，便于查看完整画布',
    defaultKeys: 'Alt+P',
    group: 'graph',
  },
]

/** 快捷键配置按浏览器本地保存，与 AI 助手浮窗位置等偏好保持一致 */
const STORAGE_KEY = 'kg.shortcuts.settings.v1'

const MODIFIER_KEYS = new Set(['Control', 'Alt', 'Shift', 'Meta'])

/** 浏览器或系统已占用的组合，录制时直接拒绝，避免配置后无法触发 */
const RESERVED_SHORTCUTS = new Set([
  'Ctrl+W',
  'Ctrl+Shift+W',
  'Ctrl+T',
  'Ctrl+Shift+T',
  'Ctrl+N',
  'Ctrl+Shift+N',
  'Ctrl+R',
  'Ctrl+Shift+R',
  'Ctrl+P',
  'Ctrl+S',
  'Ctrl+F',
  'Ctrl+L',
  'Ctrl+D',
  'Ctrl+H',
  'Ctrl+J',
  'Ctrl+Shift+J',
  'Ctrl+U',
  'Ctrl+Tab',
  'Ctrl+Shift+Tab',
  'F5',
  'Alt+Tab',
  'Alt+F4',
  'Alt+Left',
  'Alt+Right',
  'Alt+D',
  'Alt+E',
  'Alt+F',
  'Meta+Q',
  'Meta+W',
  'Meta+T',
  'Meta+N',
  'Meta+R',
])

/** 按键展示名：Meta 在 Windows 下显示为 Win，方向键用箭头 */
const KEY_LABELS: Record<string, string> = {
  Ctrl: 'Ctrl',
  Alt: 'Alt',
  Shift: 'Shift',
  Meta: 'Win',
  Space: 'Space',
  Esc: 'Esc',
  Up: '↑',
  Down: '↓',
  Left: '←',
  Right: '→',
}

/** 特殊键统一命名，保证序列化后的组合键可比较 */
const NAMED_KEYS: Record<string, string> = {
  ' ': 'Space',
  Escape: 'Esc',
  ArrowUp: 'Up',
  ArrowDown: 'Down',
  ArrowLeft: 'Left',
  ArrowRight: 'Right',
  PageUp: 'PageUp',
  PageDown: 'PageDown',
  Enter: 'Enter',
  Backspace: 'Backspace',
  Delete: 'Delete',
  Tab: 'Tab',
  Home: 'Home',
  End: 'End',
  '+': 'Plus',
}

function defaultBindings(): Record<ShortcutActionId, ShortcutBinding> {
  const bindings = {} as Record<ShortcutActionId, ShortcutBinding>
  for (const action of SHORTCUT_ACTIONS) {
    bindings[action.id] = { keys: action.defaultKeys, enabled: true }
  }
  return bindings
}

export function defaultShortcutSettings(): ShortcutSettings {
  return { enabled: true, bindings: defaultBindings() }
}

/** 校验组合键：需包含命令修饰键（功能键除外），且不能是浏览器保留组合 */
export function shortcutError(keys: string): string {
  if (!keys) {
    return '请按下包含字母、数字或功能键的组合键'
  }
  const parts = keys.split('+')
  const mainKey = parts[parts.length - 1] ?? ''
  const hasCommandModifier = parts.some((part) => part === 'Ctrl' || part === 'Alt' || part === 'Meta')
  if (!hasCommandModifier && !/^F\d{1,2}$/.test(mainKey)) {
    return '请至少包含 Ctrl、Alt 或 Win 修饰键'
  }
  if (RESERVED_SHORTCUTS.has(keys)) {
    return '该组合已被浏览器或系统占用，请换一个'
  }
  return ''
}

function normalizeKey(event: KeyboardEvent): string {
  if (NAMED_KEYS[event.key]) {
    return NAMED_KEYS[event.key]
  }
  if (/^F\d{1,2}$/.test(event.key)) {
    return event.key
  }
  // 字母统一大写，避免大小写与 CapsLock 影响匹配
  if (/^[a-z]$/i.test(event.key)) {
    return event.key.toUpperCase()
  }
  if (event.key.length === 1) {
    return event.key
  }
  return ''
}

/** 把键盘事件序列化为 Ctrl+Alt+Key 形式，只按下修饰键时返回空串 */
export function eventToShortcut(event: KeyboardEvent): string {
  if (MODIFIER_KEYS.has(event.key)) {
    return ''
  }
  const key = normalizeKey(event)
  if (!key) {
    return ''
  }
  const parts: string[] = []
  if (event.ctrlKey) {
    parts.push('Ctrl')
  }
  if (event.altKey) {
    parts.push('Alt')
  }
  if (event.shiftKey) {
    parts.push('Shift')
  }
  if (event.metaKey) {
    parts.push('Meta')
  }
  parts.push(key)
  return parts.join('+')
}

export function formatShortcutKeys(keys: string): string {
  return keys
    .split('+')
    .map((part) => KEY_LABELS[part] ?? part)
    .join(' + ')
}

/** 查找与目标动作重复的组合键，用于录制时的冲突提示 */
export function findShortcutConflict(
  keys: string,
  actionId: ShortcutActionId,
): ShortcutActionMeta | null {
  return (
    SHORTCUT_ACTIONS.find(
      (action) => action.id !== actionId && shortcutSettings.bindings[action.id]?.keys === keys,
    ) ?? null
  )
}

/** 输入框、文本域与可编辑区域内的按键不触发页面快捷键 */
export function isEditableTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) {
    return false
  }
  if (target.isContentEditable) {
    return true
  }
  const tag = target.tagName
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT'
}

function readStoredSettings(): ShortcutSettings {
  const settings = defaultShortcutSettings()
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY)
    if (!raw) {
      return settings
    }
    const parsed = JSON.parse(raw) as Partial<ShortcutSettings> | null
    if (!parsed || typeof parsed !== 'object') {
      return settings
    }
    if (typeof parsed.enabled === 'boolean') {
      settings.enabled = parsed.enabled
    }
    for (const action of SHORTCUT_ACTIONS) {
      const stored = parsed.bindings?.[action.id]
      if (!stored || typeof stored.keys !== 'string' || !stored.keys) {
        continue
      }
      // 本地配置损坏或被手改成非法组合时回落到默认值
      if (!shortcutError(stored.keys)) {
        settings.bindings[action.id] = {
          keys: stored.keys,
          enabled: stored.enabled !== false,
        }
      }
    }
  } catch {
    // 本地存储不可用或内容损坏时使用默认配置
  }
  return settings
}

/** 模块级单例：设置页修改后，阅读页无需刷新即可生效 */
export const shortcutSettings = reactive<ShortcutSettings>(readStoredSettings())

export function persistShortcutSettings(): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(shortcutSettings))
  } catch {
    // 无法写入本地存储时忽略，当前会话内配置依然生效
  }
}

export function setShortcutsEnabled(enabled: boolean): void {
  shortcutSettings.enabled = enabled
  persistShortcutSettings()
}

export function updateShortcutBinding(
  actionId: ShortcutActionId,
  patch: Partial<ShortcutBinding>,
): void {
  const binding = shortcutSettings.bindings[actionId]
  if (!binding) {
    return
  }
  Object.assign(binding, patch)
  persistShortcutSettings()
}

export function resetShortcutBinding(actionId: ShortcutActionId): void {
  const meta = SHORTCUT_ACTIONS.find((action) => action.id === actionId)
  if (!meta) {
    return
  }
  updateShortcutBinding(actionId, { keys: meta.defaultKeys, enabled: true })
}

export function resetShortcutSettings(): void {
  const defaults = defaultShortcutSettings()
  shortcutSettings.enabled = defaults.enabled
  for (const action of SHORTCUT_ACTIONS) {
    Object.assign(shortcutSettings.bindings[action.id], defaults.bindings[action.id])
  }
  persistShortcutSettings()
}

/** 判断键盘事件是否命中指定动作：总开关与单条开关都开启才算命中 */
export function matchesShortcut(event: KeyboardEvent, actionId: ShortcutActionId): boolean {
  if (!shortcutSettings.enabled) {
    return false
  }
  const binding = shortcutSettings.bindings[actionId]
  if (!binding || !binding.enabled || !binding.keys) {
    return false
  }
  return eventToShortcut(event) === binding.keys
}
