<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import type { KnowledgeReviewStatus, KnowledgeType } from '@/types/knowledge'
import { KNOWLEDGE_TYPE_OPTIONS, REVIEW_STATUS_OPTIONS } from '@/utils/knowledge'

interface ProjectOption {
  id: number
  name: string
}

interface Props {
  keyword: string
  knowledgeType: KnowledgeType | ''
  reviewStatus: KnowledgeReviewStatus | ''
  /** 搜索框占位文案，项目页与全局页可区分 */
  keywordPlaceholder?: string
  /** 项目筛选：0 表示全部项目，未提供项目列表时不展示下拉 */
  projectId?: number
  projects?: ProjectOption[]
}

const props = withDefaults(defineProps<Props>(), {
  keywordPlaceholder: '搜索知识标题或内容',
  projectId: 0,
  projects: () => [],
})

const emit = defineEmits<{
  'update:keyword': [value: string]
  'update:knowledgeType': [value: KnowledgeType | '']
  'update:reviewStatus': [value: KnowledgeReviewStatus | '']
  'update:projectId': [value: number]
}>()

/** 关键字防抖 300ms，避免每次输入都触发列表请求 */
const KEYWORD_DEBOUNCE_MS = 300

const keywordInput = ref(props.keyword)
let keywordTimer = 0

watch(keywordInput, (value) => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    emit('update:keyword', value.trim())
  }, KEYWORD_DEBOUNCE_MS)
})

/** 外部重置筛选时同步输入框，避免显示旧关键字 */
watch(
  () => props.keyword,
  (value) => {
    if (value !== keywordInput.value.trim()) {
      keywordInput.value = value
    }
  },
)

onBeforeUnmount(() => window.clearTimeout(keywordTimer))

/** 类型与状态下拉直接代理父级状态，清空时回落到空字符串表示不筛选 */
const typeModel = computed<KnowledgeType | ''>({
  get: () => props.knowledgeType,
  set: (value) => emit('update:knowledgeType', value || ''),
})

const reviewStatusModel = computed<KnowledgeReviewStatus | ''>({
  get: () => props.reviewStatus,
  set: (value) => emit('update:reviewStatus', value || ''),
})

/** 项目筛选：0 在界面上显示为空值，清空后回落到 0 表示不限项目 */
const projectModel = computed<number | ''>({
  get: () => props.projectId || '',
  set: (value) => emit('update:projectId', Number(value) || 0),
})

/** 「待审核」快捷筛选与状态下拉共用同一状态，避免两处条件冲突 */
const pendingOnly = computed<boolean>({
  get: () => props.reviewStatus === 'PENDING',
  set: (checked) => emit('update:reviewStatus', checked ? 'PENDING' : ''),
})
</script>

<template>
  <div class="knowledge-toolbar">
    <el-input
      v-model="keywordInput"
      class="toolbar-search"
      :placeholder="keywordPlaceholder"
      clearable
    />
    <el-select
      v-if="projects.length > 0"
      v-model="projectModel"
      class="toolbar-project"
      placeholder="全部项目"
      clearable
    >
      <el-option
        v-for="project in projects"
        :key="project.id"
        :label="project.name"
        :value="project.id"
      />
    </el-select>
    <el-select v-model="typeModel" class="toolbar-type" placeholder="全部类型" clearable>
      <el-option
        v-for="option in KNOWLEDGE_TYPE_OPTIONS"
        :key="option.value"
        :label="option.label"
        :value="option.value"
      />
    </el-select>
    <el-select v-model="reviewStatusModel" class="toolbar-type" placeholder="全部审核状态" clearable>
      <el-option
        v-for="option in REVIEW_STATUS_OPTIONS"
        :key="option.value"
        :label="option.label"
        :value="option.value"
      />
    </el-select>
    <el-checkbox v-model="pendingOnly">只看待审核</el-checkbox>
  </div>
</template>

<style scoped>
.knowledge-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 280px;
}

.toolbar-project {
  width: 180px;
}

.toolbar-type {
  width: 160px;
}
</style>
