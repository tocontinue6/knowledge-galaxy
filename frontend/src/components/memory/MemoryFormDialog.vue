<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createMemory, updateMemory } from '@/api/memory'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import type {
  MemoryCreatePayload,
  MemoryProjectOption,
  MemoryScope,
  MemoryTaskType,
  MemoryType,
  UserMemory,
} from '@/types/memory'

/**
 * 个人记忆新增/编辑弹窗：类型、作用范围、项目、任务类型与内容。
 * 作用范围决定附加字段：PROJECT 需选项目，TASK_TYPE 需选任务类型，GLOBAL 清空两者。
 */
interface Props {
  modelValue: boolean
  /** 为空表示新增 */
  memory?: UserMemory | null
  projects: MemoryProjectOption[]
}

const props = withDefaults(defineProps<Props>(), { memory: null })
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [memory: UserMemory]
}>()

const MEMORY_TYPES: Array<{ value: MemoryType; label: string }> = [
  { value: 'ANSWER_PREFERENCE', label: '回答偏好' },
  { value: 'RESEARCH_PREFERENCE', label: '科研偏好' },
  { value: 'BEHAVIOR_RULE', label: '行为规则' },
  { value: 'PROJECT_CONTEXT', label: '项目上下文' },
]

const SCOPE_OPTIONS: Array<{ value: MemoryScope; label: string }> = [
  { value: 'GLOBAL', label: '全局（所有任务）' },
  { value: 'PROJECT', label: '指定项目' },
  { value: 'TASK_TYPE', label: '指定任务类型' },
]

const TASK_TYPES: Array<{ value: MemoryTaskType; label: string }> = [
  { value: 'QA', label: '科研问答（QA）' },
  { value: 'SUMMARIZE', label: '全文总结（SUMMARIZE）' },
  { value: 'TRANSLATE', label: '全文翻译（TRANSLATE）' },
  { value: 'SELECTION_ASK', label: '选区提问（SELECTION_ASK）' },
  { value: 'COLLECT_LINKS', label: '收集链接（COLLECT_LINKS）' },
  { value: 'LITERATURE_ANALYSIS', label: '文献分析（LITERATURE_ANALYSIS）' },
  { value: 'COMPARE', label: '文献对比（COMPARE）' },
  { value: 'KNOWLEDGE_WRITE', label: '知识写入（KNOWLEDGE_WRITE）' },
  { value: 'TASK_STATUS', label: '任务状态（TASK_STATUS）' },
]

const form = reactive({
  memoryType: 'ANSWER_PREFERENCE' as MemoryType,
  scope: 'GLOBAL' as MemoryScope,
  projectId: null as number | null,
  taskType: '' as MemoryTaskType | '',
  content: '',
})
const saving = ref(false)
const errorMessage = ref('')

function resetForm(): void {
  const source = props.memory
  form.memoryType = source?.memoryType ?? 'ANSWER_PREFERENCE'
  form.scope = source?.scope ?? 'GLOBAL'
  form.projectId = source?.projectId ?? null
  form.taskType = (source?.taskType as MemoryTaskType | null) ?? ''
  form.content = source?.content ?? ''
  errorMessage.value = ''
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      resetForm()
    }
  },
)

function close(): void {
  emit('update:modelValue', false)
}

function validate(): string {
  const content = form.content.trim()
  if (!content) {
    return '请填写记忆内容'
  }
  if (content.length > 1000) {
    return '记忆内容不能超过 1000 字'
  }
  if (form.scope === 'PROJECT' && form.projectId == null) {
    return '项目记忆必须选择项目'
  }
  if (form.scope === 'TASK_TYPE' && !form.taskType) {
    return '任务类型记忆必须选择任务类型'
  }
  return ''
}

async function handleSubmit(): Promise<void> {
  const invalid = validate()
  if (invalid) {
    errorMessage.value = invalid
    return
  }
  const payload: MemoryCreatePayload = {
    memoryType: form.memoryType,
    scope: form.scope,
    projectId: form.scope === 'PROJECT' ? form.projectId : null,
    taskType: form.scope === 'TASK_TYPE' ? (form.taskType as MemoryTaskType) : null,
    content: form.content.trim(),
  }
  saving.value = true
  errorMessage.value = ''
  try {
    const saved = props.memory
      ? await updateMemory(props.memory.id, payload)
      : await createMemory(payload)
    ElMessage.success(props.memory ? '记忆已更新' : '记忆已新增')
    emit('saved', saved)
    close()
  } catch (error) {
    errorMessage.value =
      isApiError(error) && error.message ? error.message : '保存失败，请稍后重试'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="memory ? '编辑记忆' : '新增记忆'"
    width="560px"
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form label-width="92px" size="default" @submit.prevent>
      <el-form-item label="记忆类型" required>
        <el-select v-model="form.memoryType" class="full-width">
          <el-option
            v-for="item in MEMORY_TYPES"
            :key="item.value"
            :value="item.value"
            :label="item.label"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="作用范围" required>
        <el-select v-model="form.scope" class="full-width">
          <el-option
            v-for="item in SCOPE_OPTIONS"
            :key="item.value"
            :value="item.value"
            :label="item.label"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="form.scope === 'PROJECT'" label="所属项目" required>
        <el-select
          v-model="form.projectId"
          class="full-width"
          filterable
          placeholder="选择项目"
        >
          <el-option
            v-for="project in projects"
            :key="project.id"
            :value="project.id"
            :label="project.name"
          />
        </el-select>
        <p v-if="projects.length === 0" class="form-hint">暂无可用项目，请先创建项目</p>
      </el-form-item>
      <el-form-item v-if="form.scope === 'TASK_TYPE'" label="任务类型" required>
        <el-select v-model="form.taskType" class="full-width" placeholder="选择任务类型">
          <el-option
            v-for="item in TASK_TYPES"
            :key="item.value"
            :value="item.value"
            :label="item.label"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="记忆内容" required>
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="4"
          maxlength="1000"
          show-word-limit
          placeholder="例如：回答先给结论，再列依据"
        />
      </el-form-item>
      <el-alert
        v-if="errorMessage"
        :title="errorMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <p class="form-note">
        个人记忆只影响 Agent 的表达方式与工作习惯，不作为科研事实、论文证据或引用依据。
      </p>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button
        type="primary"
        :loading="saving"
        :data-feature="AGENT_FEATURES.memorySave"
        @click="handleSubmit"
      >
        保存
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.full-width {
  width: 100%;
}

.form-hint {
  margin: 4px 0 0;
  font-size: var(--font-size-xs, 12px);
  color: var(--color-text-secondary);
}

.form-note {
  margin: 8px 0 0;
  font-size: var(--font-size-xs, 12px);
  color: var(--color-text-secondary);
  line-height: 1.6;
}
</style>
