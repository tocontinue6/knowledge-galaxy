<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createSharedGraphNode,
  createSharedGraphRelation,
  deleteSharedGraphNode,
  deleteSharedGraphRelation,
  fetchSharedGraph,
  updateSharedGraphNode,
} from '@/api/share'
import { isApiError } from '@/request/error'
import type { SharedGraph } from '@/types/share'
import { SHARED_KNOWLEDGE_TYPE_LABELS, SHARE_PERMISSION_LABELS } from '@/types/share'
import NavIcon from '@/components/layout/NavIcon.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

const route = useRoute()
const router = useRouter()

const shareId = computed(() => Number(route.params.shareId ?? 0))
const graph = ref<SharedGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const saving = ref(false)

const nodeDialogVisible = ref(false)
const editingNodeId = ref<number | null>(null)
const nodeForm = reactive({ title: '', content: '', knowledgeType: 'FINDING' })

const relationDialogVisible = ref(false)
const relationForm = reactive({
  sourceKnowledgeId: null as number | null,
  targetKnowledgeId: null as number | null,
  relationType: 'RELATED',
  label: '',
  description: '',
})

const editable = computed(() => graph.value?.editable === true)
const nodes = computed(() => graph.value?.nodes ?? [])
const edges = computed(() => graph.value?.edges ?? [])

const nodeTitleMap = computed(() => {
  const map = new Map<number, string>()
  nodes.value.forEach((node) => map.set(node.id, node.title))
  return map
})

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function typeLabel(type: string): string {
  return SHARED_KNOWLEDGE_TYPE_LABELS[type] ?? type
}

function nodeTitle(id: number): string {
  return nodeTitleMap.value.get(id) ?? `知识 #${id}`
}

async function loadGraph(): Promise<void> {
  if (!shareId.value) {
    loading.value = false
    errorMessage.value = '分享 ID 无效'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    graph.value = await fetchSharedGraph(shareId.value)
  } catch (error) {
    graph.value = null
    errorMessage.value = messageOf(error, '共享知识图谱加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function openCreateNode(): void {
  editingNodeId.value = null
  nodeForm.title = ''
  nodeForm.content = ''
  nodeForm.knowledgeType = 'FINDING'
  nodeDialogVisible.value = true
}

function openEditNode(node: { id: number; title: string; content: string; knowledgeType: string }): void {
  editingNodeId.value = node.id
  nodeForm.title = node.title
  nodeForm.content = node.content
  nodeForm.knowledgeType = node.knowledgeType
  nodeDialogVisible.value = true
}

async function submitNode(): Promise<void> {
  if (!editable.value || saving.value) {
    return
  }
  if (!nodeForm.title.trim() || !nodeForm.content.trim()) {
    ElMessage.warning('请填写节点标题与内容')
    return
  }
  saving.value = true
  try {
    const payload = {
      title: nodeForm.title.trim(),
      content: nodeForm.content.trim(),
      knowledgeType: nodeForm.knowledgeType,
    }
    graph.value =
      editingNodeId.value === null
        ? await createSharedGraphNode(shareId.value, payload)
        : await updateSharedGraphNode(shareId.value, editingNodeId.value, payload)
    nodeDialogVisible.value = false
    ElMessage.success(editingNodeId.value === null ? '节点已新增' : '节点已更新')
  } catch (error) {
    ElMessage.error(messageOf(error, '节点保存失败'))
  } finally {
    saving.value = false
  }
}

async function removeNode(node: { id: number; title: string }): Promise<void> {
  if (!editable.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除节点「${node.title}」会同时删除与它相连的关系，确认删除？`,
      '删除知识节点',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    graph.value = await deleteSharedGraphNode(shareId.value, node.id)
    ElMessage.success('节点已删除')
  } catch (error) {
    ElMessage.error(messageOf(error, '删除节点失败'))
  }
}

function openCreateRelation(): void {
  relationForm.sourceKnowledgeId = null
  relationForm.targetKnowledgeId = null
  relationForm.relationType = 'RELATED'
  relationForm.label = ''
  relationForm.description = ''
  relationDialogVisible.value = true
}

async function submitRelation(): Promise<void> {
  if (!editable.value || saving.value) {
    return
  }
  if (!relationForm.sourceKnowledgeId || !relationForm.targetKnowledgeId) {
    ElMessage.warning('请选择关系的起始与目标知识')
    return
  }
  if (relationForm.sourceKnowledgeId === relationForm.targetKnowledgeId) {
    ElMessage.warning('起始与目标知识不能相同')
    return
  }
  saving.value = true
  try {
    graph.value = await createSharedGraphRelation(shareId.value, {
      sourceKnowledgeId: relationForm.sourceKnowledgeId,
      targetKnowledgeId: relationForm.targetKnowledgeId,
      relationType: relationForm.relationType.trim() || null,
      label: relationForm.label.trim() || null,
      description: relationForm.description.trim() || null,
    })
    relationDialogVisible.value = false
    ElMessage.success('关系已新增')
  } catch (error) {
    ElMessage.error(messageOf(error, '关系保存失败'))
  } finally {
    saving.value = false
  }
}

async function removeRelation(relation: { id: number }): Promise<void> {
  if (!editable.value) {
    return
  }
  try {
    await ElMessageBox.confirm('确认删除这条知识关系？', '删除知识关系', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    graph.value = await deleteSharedGraphRelation(shareId.value, relation.id)
    ElMessage.success('关系已删除')
  } catch (error) {
    ElMessage.error(messageOf(error, '删除关系失败'))
  }
}

function goBack(): void {
  void router.push({ name: 'shared' })
}

onMounted(loadGraph)
</script>

<template>
  <section class="shared-graph-page">
    <header class="page-header">
      <div class="header-main">
        <el-button link class="back-button" @click="goBack">
          <NavIcon name="arrow" :size="16" />
          返回分享列表
        </el-button>
        <h2 class="page-title">{{ graph?.projectName || '共享知识图谱' }}</h2>
        <p class="page-desc">
          这是我收到的知识图谱分享。{{ editable ? '当前权限为「可编辑」，修改会直接写入分享者的项目图谱。' : '当前权限为「只读」，可查看节点与关系。' }}
        </p>
      </div>
      <div v-if="graph" class="header-tags">
        <el-tag size="small" effect="plain">{{ SHARE_PERMISSION_LABELS[graph.permission] }}</el-tag>
        <el-tag v-if="editable" size="small" type="success">可编辑</el-tag>
      </div>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadGraph">
      <template #loading>
        <LoadingSkeleton :rows="6" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadGraph" />
      </template>

      <template v-if="graph">
        <div class="toolbar">
          <span class="toolbar-hint">
            共 {{ nodes.length }} 个知识节点 · {{ edges.length }} 条关系
          </span>
          <div v-if="editable" class="toolbar-actions">
            <el-button size="small" type="primary" @click="openCreateNode">新增节点</el-button>
            <el-button size="small" :disabled="nodes.length < 2" @click="openCreateRelation">
              新增关系
            </el-button>
          </div>
        </div>

        <el-card shadow="never" class="graph-card">
          <template #header>知识节点</template>
          <EmptyState
            v-if="nodes.length === 0"
            title="暂无知识节点"
            description="分享者的图谱中还没有已审核知识"
          />
          <el-table v-else :data="nodes" size="small" row-key="id">
            <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
            <el-table-column label="类型" width="110">
              <template #default="{ row }">{{ typeLabel(row.knowledgeType) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" type="success">
                  {{ row.reviewStatus === 'APPROVED' ? '已审核' : row.reviewStatus }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip />
            <el-table-column v-if="editable" label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEditNode(row)">编辑</el-button>
                <el-button link type="danger" @click="removeNode(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>

        <el-card shadow="never" class="graph-card">
          <template #header>知识关系</template>
          <EmptyState
            v-if="edges.length === 0"
            title="暂无知识关系"
            description="分享者的图谱中还没有已确认关系"
          />
          <el-table v-else :data="edges" size="small" row-key="id">
            <el-table-column label="起始知识" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">{{ nodeTitle(row.sourceId) }}</template>
            </el-table-column>
            <el-table-column label="目标知识" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">{{ nodeTitle(row.targetId) }}</template>
            </el-table-column>
            <el-table-column label="关系类型" width="120">
              <template #default="{ row }">{{ row.relationType }}</template>
            </el-table-column>
            <el-table-column label="标签" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">{{ row.label || '-' }}</template>
            </el-table-column>
            <el-table-column v-if="editable" label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button link type="danger" @click="removeRelation(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </template>
    </StateWrapper>

    <el-dialog v-model="nodeDialogVisible" :title="editingNodeId === null ? '新增知识节点' : '编辑知识节点'" width="620px">
      <el-form label-width="90px" label-position="left">
        <el-form-item label="标题">
          <el-input v-model="nodeForm.title" maxlength="255" show-word-limit />
        </el-form-item>
        <el-form-item label="知识类型">
          <el-select v-model="nodeForm.knowledgeType">
            <el-option
              v-for="(label, value) in SHARED_KNOWLEDGE_TYPE_LABELS"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="内容">
          <el-input
            v-model="nodeForm.content"
            type="textarea"
            :rows="8"
            maxlength="20000"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="nodeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitNode">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="relationDialogVisible" title="新增知识关系" width="620px">
      <el-form label-width="100px" label-position="left">
        <el-form-item label="起始知识">
          <el-select v-model="relationForm.sourceKnowledgeId" filterable placeholder="选择起始知识">
            <el-option v-for="node in nodes" :key="node.id" :label="node.title" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标知识">
          <el-select v-model="relationForm.targetKnowledgeId" filterable placeholder="选择目标知识">
            <el-option v-for="node in nodes" :key="node.id" :label="node.title" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="关系类型">
          <el-input v-model="relationForm.relationType" maxlength="32" placeholder="例如 RELATED / EXTENDS" />
        </el-form-item>
        <el-form-item label="关系标签">
          <el-input v-model="relationForm.label" maxlength="255" />
        </el-form-item>
        <el-form-item label="关系说明">
          <el-input v-model="relationForm.description" type="textarea" :rows="3" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="relationDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitRelation">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.shared-graph-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
}

.header-main {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.back-button {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 0;
}

.page-title {
  margin: 0;
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.header-tags {
  display: flex;
  gap: var(--space-2);
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.toolbar-hint {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.toolbar-actions {
  display: flex;
  gap: var(--space-2);
}

.graph-card {
  border-radius: var(--radius-lg);
}
</style>
