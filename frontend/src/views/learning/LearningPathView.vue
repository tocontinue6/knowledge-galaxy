<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { generateLearningPath } from '@/api/learning'
import type { LearningPathResult } from '@/api/learning'
import { usePreferredProject } from '@/composables/usePreferredProject'
import { isApiError } from '@/request/error'
import type { Project } from '@/types/project'
import NavIcon from '@/components/layout/NavIcon.vue'
import EmptyState from '@/components/common/EmptyState.vue'

const route = useRoute()
const router = useRouter()

const PROJECT_PAGE_SIZE = 100

const projects = ref<Project[]>([])
const { selectedProjectId, remember, pickDefault } = usePreferredProject()
const generating = ref(false)
const result = ref<LearningPathResult | null>(null)
const errorMessage = ref('')

const routeProjectId = computed(() => Number(route.params.id ?? 0))
const isProjectContext = computed(() => routeProjectId.value > 0)
const projectId = computed(() =>
  isProjectContext.value ? routeProjectId.value : selectedProjectId.value,
)
const currentProject = computed(() =>
  projects.value.find((project) => project.id === projectId.value) ?? null,
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProjects(): Promise<void> {
  if (isProjectContext.value) {
    return
  }
  try {
    const page = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    projects.value = page.records
    selectedProjectId.value = await pickDefault(page.records)
  } catch {
    projects.value = []
  }
}

async function handleGenerate(): Promise<void> {
  if (!projectId.value) {
    ElMessage.warning('请先选择项目')
    return
  }
  if (generating.value) {
    return
  }
  generating.value = true
  errorMessage.value = ''
  try {
    result.value = await generateLearningPath(projectId.value)
    ElMessage.success('学习路径已生成，并自动归档到分析报告')
  } catch (error) {
    result.value = null
    errorMessage.value = messageOf(error, '学习路径生成失败，请稍后重试')
    ElMessage.error(errorMessage.value)
  } finally {
    generating.value = false
  }
}

function openReport(): void {
  if (result.value) {
    void router.push({ name: 'report-detail', params: { id: result.value.reportId } })
  }
}

function goKnowledge(id: number): void {
  void router.push(`/knowledge/${id}`)
}

function handleProjectChange(): void {
  remember(projectId.value)
  result.value = null
  errorMessage.value = ''
}

watch(projectId, () => {
  result.value = null
  errorMessage.value = ''
})

onMounted(loadProjects)
</script>

<template>
  <section class="learning-page">
    <header class="page-header">
      <h2 class="page-title">学习路径</h2>
      <p class="page-desc">
        基于项目知识图谱中已审核的知识与关系，生成从基础到进阶的学习与研究探索路径；生成结果自动归档为分析报告。
      </p>
    </header>

    <div class="toolbar">
      <el-select
        v-if="!isProjectContext"
        v-model="selectedProjectId"
        placeholder="选择项目"
        class="project-select"
        @change="handleProjectChange"
      >
        <el-option
          v-for="project in projects"
          :key="project.id"
          :label="project.name"
          :value="project.id"
        />
      </el-select>
      <span v-else class="project-label">项目：{{ currentProject?.name || `#${projectId}` }}</span>
      <div class="toolbar-actions">
        <el-button
          type="primary"
          :loading="generating"
          :disabled="!projectId"
          @click="handleGenerate"
        >
          <NavIcon name="spark" :size="16" />
          生成学习路径
        </el-button>
        <el-button v-if="result" size="small" @click="openReport">查看归档报告</el-button>
      </div>
    </div>

    <el-alert
      v-if="errorMessage"
      :title="errorMessage"
      type="error"
      show-icon
      :closable="false"
    />

    <el-card v-if="result" shadow="never" class="result-card">
      <template #header>
        <div class="card-header">
          <span>学习目标</span>
          <el-tag size="small" type="info">{{ result.modelName || 'AI 生成' }}</el-tag>
        </div>
      </template>
      <p class="goal">{{ result.goal }}</p>

      <ol class="step-list">
        <li v-for="(step, index) in result.steps" :key="step.knowledgeId" class="step-item">
          <div class="step-index">{{ index + 1 }}</div>
          <div class="step-body">
            <div class="step-head">
              <el-link
                type="primary"
                :underline="false"
                class="step-title"
                @click="goKnowledge(step.knowledgeId)"
              >
                {{ step.title }}
              </el-link>
              <el-tag size="small" type="info">知识 #{{ step.knowledgeId }}</el-tag>
            </div>
            <p v-if="step.reason" class="step-text">
              <span class="step-label">顺序理由：</span>{{ step.reason }}
            </p>
            <p v-if="step.action" class="step-text">
              <span class="step-label">建议动作：</span>{{ step.action }}
            </p>
          </div>
        </li>
      </ol>

      <div v-if="result.suggestion" class="suggestion">
        <h4>延伸探索建议</h4>
        <p>{{ result.suggestion }}</p>
      </div>
    </el-card>

    <EmptyState
      v-else-if="!generating"
      title="尚未生成学习路径"
      description="选择项目后点击「生成学习路径」；项目需要至少 2 条已审核知识，生成会消耗 AI 额度"
    />
  </section>
</template>

<style scoped>
.learning-page {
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

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.project-select {
  width: 260px;
}

.project-label {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.result-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.goal {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-base);
  color: var(--color-text-primary);
}

.step-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.step-item {
  display: flex;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.step-index {
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  border-radius: 50%;
  border: 1px solid var(--color-border-strong, var(--color-border));
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.step-body {
  flex: 1;
  min-width: 0;
}

.step-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.step-title {
  font-weight: var(--font-weight-medium);
}

.step-text {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-secondary);
}

.step-label {
  color: var(--color-text-tertiary);
}

.suggestion {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.suggestion h4 {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.suggestion p {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-secondary);
}
</style>
