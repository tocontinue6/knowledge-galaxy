<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects, removeProject, updateProject } from '@/api/project'
import { isApiError, ResultCode } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { Project, ProjectStatus } from '@/types/project'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ProjectFormDialog from './components/ProjectFormDialog.vue'
import ZoteroSyncDialog from '@/components/import/ZoteroSyncDialog.vue'

const route = useRoute()
const router = useRouter()

/** 支持从科研工作台统计卡片带 status 进入已筛选列表 */
function resolveInitialStatus(): ProjectStatus | '' {
  const value = route.query.status
  return value === 'ACTIVE' || value === 'ARCHIVED' ? value : ''
}

const records = ref<Project[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const statusFilter = ref<ProjectStatus | ''>(resolveInitialStatus())
const dialogVisible = ref(false)
const editingProject = ref<Project | null>(null)
const zoteroSyncVisible = ref(false)
const zoteroSyncProjectId = ref(0)

const { pageNum, pageSize, total, applyPage } = usePagination()

const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)

/** 统一错误文案：优先展示后端 message */
function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

const DESCRIPTION_MAX_LENGTH = 50

/** 项目描述最多展示 50 个字，超出部分省略，悬停可查看完整描述 */
function displayDescription(description: string | null | undefined): string {
  const text = (description ?? '').trim()
  if (!text) {
    return '未填写'
  }
  return text.length > DESCRIPTION_MAX_LENGTH
    ? `${text.slice(0, DESCRIPTION_MAX_LENGTH)}…`
    : text
}

async function loadProjects(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchProjects({
      status: statusFilter.value,
      keyword: keyword.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '项目列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 关键字防抖 300ms，避免每次输入都请求 */
let keywordTimer = 0
watch(keyword, () => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    pageNum.value = 1
    void loadProjects()
  }, 300)
})

watch(statusFilter, () => {
  pageNum.value = 1
  void loadProjects()
})

onMounted(loadProjects)
onBeforeUnmount(() => window.clearTimeout(keywordTimer))

function handlePageChange(value: number): void {
  // 切换每页条数时组件会同时触发 current-change，页码一致则跳过避免重复请求
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadProjects()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadProjects()
}

function openCreate(): void {
  editingProject.value = null
  dialogVisible.value = true
}

function openEdit(project: Project): void {
  editingProject.value = project
  dialogVisible.value = true
}

/** 整行点击进入项目文献页，操作列的更多菜单会阻止冒泡 */
function openProject(project: Project): void {
  void router.push(`/projects/${project.id}/literature`)
}

function handleRowCommand(command: unknown, project: Project): void {
  if (command === 'edit') {
    openEdit(project)
  } else if (command === 'sync-zotero') {
    zoteroSyncProjectId.value = project.id
    zoteroSyncVisible.value = true
  } else if (command === 'archive') {
    void handleArchive(project)
  } else if (command === 'delete') {
    void handleDelete(project)
  }
}

/** 版本冲突：提示数据已过期并重载列表，避免用旧数据覆盖 */
function handleConflict(): void {
  ElMessage.warning('数据已被修改，请刷新后重试')
  void loadProjects()
}

/** 保存、归档、删除的失败统一处理 */
function handleMutationError(error: unknown, fallback: string): void {
  if (isApiError(error) && error.code === ResultCode.VERSION_CONFLICT) {
    handleConflict()
    return
  }
  ElMessage.error(resolveErrorMessage(error, fallback))
}

async function handleArchive(project: Project): Promise<void> {
  try {
    await updateProject(project.id, {
      name: project.name,
      description: project.description,
      researchField: project.researchField,
      status: 'ARCHIVED',
      startDate: project.startDate,
      endDate: project.endDate,
      version: project.version,
    })
    ElMessage.success('项目已归档')
    await loadProjects()
  } catch (error) {
    handleMutationError(error, '归档失败，请稍后重试')
  }
}

async function handleDelete(project: Project): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后「${project.name}」将同时隐藏项目下的文件与知识，且无法在列表中恢复显示。确认删除吗？`,
      '删除项目',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await removeProject(project.id)
    ElMessage.success('项目已删除')
    // 删除当前页最后一条时回退一页，避免停留在空页
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadProjects()
  } catch (error) {
    handleMutationError(error, '删除失败，请稍后重试')
  }
}
</script>

<template>
  <section class="project-list">
    <header class="page-header">
      <div>
        <h2 class="page-title">我的项目</h2>
        <p class="page-desc">项目是文献与知识的唯一容器，数据仅项目内可见。</p>
      </div>
      <el-button type="primary" @click="openCreate">新建项目</el-button>
    </header>

    <el-card shadow="never" class="list-card">
      <div class="toolbar">
        <el-input v-model="keyword" class="toolbar-search" placeholder="搜索项目名称或研究领域" clearable />
        <el-select v-model="statusFilter" class="toolbar-status" placeholder="全部状态" clearable>
          <el-option label="进行中" value="ACTIVE" />
          <el-option label="已归档" value="ARCHIVED" />
        </el-select>
      </div>

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadProjects">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadProjects" />
        </template>
        <template #empty>
          <EmptyState title="暂无项目" description="点击右上角「新建项目」开始你的研究" />
        </template>
        <el-table :data="records" stripe class="project-table" @row-click="openProject">
          <el-table-column prop="name" label="项目名称" min-width="220" show-overflow-tooltip />
          <el-table-column label="研究领域" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.researchField || '未填写' }}</template>
          </el-table-column>
          <el-table-column label="项目描述" min-width="260">
            <template #default="{ row }">
              <span class="project-description" :title="row.description || ''">
                {{ displayDescription(row.description) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="center" fixed="right">
            <template #default="{ row }">
              <span class="row-actions" @click.stop>
                <el-dropdown
                  trigger="click"
                  placement="bottom-end"
                  @command="handleRowCommand($event, row)"
                >
                  <button type="button" class="project-more" aria-label="更多项目操作">⋯</button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="edit">编辑</el-dropdown-item>
                      <el-dropdown-item command="sync-zotero" data-feature="project.list.sync-zotero">
                        同步资料库
                      </el-dropdown-item>
                      <el-dropdown-item v-if="row.status === 'ACTIVE'" command="archive">
                        归档
                      </el-dropdown-item>
                      <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </span>
            </template>
          </el-table-column>
        </el-table>
      </StateWrapper>

      <div v-if="total > 0" class="pager">
        <el-pagination
          :current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>

    <ProjectFormDialog
      v-model:visible="dialogVisible"
      :project="editingProject"
      @saved="loadProjects"
      @conflict="handleConflict"
    />

    <ZoteroSyncDialog
      v-model:visible="zoteroSyncVisible"
      :project-id="zoteroSyncProjectId"
      @synced="loadProjects"
    />
  </section>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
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

.list-card {
  border-radius: var(--radius-lg);
}

.toolbar {
  display: flex;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 280px;
}

.toolbar-status {
  width: 160px;
}

.project-table :deep(.el-table__row) {
  cursor: pointer;
}

.project-description {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.project-more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  font-size: var(--font-size-lg);
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.project-more:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-page);
  border-color: var(--color-border);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
