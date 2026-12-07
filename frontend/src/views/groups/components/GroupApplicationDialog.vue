<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { applyToGroup } from '@/api/collab'
import { isApiError } from '@/request/error'
import type { GroupApplication, GroupApplicationPayload, ResearchGroup } from '@/types/collab'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 申请加入的目标小组 */
  group: ResearchGroup | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 提交成功，父组件据此提示或刷新 */
  submitted: [application: GroupApplication]
}>()

const MAX_NAME_LENGTH = 64
const MAX_MAJOR_LENGTH = 128
const MAX_GRADE_LENGTH = 64
const MAX_INTEREST_LENGTH = 500
const MAX_SKILL_LENGTH = 500
const MAX_ATTACHMENT_LENGTH = 1000

const name = ref('')
const major = ref('')
const grade = ref('')
const intro = ref('')
const researchExperience = ref('')
const interests = ref('')
const skills = ref('')
const attachmentUrl = ref('')
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    name.value = ''
    major.value = ''
    grade.value = ''
    intro.value = ''
    researchExperience.value = ''
    interests.value = ''
    skills.value = ''
    attachmentUrl.value = ''
    errorMessage.value = ''
  },
)

function validate(): string {
  if (!name.value.trim()) {
    return '请填写姓名'
  }
  if (name.value.trim().length > MAX_NAME_LENGTH) {
    return '姓名不能超过 64 字'
  }
  if (major.value.trim().length > MAX_MAJOR_LENGTH) {
    return '专业不能超过 128 字'
  }
  if (grade.value.trim().length > MAX_GRADE_LENGTH) {
    return '年级不能超过 64 字'
  }
  if (interests.value.trim().length > MAX_INTEREST_LENGTH) {
    return '研究兴趣不能超过 500 字'
  }
  if (skills.value.trim().length > MAX_SKILL_LENGTH) {
    return '技能不能超过 500 字'
  }
  if (attachmentUrl.value.trim().length > MAX_ATTACHMENT_LENGTH) {
    return '附件地址不能超过 1000 字'
  }
  return ''
}

function buildPayload(): GroupApplicationPayload {
  const optional = (value: string): string | null => (value.trim() ? value.trim() : null)
  return {
    name: name.value.trim(),
    major: optional(major.value),
    grade: optional(grade.value),
    intro: optional(intro.value),
    researchExperience: optional(researchExperience.value),
    interests: optional(interests.value),
    skills: optional(skills.value),
    attachmentUrl: optional(attachmentUrl.value),
  }
}

async function handleSubmit(): Promise<void> {
  if (submitting.value || !props.group) {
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
    const application = await applyToGroup(props.group.id, buildPayload())
    ElMessage.success('申请已提交，请等待导师审核')
    emit('submitted', application)
    dialogVisible.value = false
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '提交失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="group ? `申请加入「${group.name}」` : '申请加入小组'"
    width="640px"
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
        <el-form-item label="姓名" required>
          <el-input v-model="name" :maxlength="MAX_NAME_LENGTH" placeholder="真实姓名" />
        </el-form-item>
        <el-form-item label="年级">
          <el-input v-model="grade" :maxlength="MAX_GRADE_LENGTH" placeholder="例如：研一" />
        </el-form-item>
        <el-form-item label="专业">
          <el-input v-model="major" :maxlength="MAX_MAJOR_LENGTH" placeholder="例如：计算机科学与技术" />
        </el-form-item>
        <el-form-item label="材料链接">
          <el-input v-model="attachmentUrl" :maxlength="MAX_ATTACHMENT_LENGTH" placeholder="可选，简历或作品集地址" />
        </el-form-item>
      </div>
      <el-form-item label="个人简介">
        <el-input v-model="intro" type="textarea" :rows="3" placeholder="基本情况与加入动机" />
      </el-form-item>
      <el-form-item label="科研经历">
        <el-input v-model="researchExperience" type="textarea" :rows="3" placeholder="参与过的课题、论文或项目" />
      </el-form-item>
      <el-form-item label="研究兴趣">
        <el-input v-model="interests" :maxlength="MAX_INTEREST_LENGTH" placeholder="例如：知识图谱、检索增强生成" />
      </el-form-item>
      <el-form-item label="技能">
        <el-input v-model="skills" :maxlength="MAX_SKILL_LENGTH" placeholder="例如：Python、PyTorch、数据分析" />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">提交申请</el-button>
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
</style>
