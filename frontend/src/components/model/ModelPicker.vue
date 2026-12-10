<script setup lang="ts">
import { computed, ref } from 'vue'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelProfile } from '@/types/modelProfile'

/**
 * 模型快速切换面板：平台默认 + 已配置的自有模型，
 * 底部提供「添加模型 / 管理模型」，与市场常见 Agent 的模型切换体验一致。
 */
interface Props {
  modelValue: number
  profiles: ModelProfile[]
  loading?: boolean
}

const props = withDefaults(defineProps<Props>(), { loading: false })
const emit = defineEmits<{
  'update:modelValue': [value: number]
  add: []
  manage: []
}>()

const keyword = ref('')

const currentLabel = computed(() => {
  if (!props.modelValue) {
    return '平台默认模型'
  }
  return props.profiles.find((profile) => profile.id === props.modelValue)?.name ?? '平台默认模型'
})

const filteredProfiles = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  if (!text) {
    return props.profiles
  }
  return props.profiles.filter((profile) =>
    `${profile.name} ${profile.modelName}`.toLowerCase().includes(text),
  )
})

function choose(id: number): void {
  emit('update:modelValue', id)
}

function addModel(): void {
  emit('add')
}

function manageModels(): void {
  emit('manage')
}
</script>

<template>
  <el-popover placement="top-start" :width="300" trigger="click" popper-class="model-picker-popper">
    <template #reference>
      <button type="button" class="model-trigger" :data-feature="AGENT_FEATURES.modelSwitcher">
        <span class="trigger-name">{{ currentLabel }}</span>
        <span class="trigger-caret">▾</span>
      </button>
    </template>

    <div class="picker">
      <div class="picker-head">
        <span>选择模型</span>
        <span v-if="loading" class="picker-loading">加载中…</span>
      </div>

      <el-input
        v-if="profiles.length > 6"
        v-model="keyword"
        size="small"
        placeholder="搜索模型名称"
        class="picker-search"
      />

      <ul class="model-list">
        <li>
          <button
            type="button"
            class="model-item"
            :class="{ 'is-active': modelValue === 0 }"
            @click="choose(0)"
          >
            <span class="item-main">
              <span class="item-name">平台默认模型</span>
              <span class="item-sub">由平台统一配置，无需个人 Key</span>
            </span>
            <span v-if="modelValue === 0" class="item-check">✓</span>
          </button>
        </li>
        <li v-for="profile in filteredProfiles" :key="profile.id">
          <button
            type="button"
            class="model-item"
            :class="{ 'is-active': modelValue === profile.id }"
            @click="choose(profile.id)"
          >
            <span class="item-main">
              <span class="item-name">
                {{ profile.name }}
                <span v-if="profile.isDefault" class="item-tag">默认</span>
                <span v-if="!profile.platform" class="item-tag is-byok">BYOK</span>
              </span>
              <span class="item-sub">{{ profile.modelName }}</span>
            </span>
            <span v-if="modelValue === profile.id" class="item-check">✓</span>
          </button>
        </li>
      </ul>

      <p v-if="filteredProfiles.length === 0 && keyword.trim()" class="picker-empty">没有匹配的模型</p>
      <p v-else-if="profiles.length === 0" class="picker-empty">
        还没有自定义模型，添加后即可一键切换
      </p>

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

.picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-tertiary);
}

.picker-loading {
  font-weight: 400;
}

.picker-search {
  margin-bottom: var(--space-2);
}

.model-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 300px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.model-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  width: 100%;
  padding: 7px 8px;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.model-item:hover {
  background-color: var(--color-bg-page);
}

.model-item.is-active {
  background-color: var(--color-bg-page);
}

.item-main {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.item-name {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.item-sub {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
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

.item-check {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.picker-empty {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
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
</style>
