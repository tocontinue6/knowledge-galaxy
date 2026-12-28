<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useSessionStore } from '@/stores/session'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelProfile } from '@/types/modelProfile'
import type { ModelCatalogItem } from '@/types/modelCatalog'
import { multiplierOf } from '@/types/modelCatalog'
import type { ModelStatusItem } from '@/types/observability'

/**
 * 输入区模型快速切换面板：对齐市场常见 Agent 的分组式模型面板。
 * 平台模型与自有模型分组展示，支持搜索、最近使用、健康状态、
 * 键盘上下选择/Enter 确认/Esc 关闭，以及悬停快捷操作。
 */
interface Props {
  modelValue: number
  profiles: ModelProfile[]
  loading?: boolean
  /** 演示模式：开启时所有调用强制离线 Mock */
  demoMode?: boolean
  /** 档案加载失败提示；为空表示无错误 */
  error?: string
  /** 平台模型目录：用于展示倍率与免费标签 */
  catalog?: ModelCatalogItem[]
  /** 用户最近 24h 模型状态：成功率与平均延迟 */
  status?: ModelStatusItem[]
  /** 弹出面板方向：输入区向上弹出，顶部导航栏向下弹出 */
  placement?: 'top-start' | 'bottom-end' | 'bottom-start'
  /** 当前账号是否允许使用平台模型（仅演示账号） */
  platformAllowed?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  loading: false,
  demoMode: false,
  error: '',
  catalog: () => [],
  status: () => [],
  placement: 'top-start',
  platformAllowed: true,
})
const emit = defineEmits<{
  'update:modelValue': [value: number]
  'update:demoMode': [value: boolean]
  add: []
  manage: []
  'set-default': [id: number]
  test: [profile: ModelProfile]
  edit: [profile: ModelProfile]
  retry: []
}>()

interface PickerItem {
  key: string
  id: number
  name: string
  modelName: string
  provider: string
  profile: ModelProfile | null
  platform: boolean
  /** 命中的平台目录条目，用于展示倍率/免费标签 */
  catalog: ModelCatalogItem | null
}

const CAPABILITY_LABELS: Record<string, string> = {
  reasoning: '推理',
  vision: '视觉',
  tool: '工具',
  'long-context': '长上下文',
}

const session = useSessionStore()
const userId = computed(() => session.user?.id ?? 0)
const recentKey = computed(() => `researchos.model.recent.${userId.value}`)
const keyword = ref('')
const visible = ref(false)
const panelRef = ref<HTMLElement | null>(null)
const activeKey = ref<string | null>(null)
const recentIds = ref<number[]>(readRecent())

function readRecent(): number[] {
  try {
    const raw = localStorage.getItem(recentKey.value)
    if (!raw) {
      return []
    }
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed)
      ? parsed.filter((id) => typeof id === 'number').slice(0, 3)
      : []
  } catch {
    return []
  }
}

function remember(id: number): void {
  recentIds.value = [id, ...recentIds.value.filter((value) => value !== id)].slice(0, 3)
  try {
    localStorage.setItem(recentKey.value, JSON.stringify(recentIds.value))
  } catch {
    // 本地存储不可用时不影响切换
  }
}

watch(recentKey, () => {
  recentIds.value = readRecent()
})

function recentRank(id: number): number {
  const index = recentIds.value.indexOf(id)
  return index < 0 ? Number.MAX_SAFE_INTEGER : index
}

function isRecent(id: number): boolean {
  return recentIds.value.includes(id)
}

function matches(name: string, modelName: string, provider: string): boolean {
  const text = keyword.value.trim().toLowerCase()
  if (!text) {
    return true
  }
  return `${name} ${modelName} ${provider}`.toLowerCase().includes(text)
}

function toItem(profile: ModelProfile): PickerItem {
  return {
    key: `own-${profile.id}`,
    id: profile.id,
    name: profile.name,
    modelName: profile.modelName,
    provider: profile.provider,
    profile,
    platform: false,
    catalog: null,
  }
}

/** 平台模型倍率/免费标签：按 model_name 匹配目录条目 */
function catalogOf(modelName: string): ModelCatalogItem | null {
  return props.catalog.find((item) => item.modelName === modelName) ?? null
}

const platformItems = computed<PickerItem[]>(() => {
  if (!props.platformAllowed) {
    return []
  }
  const items: PickerItem[] = [{
    key: 'platform-default',
    id: 0,
    name: '平台默认模型',
    modelName: '由平台统一配置',
    provider: 'platform',
    profile: null,
    platform: true,
    catalog: props.catalog.find((item) => item.current) ?? null,
  }]
  props.profiles
    .filter((profile) => profile.platform)
    .filter((profile) => matches(profile.name, profile.modelName, profile.provider))
    .forEach((profile) => {
      items.push({
        key: `platform-${profile.id}`,
        id: profile.id,
        name: profile.name,
        modelName: profile.modelName,
        provider: profile.provider,
        profile,
        platform: true,
        catalog: catalogOf(profile.modelName),
      })
    })
  return items
    .filter((item) => matches(item.name, item.modelName, item.provider))
    .sort((left, right) => recentRank(left.id) - recentRank(right.id))
})

const ownItems = computed<PickerItem[]>(() =>
  props.profiles
    .filter((profile) => !profile.platform)
    .filter((profile) => matches(profile.name, profile.modelName, profile.provider))
    .map(toItem)
    .sort((left, right) => {
      const recent = recentRank(left.id) - recentRank(right.id)
      if (recent !== 0) {
        return recent
      }
      const leftDefault = left.profile?.isDefault ? 0 : 1
      const rightDefault = right.profile?.isDefault ? 0 : 1
      if (leftDefault !== rightDefault) {
        return leftDefault - rightDefault
      }
      return left.name.localeCompare(right.name, 'zh-CN')
    }),
)

const flatItems = computed<PickerItem[]>(() => [...platformItems.value, ...ownItems.value])
const hasDefault = computed(() =>
  props.profiles.some((profile) => !profile.platform && profile.isDefault),
)

const currentLabel = computed(() => {
  const fallbackLabel = props.platformAllowed ? '平台默认模型' : '未配置自有模型'
  if (!props.modelValue) {
    return fallbackLabel
  }
  return props.profiles.find((profile) => profile.id === props.modelValue)?.name ?? fallbackLabel
})

watch(flatItems, () => {
  if (!flatItems.value.some((item) => item.key === activeKey.value)) {
    activeKey.value = flatItems.value[0]?.key ?? null
  }
})

watch(visible, async (open) => {
  if (!open) {
    keyword.value = ''
    return
  }
  await nextTick()
  panelRef.value?.focus()
  const selected = flatItems.value.find((item) => item.id === props.modelValue)
  activeKey.value = selected?.key ?? flatItems.value[0]?.key ?? null
})

function moveActive(delta: number): void {
  const list = flatItems.value
  if (list.length === 0) {
    return
  }
  const index = list.findIndex((item) => item.key === activeKey.value)
  const next = index < 0 ? 0 : (index + delta + list.length) % list.length
  activeKey.value = list[next].key
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    moveActive(1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    moveActive(-1)
  } else if (event.key === 'Enter') {
    event.preventDefault()
    const item = flatItems.value.find((entry) => entry.key === activeKey.value)
    if (item) {
      choose(item.id)
    }
  } else if (event.key === 'Escape') {
    event.preventDefault()
    visible.value = false
  }
}

function choose(id: number): void {
  remember(id)
  emit('update:modelValue', id)
  visible.value = false
}

function setDefault(id: number): void {
  emit('set-default', id)
}

function testProfile(item: PickerItem): void {
  if (item.profile && !item.platform) {
    emit('test', item.profile)
  }
}

function editProfile(item: PickerItem): void {
  if (item.profile && !item.platform) {
    visible.value = false
    emit('edit', item.profile)
  }
}

function addModel(): void {
  visible.value = false
  emit('add')
}

function manageModels(): void {
  visible.value = false
  emit('manage')
}

/** 切换演示模式：由父级调用后端并同步状态 */
function updateDemoMode(value: string | number | boolean): void {
  emit('update:demoMode', Boolean(value))
}

function capabilities(profile: ModelProfile | null): string[] {
  if (!profile?.capabilityTags) {
    return []
  }
  return profile.capabilityTags
    .split(',')
    .map((tag) => tag.trim())
    .filter(Boolean)
    .map((tag) => CAPABILITY_LABELS[tag] ?? tag)
    .slice(0, 3)
}

function statusOf(item: PickerItem): ModelStatusItem | null {
  if (props.status.length === 0) {
    return null
  }
  return props.status.find((row) => (row.modelProfileId ?? 0) === item.id) ?? null
}

function healthText(item: PickerItem): string {
  const status = statusOf(item)
  if (status && status.calls > 0) {
    if (!status.sampleSufficient) {
      return '样本不足'
    }
    return `${Math.round(status.successRate * 100)}% · ${status.avgLatencyMs}ms`
  }
  if (!item.profile) {
    return '平台托管'
  }
  if (item.profile.lastLatencyMs != null) {
    return `${item.profile.lastLatencyMs}ms`
  }
  if (item.profile.lastTestedAt) {
    return '已验证'
  }
  return '未测试'
}

function healthClass(item: PickerItem): string {
  const status = statusOf(item)
  if (status && status.calls > 0) {
    return status.successRate >= 0.9 ? 'is-ok' : 'is-unknown'
  }
  if (!item.profile) {
    return 'is-platform'
  }
  return item.profile.lastLatencyMs != null ? 'is-ok' : 'is-unknown'
}
</script>

<template>
  <el-popover
    v-model:visible="visible"
    :placement="placement"
    :width="340"
    trigger="click"
    popper-class="model-picker-popper"
  >
    <template #reference>
      <button type="button" class="model-trigger" :data-feature="AGENT_FEATURES.modelSwitcher">
        <span class="trigger-name">{{ currentLabel }}</span>
        <span v-if="demoMode" class="trigger-offline">离线</span>
        <span class="trigger-caret">▾</span>
      </button>
    </template>

    <div ref="panelRef" class="picker" tabindex="-1" @keydown="onKeydown">
      <div class="picker-head">
        <span>选择模型</span>
        <span class="picker-hint">↑↓ 选择 · Enter 确认</span>
      </div>

      <div class="demo-block" :data-feature="AGENT_FEATURES.modelDemoMode">
        <div class="demo-row">
          <span class="demo-title">演示模式</span>
          <el-switch :model-value="demoMode" size="small" @update:model-value="updateDemoMode" />
        </div>
        <p class="demo-desc">
          {{ demoMode ? '当前强制离线，不调用真实模型、不扣额度' : '当前按所选模型真实调用，可能产生 token 消耗' }}
        </p>
      </div>

      <el-input
        v-model="keyword"
        size="small"
        clearable
        placeholder="搜索名称 / 模型 ID / 供应商"
        class="picker-search"
      />

      <div v-if="loading" class="picker-state">
        <span class="picker-spinner"></span>
        正在加载模型…
      </div>
      <div v-else-if="error && profiles.length === 0" class="picker-state is-error">
        <p>{{ error }}</p>
        <button type="button" class="state-action" @click="emit('retry')">重试</button>
      </div>
      <div v-else-if="flatItems.length === 0" class="picker-state">
        <p>
          {{
            keyword
              ? '没有匹配的模型'
              : platformAllowed
                ? '还没有可用模型'
                : '当前账号需配置自有模型 API Key 才能使用 AI 功能'
          }}
        </p>
        <button
          type="button"
          class="state-action"
          :data-feature="AGENT_FEATURES.modelAdd"
          @click="addModel"
        >
          添加模型
        </button>
      </div>

      <div v-else class="groups">
        <section v-if="platformItems.length" class="group">
          <div class="group-head">
            <span>平台模型</span>
            <span class="group-count">{{ platformItems.length }}</span>
          </div>
          <ul class="model-list">
            <li
              v-for="item in platformItems"
              :key="item.key"
              class="model-row"
              :class="{
                'is-active': activeKey === item.key,
                'is-selected': modelValue === item.id,
              }"
              @mouseenter="activeKey = item.key"
            >
              <button type="button" class="model-item" @click="choose(item.id)">
                <span class="item-main">
                  <span class="item-name">
                    {{ item.name }}
                    <span v-if="item.id === 0 && !hasDefault" class="item-tag">默认</span>
                    <span v-if="item.profile?.isDefault" class="item-tag">默认</span>
                    <span v-if="item.catalog?.free" class="item-tag is-free">限时免费</span>
                    <span
                      v-else-if="item.catalog && item.catalog.multiplierBp !== 10000"
                      class="item-tag is-multiplier"
                    >
                      倍率 {{ multiplierOf(item.catalog) }}x
                    </span>
                    <span v-if="isRecent(item.id)" class="item-tag is-recent">最近</span>
                  </span>
                  <span class="item-sub">
                    <span class="model-id">{{ item.modelName }}</span>
                  </span>
                  <span class="item-desc">由平台提供，不扣个人额度</span>
                  <span class="item-health" :class="healthClass(item)">
                    <span class="health-dot"></span>{{ healthText(item) }}
                  </span>
                </span>
                <span v-if="modelValue === item.id" class="item-check">✓</span>
              </button>
              <div class="quick-actions">
                <button type="button" class="quick-btn" title="设为默认" @click.stop="setDefault(item.id)">
                  ★
                </button>
                <button
                  v-if="item.profile"
                  type="button"
                  class="quick-btn"
                  title="测试"
                  @click.stop="testProfile(item)"
                >
                  测
                </button>
              </div>
            </li>
          </ul>
        </section>

        <section class="group">
          <div class="group-head">
            <span>我的模型</span>
            <span class="group-count">{{ ownItems.length }}</span>
          </div>
          <ul v-if="ownItems.length" class="model-list">
            <li
              v-for="item in ownItems"
              :key="item.key"
              class="model-row"
              :class="{
                'is-active': activeKey === item.key,
                'is-selected': modelValue === item.id,
              }"
              @mouseenter="activeKey = item.key"
            >
              <button type="button" class="model-item" @click="choose(item.id)">
                <span class="item-main">
                  <span class="item-name">
                    {{ item.name }}
                    <span v-if="item.profile?.isDefault" class="item-tag">默认</span>
                    <span class="item-tag is-byok">BYOK</span>
                    <span v-if="item.profile?.useForEmbedding" class="item-tag is-byok">向量</span>
                    <span v-if="item.profile && !item.profile.lastTestedAt" class="item-tag is-warning">
                      未验证
                    </span>
                    <span v-if="isRecent(item.id)" class="item-tag is-recent">最近</span>
                  </span>
                  <span class="item-sub">
                    <span class="model-id">{{ item.modelName }}</span>
                    <span
                      v-for="tag in capabilities(item.profile)"
                      :key="tag"
                      class="capacity-tag"
                    >
                      {{ tag }}
                    </span>
                  </span>
                  <span class="item-health" :class="healthClass(item)">
                    <span class="health-dot"></span>{{ healthText(item) }}
                  </span>
                </span>
                <span v-if="modelValue === item.id" class="item-check">✓</span>
              </button>
              <div class="quick-actions">
                <button type="button" class="quick-btn" title="设为默认" @click.stop="setDefault(item.id)">
                  ★
                </button>
                <button
                  type="button"
                  class="quick-btn"
                  title="测试"
                  @click.stop="testProfile(item)"
                >
                  测
                </button>
                <button
                  type="button"
                  class="quick-btn"
                  title="编辑"
                  @click.stop="editProfile(item)"
                >
                  ✎
                </button>
              </div>
            </li>
          </ul>
          <div v-else class="group-empty">
            <p>{{ keyword ? '没有匹配的自有模型' : '还没有自定义模型，添加后即可一键切换' }}</p>
            <button
              type="button"
              class="state-action"
              :data-feature="AGENT_FEATURES.modelAdd"
              @click="addModel"
            >
              添加模型
            </button>
          </div>
        </section>
      </div>

      <div class="picker-foot">
        <button
          type="button"
          class="foot-link"
          :data-feature="AGENT_FEATURES.modelAdd"
          @click="addModel"
        >
          ＋ 添加模型
        </button>
        <button type="button" class="foot-link" @click="manageModels">管理模型</button>
      </div>
    </div>
  </el-popover>
</template>

<style scoped>
:global(.model-picker-popper) {
  max-width: calc(100vw - 24px);
}

.model-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 220px;
  padding: 4px 10px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.model-trigger:hover {
  color: var(--color-primary);
  border-color: var(--color-primary);
}

.trigger-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.trigger-caret {
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.trigger-offline {
  padding: 0 5px;
  font-size: 10px;
  color: var(--color-warning, #b88230);
  background-color: var(--color-bg-page);
  border: 1px solid currentcolor;
  border-radius: 999px;
}

.picker {
  display: flex;
  flex-direction: column;
  max-height: 60vh;
  outline: none;
}

.picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-tertiary);
}

.picker-hint {
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.demo-block {
  margin-bottom: var(--space-2);
  padding: var(--space-2);
  background-color: var(--color-bg-page);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-sm);
}

.demo-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.demo-title {
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-secondary);
}

.demo-desc {
  margin: 4px 0 0;
  font-size: 11px;
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.picker-search {
  margin-bottom: var(--space-2);
}

.picker-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-4) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.picker-state.is-error {
  color: var(--color-danger, #c03639);
}

.picker-state p {
  margin: 0;
}

.picker-spinner {
  width: 16px;
  height: 16px;
  border: 2px solid var(--color-border);
  border-top-color: var(--color-primary);
  border-radius: 50%;
  animation: picker-spin 0.8s linear infinite;
}

@keyframes picker-spin {
  to {
    transform: rotate(360deg);
  }
}

.state-action {
  padding: 2px 10px;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-primary);
  border-radius: 999px;
}

.groups {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}

.group + .group {
  margin-top: var(--space-2);
}

.group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px var(--space-1);
  font-size: 11px;
  font-weight: 600;
  color: var(--color-text-tertiary);
}

.group-count {
  padding: 0 6px;
  background-color: var(--color-bg-page);
  border-radius: 999px;
}

.model-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.model-row {
  display: flex;
  align-items: center;
  gap: 2px;
  padding-right: 2px;
  border-radius: var(--radius-sm);
}

.model-row.is-active,
.model-row:hover {
  background-color: var(--color-bg-page);
}

.model-row.is-selected {
  outline: 1px solid var(--color-primary);
}

.model-item {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  min-width: 0;
  padding: 7px 8px;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.item-main {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.item-name {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.item-sub {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.model-id {
  overflow: hidden;
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.item-desc {
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.capacity-tag {
  padding: 0 4px;
  font-size: 10px;
  color: var(--color-text-tertiary);
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.item-tag {
  padding: 0 5px;
  font-size: 10px;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.item-tag.is-byok {
  color: var(--color-success, #14866d);
  border-color: currentcolor;
}

.item-tag.is-warning {
  color: var(--color-warning, #b88230);
  border-color: currentcolor;
}

.item-tag.is-recent {
  color: var(--color-primary);
  border-color: currentcolor;
}

.item-tag.is-free {
  color: var(--color-success, #14866d);
  border-color: currentcolor;
}

.item-tag.is-multiplier {
  color: var(--color-warning, #b88230);
  border-color: currentcolor;
}

.item-health {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.health-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background-color: var(--color-text-tertiary);
}

.item-health.is-ok .health-dot {
  background-color: var(--color-success, #14866d);
}

.item-health.is-unknown .health-dot {
  background-color: var(--color-warning, #b88230);
}

.item-health.is-platform .health-dot {
  background-color: var(--color-primary);
}

.item-check {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.quick-actions {
  display: flex;
  flex: none;
  gap: 2px;
  opacity: 0;
  transition: opacity 0.15s ease;
}

.model-row:hover .quick-actions,
.model-row.is-active .quick-actions {
  opacity: 1;
}

.quick-btn {
  width: 22px;
  height: 22px;
  padding: 0;
  font-size: 12px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.quick-btn:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-surface, #fff);
}

.group-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-1);
  padding: var(--space-3) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.group-empty p {
  margin: 0;
}

.picker-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px dashed var(--color-border);
}

.foot-link {
  padding: 0;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background: transparent;
  border: none;
}

.foot-link:hover {
  text-decoration: underline;
}

@media (hover: none) {
  .quick-actions {
    opacity: 1;
  }
}
</style>
