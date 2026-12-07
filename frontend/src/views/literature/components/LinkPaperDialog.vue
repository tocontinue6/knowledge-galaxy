<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { linkPaperToProject } from '@/api/paper'
import { isApiError, ResultCode } from '@/request/error'
import type { GlobalPaperItem } from '@/types/paper'
import type { Project } from '@/types/project'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 待关联的文献，null 时不提交 */
  paper: GlobalPaperItem | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 关联成功，父组件据此刷新列表 */
  linked: []
}>()

/** 一次取满个人项目，MVP 阶段项目数量远小于 100 */
const PROJECT_PAGE_SIZE = 100

const projects = ref<Project[]>([])
const projectsLoading = ref(false)
const projectsError = ref('')
const selectedProjectId = ref<number | null>(null)
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

/** 只允许关联到进行中的项目，已归档项目不再接收新文献 */
const selectableProjects = computed(() =>
  projects.value.filter((project) => project.status === 'ACTIVE'),
)

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  projectsError.value = ''
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE, keyword: '' })
    projects.value = result.records
  } catch (error) {
    projects.value = []
    projectsError.value = isApiError(error) ? error.message : '项目列表加载失败，请稍后重试'
  } finally {
    projectsLoading.value = false
  }
}

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    selectedProjectId.value = null
    errorMessage.value = ''
    void loadProjects()
  },
)

async function handleSubmit(): Promise<void> {
  const paper = props.paper
  if (!paper || submitting.value) {
    return
  }
  if (!selectedProjectId.value) {
    errorMessage.value = '请先选择目标项目'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    await linkPaperToProject(selectedProjectId.value, paper.id)
    ElMessage.success('已关联到所选项目')
    emit('linked')
    dialogVisible.value = false
  } catch (error) {
    if (isApiError(error) && error.code === ResultCode.STATE_CONFLICT) {
      errorMessage.value = '该文献已在所选项目中'
      return
    }
    errorMessage.value = isApiError(error) ? error.message : '关联失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="关联到项目"
    width="520px"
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
    <p class="dialog-desc">
      关联后可在此项目内设置阅读状态、标签与收藏，文献本体不会复制。
    </p>
    <p v-if="paper" class="paper-title">{{ paper.title }}</p>

    <el-select
      v-model="selectedProjectId"
      class="project-select"
      placeholder="选择要关联的项目"
      :loading="projectsLoading"
      clearable
    >
      <el-option
        v-for="project in selectableProjects"
        :key="project.id"
        :label="project.name"
        :value="project.id"
      />
    </el-select>
    <p v-if="!projectsLoading && selectableProjects.length === 0" class="select-empty">
      暂无可关联的项目，请先创建或启用项目
    </p>
    <el-button v-if="projectsError" link type="primary" @click="loadProjects">
      {{ projectsError }}，点击重试
    </el-button>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">关联</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-4);
}

.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.paper-title {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.project-select {
  width: 100%;
}

.select-empty {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}
</style>
