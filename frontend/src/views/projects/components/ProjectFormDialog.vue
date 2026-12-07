<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { createProject, updateProject } from '@/api/project'
import { isApiError, ResultCode } from '@/request/error'
import type { Project, ProjectCreatePayload } from '@/types/project'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 待编辑项目，null 表示新建 */
  project: Project | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 保存成功，父组件据此刷新列表 */
  saved: []
  /** 版本冲突，父组件提示并重载列表 */
  conflict: []
}>()

interface ProjectFormModel {
  name: string
  description: string
  researchField: string
  startDate: string | null
  endDate: string | null
}

const formRef = ref<FormInstance>()
const submitting = ref(false)
const errorMessage = ref('')

const form = reactive<ProjectFormModel>({
  name: '',
  description: '',
  researchField: '',
  startDate: null,
  endDate: null,
})

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const isEdit = computed(() => props.project !== null)

/** 名称去除首尾空白后仍不能为空，与后端 @NotBlank 校验一致 */
function validateName(_rule: unknown, value: string, callback: (error?: Error) => void): void {
  if (!value || !value.trim()) {
    callback(new Error('请输入项目名称'))
    return
  }
  callback()
}

const rules: FormRules = {
  name: [
    { validator: validateName, trigger: 'blur' },
    { max: 128, message: '项目名称不能超过 128 个字符', trigger: 'blur' },
  ],
  description: [{ max: 2000, message: '项目描述不能超过 2000 个字符', trigger: 'blur' }],
  researchField: [{ max: 128, message: '研究领域不能超过 128 个字符', trigger: 'blur' }],
}

/** 打开弹窗时按当前项目回填表单，新建则清空 */
function fillForm(project: Project | null): void {
  form.name = project?.name ?? ''
  form.description = project?.description ?? ''
  form.researchField = project?.researchField ?? ''
  form.startDate = project?.startDate ?? null
  form.endDate = project?.endDate ?? null
  errorMessage.value = ''
  formRef.value?.clearValidate()
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      fillForm(props.project)
    }
  },
)

/** 表单转请求体：空字符串统一转为 null，与后端可空字段一致 */
function buildPayload(): ProjectCreatePayload {
  return {
    name: form.name.trim(),
    description: form.description.trim() || null,
    researchField: form.researchField.trim() || null,
    startDate: form.startDate || null,
    endDate: form.endDate || null,
  }
}

async function handleSubmit(): Promise<void> {
  if (submitting.value || !formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    const current = props.project
    if (current) {
      // 编辑必须回传 version，后端据此做乐观锁校验
      await updateProject(current.id, {
        ...buildPayload(),
        status: current.status,
        version: current.version,
      })
      ElMessage.success('项目已更新')
    } else {
      await createProject(buildPayload())
      ElMessage.success('项目已创建')
    }
    emit('saved')
    dialogVisible.value = false
  } catch (error) {
    if (isApiError(error) && error.code === ResultCode.VERSION_CONFLICT) {
      emit('conflict')
      dialogVisible.value = false
      return
    }
    errorMessage.value = isApiError(error) ? error.message : '保存失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="isEdit ? '编辑项目' : '新建项目'"
    width="560px"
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
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="handleSubmit">
      <el-form-item label="项目名称" prop="name" required>
        <el-input v-model="form.name" maxlength="128" show-word-limit placeholder="例如：多模态知识图谱构建" />
      </el-form-item>
      <el-form-item label="研究领域" prop="researchField">
        <el-input v-model="form.researchField" maxlength="128" show-word-limit placeholder="例如：知识工程" />
      </el-form-item>
      <el-form-item label="项目描述" prop="description">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="4"
          maxlength="2000"
          show-word-limit
          placeholder="简要说明研究目标与范围"
        />
      </el-form-item>
      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="开始日期" prop="startDate">
            <el-date-picker
              v-model="form.startDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择开始日期"
              class="date-picker"
            />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="结束日期" prop="endDate">
            <el-date-picker
              v-model="form.endDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择结束日期"
              class="date-picker"
            />
          </el-form-item>
        </el-col>
      </el-row>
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

.date-picker {
  width: 100%;
}
</style>
