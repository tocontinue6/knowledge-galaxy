<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { isApiError } from '@/request/error'
import type { ResearchRecord } from '@/types/research'
import type { ResearchResourceConfig } from '../researchResources'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  projectId: number
  /** 当前资源的字段与接口配置 */
  config: ResearchResourceConfig
  /** 待编辑记录，null 表示新建 */
  record: ResearchRecord | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 保存成功，父组件据此刷新列表 */
  saved: [record: ResearchRecord]
}>()

/**
 * 表单模型按资源配置动态生成，值类型随控件而定（文本 / 数字 / 标签数组 / 日期字符串），
 * 提交前统一由资源配置的 payload 构造函数收窄为后端请求体。
 */
const values = ref<Record<string, unknown>>({})
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const isEdit = computed(() => props.record !== null)

const dialogTitle = computed(
  () => `${isEdit.value ? '编辑' : '新建'}${props.config.singular}`,
)

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    values.value = props.config.toForm(props.record)
    errorMessage.value = ''
  },
)

function textValue(key: string): string {
  const value = values.value[key]
  if (typeof value === 'string') {
    return value
  }
  if (typeof value === 'number') {
    return String(value)
  }
  return ''
}

function numberValue(key: string): number | null {
  const value = values.value[key]
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}

function listValue(key: string): string[] {
  const value = values.value[key]
  return Array.isArray(value) ? value.map((item) => String(item)) : []
}

function setValue(key: string, value: unknown): void {
  values.value = { ...values.value, [key]: value }
}

/** 只校验必填项，长度上限由控件的 maxlength 与后端 DTO 双重约束 */
function validate(): string {
  for (const field of props.config.fields) {
    if (!field.required) {
      continue
    }
    if (textValue(field.key).trim() === '') {
      return `请填写${field.label}`
    }
  }
  return ''
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  const invalid = validate()
  if (invalid) {
    errorMessage.value = invalid
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    const current = props.record
    const saved = current
      ? await props.config.update(current.id, values.value)
      : await props.config.create(props.projectId, values.value)
    ElMessage.success(`${props.config.singular}已${isEdit.value ? '保存' : '创建'}`)
    emit('saved', saved)
    dialogVisible.value = false
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '保存失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="dialogTitle"
    width="720px"
    :close-on-click-modal="false"
  >
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-form label-position="top">
      <div class="form-grid">
        <el-form-item
          v-for="field in config.fields"
          :key="field.key"
          :label="field.label"
          :required="field.required"
          :class="{ 'form-item--full': field.full }"
        >
          <el-input
            v-if="field.kind === 'text'"
            :model-value="textValue(field.key)"
            :maxlength="field.maxlength"
            :placeholder="field.placeholder"
            @update:model-value="(value: string) => setValue(field.key, value)"
          />
          <el-input
            v-else-if="field.kind === 'textarea'"
            type="textarea"
            :model-value="textValue(field.key)"
            :rows="field.rows ?? 3"
            :maxlength="field.maxlength"
            show-word-limit
            :placeholder="field.placeholder"
            @update:model-value="(value: string) => setValue(field.key, value)"
          />
          <el-select
            v-else-if="field.kind === 'select'"
            class="full-width"
            :model-value="textValue(field.key)"
            :placeholder="field.placeholder ?? '请选择'"
            @update:model-value="(value: string) => setValue(field.key, value)"
          >
            <el-option
              v-for="option in field.options ?? []"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
          <el-input-number
            v-else-if="field.kind === 'number'"
            :model-value="numberValue(field.key)"
            :min="field.min ?? 0"
            :max="field.max"
            :placeholder="field.placeholder"
            controls-position="right"
            @update:model-value="(value: number | undefined) => setValue(field.key, value ?? null)"
          />
          <el-date-picker
            v-else-if="field.kind === 'date'"
            type="date"
            class="full-width"
            value-format="YYYY-MM-DD"
            :model-value="textValue(field.key)"
            :placeholder="field.placeholder ?? '选择日期'"
            @update:model-value="(value: unknown) => setValue(field.key, value ?? '')"
          />
          <el-date-picker
            v-else-if="field.kind === 'datetime'"
            type="datetime"
            class="full-width"
            value-format="YYYY-MM-DDTHH:mm:ss"
            :model-value="textValue(field.key)"
            :placeholder="field.placeholder ?? '选择日期时间'"
            @update:model-value="(value: unknown) => setValue(field.key, value ?? '')"
          />
          <el-select
            v-else-if="field.kind === 'tags'"
            class="full-width"
            multiple
            filterable
            allow-create
            default-first-option
            :multiple-limit="20"
            :model-value="listValue(field.key)"
            :placeholder="field.placeholder ?? '输入标签后按回车，最多 20 个'"
            @update:model-value="(value: string[]) => setValue(field.key, value ?? [])"
          />
          <el-input
            v-else-if="field.kind === 'numberList'"
            :model-value="textValue(field.key)"
            :placeholder="field.placeholder"
            @update:model-value="(value: string) => setValue(field.key, value)"
          />
          <el-switch
            v-else-if="field.kind === 'flag'"
            :model-value="numberValue(field.key) ?? 0"
            :active-value="1"
            :inactive-value="0"
            active-text="公开"
            inactive-text="仅项目内可见"
            @update:model-value="(value: string | number | boolean) => setValue(field.key, value)"
          />
        </el-form-item>
      </div>
    </el-form>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">
        {{ isEdit ? '保存' : '创建' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-4);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 var(--space-4);
}

.form-item--full {
  grid-column: 1 / -1;
}

.full-width {
  width: 100%;
}

@media (max-width: 720px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
