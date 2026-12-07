<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { PROJECT_EXPORT_OPTIONS, downloadProjectExport, resolveExportOption } from '@/api/export'
import { isApiError } from '@/request/error'
import type { ProjectExportFormat } from '@/types/export'
import type { Project } from '@/types/project'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

/** 一次取满个人项目，MVP 阶段项目数量远小于 100 */
const PROJECT_PAGE_SIZE = 100
/** 导出覆盖的数据分区，与后端 ExportService 的分区顺序一致 */
const EXPORT_SECTIONS = [
  '知识条目',
  '知识关系',
  '科研空白',
  '科研想法',
  '数据集',
  '模型与算法',
  '实验记录',
  '科研成果',
]

const projects = ref<Project[]>([])
const projectsLoading = ref(true)
const projectsError = ref('')
const selectedProjectId = ref<number | null>(null)
const format = ref<ProjectExportFormat>('json')
const exporting = ref(false)

const projectsEmpty = computed(
  () => !projectsLoading.value && !projectsError.value && projects.value.length === 0,
)

const selectedOption = computed(() => resolveExportOption(format.value))

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  projectsError.value = ''
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE, keyword: '' })
    projects.value = result.records
  } catch (error) {
    projects.value = []
    projectsError.value = resolveErrorMessage(error, '项目列表加载失败，请稍后重试')
  } finally {
    projectsLoading.value = false
  }
}

/** 触发浏览器下载：ArrayBuffer 转 Blob 后由临时 a 标签保存 */
function saveAs(buffer: ArrayBuffer, fileName: string, contentType: string): void {
  const blob = new Blob([buffer], { type: contentType })
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = fileName
  document.body.appendChild(anchor)
  anchor.click()
  document.body.removeChild(anchor)
  URL.revokeObjectURL(url)
}

async function handleExport(): Promise<void> {
  if (!selectedProjectId.value) {
    ElMessage.warning('请先选择要导出的项目')
    return
  }
  if (exporting.value) {
    return
  }
  exporting.value = true
  try {
    const buffer = await downloadProjectExport(selectedProjectId.value, format.value)
    if (!buffer || buffer.byteLength === 0) {
      ElMessage.warning('未获取到导出文件，请确认后端已启用真实接口')
      return
    }
    const option = resolveExportOption(format.value)
    const fileName = `project-${selectedProjectId.value}-export.${option.extension}`
    saveAs(buffer, fileName, option.contentType)
    ElMessage.success(`已开始下载 ${fileName}`)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '导出失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}

onMounted(loadProjects)
</script>

<template>
  <section class="project-export">
    <header class="page-header">
      <h2 class="page-title">数据导出</h2>
      <p class="page-desc">把单个项目的数据导出为 JSON / CSV / Markdown，用于备份、归档或二次分析。</p>
    </header>

    <el-card shadow="never" class="export-card">
      <template #header>
        <div class="card-header">
          <span class="card-title">导出配置</span>
          <span class="card-hint">仅可导出你有权限的项目</span>
        </div>
      </template>

      <StateWrapper
        :loading="projectsLoading"
        :error="projectsError"
        :empty="projectsEmpty"
        @retry="loadProjects"
      >
        <template #loading>
          <LoadingSkeleton :rows="4" />
        </template>
        <template #error>
          <ErrorState :message="projectsError" @retry="loadProjects" />
        </template>
        <template #empty>
          <EmptyState title="暂无项目" description="请先创建项目，项目内的知识与科研资产才能被导出" />
        </template>

        <el-form label-position="top" class="export-form">
          <el-form-item label="选择项目">
            <el-select
              v-model="selectedProjectId"
              class="project-select"
              placeholder="选择要导出的项目"
              filterable
              clearable
            >
              <el-option
                v-for="project in projects"
                :key="project.id"
                :label="project.name"
                :value="project.id"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="导出格式">
            <el-radio-group v-model="format" class="format-group">
              <el-radio
                v-for="option in PROJECT_EXPORT_OPTIONS"
                :key="option.value"
                :value="option.value"
                class="format-option"
              >
                <span class="format-label">{{ option.label }}</span>
                <span class="format-desc">{{ option.description }}</span>
              </el-radio>
            </el-radio-group>
          </el-form-item>

          <div class="form-actions">
            <span class="filename-hint">
              文件名：project-{{ selectedProjectId ?? '{项目 ID}' }}-export.{{ selectedOption.extension }}
            </span>
            <el-button type="primary" :loading="exporting" @click="handleExport">开始导出</el-button>
          </div>
        </el-form>
      </StateWrapper>
    </el-card>

    <el-card shadow="never" class="export-card">
      <template #header>导出内容</template>
      <p class="section-desc">单次导出包含以下分区，无数据的分区会保留空结构，便于下游统一处理。</p>
      <div class="section-tags">
        <el-tag v-for="section in EXPORT_SECTIONS" :key="section" size="small" effect="plain">
          {{ section }}
        </el-tag>
      </div>
      <p class="section-note">
        CSV 已对以 = + - @ 开头的单元格做转义，避免被表格软件当作公式执行；单类最多导出 5000 条。
      </p>
    </el-card>
  </section>
</template>

<style scoped>
.project-export {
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

.export-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.card-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.export-form {
  max-width: 720px;
}

.project-select {
  width: 100%;
}

.format-group {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  align-items: flex-start;
}

.format-option {
  display: flex;
  align-items: flex-start;
  height: auto;
  margin-right: 0;
}

.format-label {
  margin-right: var(--space-2);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.format-desc {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.form-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: var(--space-2);
}

.filename-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.section-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.section-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.section-note {
  margin: var(--space-3) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
