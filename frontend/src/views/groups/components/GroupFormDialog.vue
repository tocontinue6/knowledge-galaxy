<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createGroup, updateGroup } from '@/api/collab'
import { isApiError } from '@/request/error'
import type { GroupPayload, GroupRecruitStatus, GroupVisibility, ResearchGroup } from '@/types/collab'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 待编辑的小组，null 表示新建 */
  group: ResearchGroup | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 保存成功，父组件据此刷新列表或详情 */
  saved: [group: ResearchGroup]
}>()

const MAX_NAME_LENGTH = 255
const MAX_FIELD_LENGTH = 500
const MAX_KEYWORDS = 20
const DEFAULT_MAX_MEMBERS = 20

const name = ref('')
const description = ref('')
const researchFields = ref('')
const keywords = ref<string[]>([])
const recruitStatus = ref<GroupRecruitStatus>('OPEN')
const recruitCount = ref(0)
const recruitRequirements = ref('')
const teamFeatures = ref('')
const achievements = ref('')
const mentorIntro = ref('')
const visibility = ref<GroupVisibility>('PUBLIC')
const maxMembers = ref(DEFAULT_MAX_MEMBERS)
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const isEdit = computed(() => props.group !== null)

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    const current = props.group
    name.value = current?.name ?? ''
    description.value = current?.description ?? ''
    researchFields.value = current?.researchFields ?? ''
    keywords.value = current ? [...current.keywords] : []
    recruitStatus.value = current?.recruitStatus ?? 'OPEN'
    recruitCount.value = current?.recruitCount ?? 0
    recruitRequirements.value = current?.recruitRequirements ?? ''
    teamFeatures.value = current?.teamFeatures ?? ''
    achievements.value = current?.achievements ?? ''
    mentorIntro.value = current?.mentorIntro ?? ''
    visibility.value = current?.visibility ?? 'PUBLIC'
    maxMembers.value = current?.maxMembers ?? DEFAULT_MAX_MEMBERS
    errorMessage.value = ''
  },
)

function validate(): string {
  if (!name.value.trim()) {
    return '请填写小组名称'
  }
  if (name.value.trim().length > MAX_NAME_LENGTH) {
    return '小组名称不能超过 255 字'
  }
  if (researchFields.value.trim().length > MAX_FIELD_LENGTH) {
    return '研究领域不能超过 500 字'
  }
  if (keywords.value.length > MAX_KEYWORDS) {
    return '关键词最多 20 个'
  }
  if (!Number.isInteger(maxMembers.value) || maxMembers.value < 1 || maxMembers.value > 500) {
    return '人数上限需在 1 到 500 之间'
  }
  if (!Number.isInteger(recruitCount.value) || recruitCount.value < 0) {
    return '招募人数不能为负'
  }
  return ''
}

function buildPayload(): GroupPayload {
  const optional = (value: string): string | null => (value.trim() ? value.trim() : null)
  return {
    name: name.value.trim(),
    description: optional(description.value),
    researchFields: optional(researchFields.value),
    keywords: [...keywords.value],
    recruitStatus: recruitStatus.value,
    recruitCount: recruitCount.value,
    recruitRequirements: optional(recruitRequirements.value),
    teamFeatures: optional(teamFeatures.value),
    achievements: optional(achievements.value),
    mentorIntro: optional(mentorIntro.value),
    visibility: visibility.value,
    maxMembers: maxMembers.value,
  }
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
    const payload = buildPayload()
    const current = props.group
    const saved = current
      ? await updateGroup(current.id, payload)
      : await createGroup(payload)
    ElMessage.success(isEdit.value ? '小组资料已保存' : '小组已创建')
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
    :title="isEdit ? '编辑小组资料' : '创建科研小组'"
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
      <el-form-item label="小组名称" required>
        <el-input v-model="name" :maxlength="MAX_NAME_LENGTH" show-word-limit placeholder="例如：知识图谱与智能检索小组" />
      </el-form-item>
      <el-form-item label="小组简介">
        <el-input v-model="description" type="textarea" :rows="3" placeholder="研究方向与合作方式的简要说明" />
      </el-form-item>
      <div class="form-grid">
        <el-form-item label="研究领域">
          <el-input v-model="researchFields" :maxlength="MAX_FIELD_LENGTH" placeholder="例如：知识工程、信息检索" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-select v-model="visibility" class="full-width">
            <el-option label="公开（可被检索与申请）" value="PUBLIC" />
            <el-option label="私密（仅成员可见）" value="PRIVATE" />
          </el-select>
        </el-form-item>
        <el-form-item label="招募状态">
          <el-select v-model="recruitStatus" class="full-width">
            <el-option label="招募中" value="OPEN" />
            <el-option label="已停止招募" value="CLOSED" />
          </el-select>
        </el-form-item>
        <el-form-item label="招募人数">
          <el-input-number v-model="recruitCount" :min="0" :max="1000" :step="1" />
        </el-form-item>
        <el-form-item label="成员上限">
          <el-input-number v-model="maxMembers" :min="1" :max="500" :step="1" />
        </el-form-item>
      </div>
      <el-form-item label="关键词">
        <el-select
          v-model="keywords"
          class="full-width"
          multiple
          filterable
          allow-create
          default-first-option
          :multiple-limit="MAX_KEYWORDS"
          placeholder="输入关键词后按回车，最多 20 个"
        />
      </el-form-item>
      <el-form-item label="招募要求">
        <el-input v-model="recruitRequirements" type="textarea" :rows="3" placeholder="对学生的基础要求、时间投入等" />
      </el-form-item>
      <el-form-item label="团队特色">
        <el-input v-model="teamFeatures" type="textarea" :rows="3" placeholder="团队协作方式、资源与培养机制" />
      </el-form-item>
      <el-form-item label="已有成果">
        <el-input v-model="achievements" type="textarea" :rows="3" placeholder="代表性论文、项目或竞赛成果" />
      </el-form-item>
      <el-form-item label="导师简介">
        <el-input v-model="mentorIntro" type="textarea" :rows="3" placeholder="导师研究方向与指导风格" />
      </el-form-item>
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

.full-width {
  width: 100%;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 var(--space-4);
}
</style>
