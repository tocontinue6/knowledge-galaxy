<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import {
  SHORTCUT_ACTIONS,
  eventToShortcut,
  findShortcutConflict,
  formatShortcutKeys,
  resetShortcutBinding,
  resetShortcutSettings,
  setShortcutsEnabled,
  shortcutError,
  shortcutSettings,
  updateShortcutBinding,
} from '@/composables/useShortcuts'
import type { ShortcutActionId } from '@/composables/useShortcuts'

/** 正在录制新组合键的动作，为空表示未录制 */
const recordingActionId = ref<ShortcutActionId | null>(null)

/** 列表按生效页面分组，由动作定义与当前配置组合，修改后自动刷新 */
const shortcutGroups = computed(() => {
  const buildRows = (group: 'reader' | 'graph') =>
    SHORTCUT_ACTIONS.filter((action) => action.group === group).map((action) => {
      const binding = shortcutSettings.bindings[action.id]
      return {
        ...action,
        enabled: binding.enabled,
        tokens: formatShortcutKeys(binding.keys).split(' + '),
      }
    })
  return [
    { id: 'reader', title: '阅读页快捷键', rows: buildRows('reader') },
    { id: 'graph', title: '知识图谱快捷键', rows: buildRows('graph') },
  ].filter((group) => group.rows.length > 0)
})

function handleEnabledChange(value: boolean | string | number): void {
  setShortcutsEnabled(Boolean(value))
  if (!shortcutSettings.enabled) {
    recordingActionId.value = null
  }
}

function handleBindingEnabled(actionId: ShortcutActionId, value: boolean | string | number): void {
  updateShortcutBinding(actionId, { enabled: Boolean(value) })
}

function toggleRecording(actionId: ShortcutActionId): void {
  recordingActionId.value = recordingActionId.value === actionId ? null : actionId
}

/** 录制期间独占键盘：Esc 取消，只按下修饰键时继续等待 */
function handleRecordingKeydown(event: KeyboardEvent): void {
  if (!recordingActionId.value) {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  if (event.key === 'Escape') {
    recordingActionId.value = null
    return
  }
  const keys = eventToShortcut(event)
  if (!keys) {
    return
  }
  const error = shortcutError(keys)
  if (error) {
    ElMessage.warning(error)
    return
  }
  const conflict = findShortcutConflict(keys, recordingActionId.value)
  if (conflict) {
    ElMessage.warning(`与「${conflict.label}」重复，请换一个组合`)
    return
  }
  updateShortcutBinding(recordingActionId.value, { keys })
  ElMessage.success(`快捷键已设为 ${formatShortcutKeys(keys)}`)
  recordingActionId.value = null
}

watch(recordingActionId, (current) => {
  if (current) {
    window.addEventListener('keydown', handleRecordingKeydown, true)
    return
  }
  window.removeEventListener('keydown', handleRecordingKeydown, true)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleRecordingKeydown, true)
})

function handleResetBinding(actionId: ShortcutActionId): void {
  resetShortcutBinding(actionId)
  ElMessage.success('已恢复该动作的默认快捷键')
}

async function handleResetAll(): Promise<void> {
  try {
    await ElMessageBox.confirm('将恢复默认快捷键并重新开启总开关，是否继续？', '恢复默认', {
      type: 'warning',
      confirmButtonText: '恢复默认',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  resetShortcutSettings()
  recordingActionId.value = null
  ElMessage.success('已恢复默认快捷键设置')
}
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <h2 class="page-title">快捷键</h2>
      <p class="page-desc">
        按自己的使用习惯开启快捷键并自定义组合键；配置保存在当前浏览器，不影响其他设备。
      </p>
    </header>

    <el-card shadow="never" class="settings-card">
      <template #header>
        <div class="card-header">
          <span>快捷键总开关</span>
          <el-switch
            :model-value="shortcutSettings.enabled"
            @update:model-value="handleEnabledChange"
          />
        </div>
      </template>
      <div class="enable-row">
        <p class="card-hint">
          {{
            shortcutSettings.enabled
              ? '已开启：下列组合键在对应页面生效。'
              : '已关闭：所有快捷键都不生效，已配置的组合会保留。'
          }}
        </p>
        <el-button size="small" @click="handleResetAll">恢复默认</el-button>
      </div>
    </el-card>

    <el-card
      v-for="(group, groupIndex) in shortcutGroups"
      :key="group.id"
      shadow="never"
      class="settings-card shortcut-card"
    >
      <template #header>{{ group.title }}</template>
      <el-alert
        v-if="groupIndex === 0 && !shortcutSettings.enabled"
        class="off-alert"
        title="快捷键总开关已关闭，以下配置暂不生效"
        type="warning"
        :closable="false"
        show-icon
      />

      <ul class="shortcut-list">
        <li
          v-for="row in group.rows"
          :key="row.id"
          class="shortcut-item"
          :class="{ 'is-recording': recordingActionId === row.id, 'is-disabled': !row.enabled }"
        >
          <div class="shortcut-info">
            <p class="shortcut-label">{{ row.label }}</p>
            <p class="shortcut-desc">{{ row.description }}</p>
          </div>

          <div class="shortcut-keys">
            <span v-if="recordingActionId === row.id" class="recording-tip">
              请按下新的组合键，Esc 取消
            </span>
            <template v-else>
              <template v-for="(token, index) in row.tokens" :key="`${row.id}-${index}`">
                <span v-if="index > 0" class="key-sep">+</span>
                <kbd class="key">{{ token }}</kbd>
              </template>
            </template>
          </div>

          <div class="shortcut-actions">
            <el-switch
              :model-value="row.enabled"
              size="small"
              inline-prompt
              active-text="开"
              inactive-text="关"
              @update:model-value="handleBindingEnabled(row.id, $event)"
            />
            <el-button
              size="small"
              :type="recordingActionId === row.id ? 'primary' : 'default'"
              @click="toggleRecording(row.id)"
            >
              {{ recordingActionId === row.id ? '取消录制' : '修改' }}
            </el-button>
            <el-button size="small" link type="primary" @click="handleResetBinding(row.id)">
              默认
            </el-button>
          </div>
        </li>
      </ul>
    </el-card>

    <p class="footnote">
      快捷键仅在对应页面生效；在输入框、文本域或可编辑区域中不会触发。若某个组合在浏览器中无响应，可能已被浏览器或系统占用，请更换。
    </p>
  </section>
</template>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.settings-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.enable-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.off-alert {
  margin-bottom: var(--space-3);
}

.shortcut-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.shortcut-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-2);
  border-bottom: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition: background-color 0.15s ease;
}

.shortcut-item:last-child {
  border-bottom: none;
}

.shortcut-item.is-recording {
  background-color: var(--color-bg-page);
}

.shortcut-item.is-disabled .shortcut-label,
.shortcut-item.is-disabled .shortcut-desc {
  opacity: 0.6;
}

.shortcut-info {
  flex: 1;
  min-width: 220px;
}

.shortcut-label {
  margin: 0 0 4px;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.shortcut-desc {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-tertiary);
}

.shortcut-keys {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  min-width: 180px;
}

.key {
  padding: 2px 8px;
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-bottom-width: 2px;
  border-radius: var(--radius-sm);
}

.key-sep {
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.recording-tip {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.shortcut-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-left: auto;
}

.footnote {
  margin: 0 2px;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-tertiary);
}
</style>
