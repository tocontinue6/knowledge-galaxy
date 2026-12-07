<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchMyShares, fetchReceivedShares, revokeShare, updateShare } from '@/api/share'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { formatDateTime } from '@/utils/format'
import {
  SHARE_PERMISSION_LABELS,
  SHARE_RESOURCE_LABELS,
  type SharePermission,
  type ShareRecord,
  type ShareSnapshot,
} from '@/types/share'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

type ShareTab = 'received' | 'mine'

const router = useRouter()

/** 预览画布固定视口，卡片内按容器宽度等比缩放 */
const PREVIEW_WIDTH = 320
const PREVIEW_HEIGHT = 160
const PREVIEW_PADDING = 26
const PREVIEW_NODE_RADIUS = 6

interface PreviewNode {
  id: number
  title: string
  x: number
  y: number
}

interface PreviewEdge {
  key: string
  label: string
  x1: number
  y1: number
  x2: number
  y2: number
}

interface GraphPreview {
  nodes: PreviewNode[]
  edges: PreviewEdge[]
}

const activeTab = ref<ShareTab>('received')
const records = ref<ShareRecord[]>([])
const loading = ref(true)
const errorMessage = ref('')
const { pageNum, pageSize, total, applyPage } = usePagination(12)

const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)

/** 每个图谱分享的只读预览，避免模板内重复计算 */
const previews = computed<Record<number, GraphPreview | null>>(() => {
  const result: Record<number, GraphPreview | null> = {}
  for (const record of records.value) {
    result[record.id] =
      record.resourceType === 'KNOWLEDGE_GRAPH' ? buildPreview(record.snapshot) : null
  }
  return result
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** 环形布局的简易网络预览：只做展示，不提供拖拽与布局切换 */
function buildPreview(snapshot: ShareSnapshot | null): GraphPreview | null {
  const nodes = snapshot?.nodes ?? []
  if (nodes.length === 0) {
    return null
  }
  const centerX = PREVIEW_WIDTH / 2
  const centerY = PREVIEW_HEIGHT / 2
  const radius = Math.max(Math.min(centerX, centerY) - PREVIEW_PADDING, PREVIEW_PADDING)
  const positionById = new Map<number, PreviewNode>()
  nodes.forEach((node, index) => {
    const angle = (Math.PI * 2 * index) / nodes.length - Math.PI / 2
    positionById.set(node.id, {
      id: node.id,
      title: node.title,
      x: centerX + Math.cos(angle) * radius,
      y: centerY + Math.sin(angle) * radius,
    })
  })
  const edges: PreviewEdge[] = []
  for (const edge of snapshot?.edges ?? []) {
    const source = positionById.get(edge.sourceId)
    const target = positionById.get(edge.targetId)
    if (!source || !target) {
      continue
    }
    edges.push({
      key: `${edge.sourceId}-${edge.targetId}`,
      label: edge.label ?? edge.relationType,
      x1: source.x,
      y1: source.y,
      x2: target.x,
      y2: target.y,
    })
  }
  return { nodes: [...positionById.values()], edges }
}

function graphStats(record: ShareRecord): { nodes: number; edges: number } {
  return {
    nodes: record.snapshot?.nodes?.length ?? 0,
    edges: record.snapshot?.edges?.length ?? 0,
  }
}

async function loadShares(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const query = { pageNum: pageNum.value, pageSize: pageSize.value }
    const result =
      activeTab.value === 'received' ? await fetchReceivedShares(query) : await fetchMyShares(query)
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '分享列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(activeTab, () => {
  pageNum.value = 1
  void loadShares()
})

onMounted(loadShares)

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadShares()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadShares()
}

async function handleRevoke(record: ShareRecord): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `撤销后「${record.targetUserName}」将不再看到这份分享，确认撤销吗？`,
      '撤销分享',
      { type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await revokeShare(record.id)
    ElMessage.success('分享已撤销')
    await loadShares()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '撤销失败，请稍后重试'))
  }
}

// ---------------------------------------------------------------- 调整权限

const permissionVisible = ref(false)
const permissionSaving = ref(false)
const editingShare = ref<ShareRecord | null>(null)
const permissionForm = reactive<{ permission: SharePermission; expiresAt: string | null }>({
  permission: 'VIEW',
  expiresAt: null,
})

function openPermissionDialog(record: ShareRecord): void {
  editingShare.value = record
  permissionForm.permission = record.permission
  permissionForm.expiresAt = record.expiresAt
  permissionVisible.value = true
}

async function submitPermission(): Promise<void> {
  if (!editingShare.value || permissionSaving.value) {
    return
  }
  permissionSaving.value = true
  try {
    await updateShare(editingShare.value.id, {
      permission: permissionForm.permission,
      expiresAt: permissionForm.expiresAt || null,
    })
    permissionVisible.value = false
    ElMessage.success('分享权限已更新')
    await loadShares()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '调整权限失败，请稍后重试'))
  } finally {
    permissionSaving.value = false
  }
}

/** 知识图谱分享在未过期、未撤销时可打开：EDIT 可编辑，VIEW 只读 */
function canOpenGraph(record: ShareRecord): boolean {
  return record.resourceType === 'KNOWLEDGE_GRAPH' && !record.expired && !record.revoked
}

function openGraph(record: ShareRecord): void {
  void router.push({ name: 'shared-graph', params: { shareId: record.id } })
}

function summaryOf(record: ShareRecord): string {
  return record.snapshot?.summary || '分享内容以快照形式保存，未附带摘要'
}
</script>

<template>
  <section class="shared-page">
    <header class="page-header">
      <div>
        <h2 class="page-title">定向分享</h2>
        <p class="page-desc">
          收到的分享以快照形式保存，可直接查看资源类型、标题与摘要；知识图谱分享可按权限打开查看或编辑。我发出的分享可调整权限或撤销。
        </p>
      </div>
    </header>

    <el-card shadow="never" class="list-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="收到的" name="received" />
        <el-tab-pane label="我发出的" name="mine" />
      </el-tabs>

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadShares">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadShares" />
        </template>
        <template #empty>
          <EmptyState
            :title="activeTab === 'received' ? '还没有收到分享' : '还没有发出分享'"
            :description="
              activeTab === 'received'
                ? '导师或同学分享资源给你后，会出现在这里'
                : '在资源详情页把内容定向分享给指定用户后，会出现在这里'
            "
          />
        </template>

        <div class="share-grid">
          <article v-for="record in records" :key="record.id" class="share-card">
            <div class="share-card__head">
              <el-tag size="small" type="info">{{ SHARE_RESOURCE_LABELS[record.resourceType] }}</el-tag>
              <el-tag size="small" effect="plain">
                {{ SHARE_PERMISSION_LABELS[record.permission] }}
              </el-tag>
              <el-tag v-if="record.expired" size="small" type="danger">已过期</el-tag>
            </div>

            <h3 class="share-card__title">{{ record.resourceTitle }}</h3>

            <div
              v-if="record.resourceType === 'KNOWLEDGE_GRAPH' && previews[record.id]"
              class="share-card__preview"
            >
              <svg
                class="share-graph"
                :viewBox="`0 0 ${PREVIEW_WIDTH} ${PREVIEW_HEIGHT}`"
                role="img"
                aria-label="知识图谱只读预览"
              >
                <line
                  v-for="edge in previews[record.id]?.edges"
                  :key="edge.key"
                  :x1="edge.x1"
                  :y1="edge.y1"
                  :x2="edge.x2"
                  :y2="edge.y2"
                  class="share-graph__edge"
                />
                <circle
                  v-for="node in previews[record.id]?.nodes"
                  :key="node.id"
                  :cx="node.x"
                  :cy="node.y"
                  :r="PREVIEW_NODE_RADIUS"
                  class="share-graph__node"
                >
                  <title>{{ node.title }}</title>
                </circle>
              </svg>
              <p class="share-card__meta">
                {{ graphStats(record).nodes }} 个知识节点 · {{ graphStats(record).edges }} 条关系
              </p>
            </div>

            <p v-else class="share-card__summary">{{ summaryOf(record) }}</p>

            <p class="share-card__meta">
              <template v-if="activeTab === 'received'">
                分享人：{{ record.ownerName }}
              </template>
              <template v-else>接收人：{{ record.targetUserName }}</template>
            </p>
            <p v-if="record.note" class="share-card__note">备注：{{ record.note }}</p>
            <p class="share-card__meta">
              分享于 {{ formatDateTime(record.createdAt) }} ·
              {{ record.expiresAt ? `有效期至 ${formatDateTime(record.expiresAt)}` : '长期有效' }}
            </p>

            <div
              v-if="activeTab === 'mine' || canOpenGraph(record)"
              class="share-card__actions"
            >
              <el-button
                v-if="canOpenGraph(record)"
                size="small"
                type="primary"
                plain
                @click="openGraph(record)"
              >
                {{ record.permission === 'EDIT' ? '打开并编辑图谱' : '查看图谱' }}
              </el-button>
              <template v-if="activeTab === 'mine'">
                <el-button size="small" @click="openPermissionDialog(record)">
                  调整权限
                </el-button>
                <el-button size="small" type="danger" plain @click="handleRevoke(record)">
                  撤销分享
                </el-button>
              </template>
            </div>
          </article>
        </div>
      </StateWrapper>

      <div v-if="total > 0" class="pager">
        <el-pagination
          :current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          :page-sizes="[12, 24, 48]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>

    <el-dialog v-model="permissionVisible" title="调整分享权限" width="460px">
      <p v-if="editingShare" class="dialog-hint">
        分享资源：{{ editingShare.resourceTitle }} → {{ editingShare.targetUserName }}
      </p>
      <el-form label-width="90px" label-position="left">
        <el-form-item label="访问权限">
          <el-radio-group v-model="permissionForm.permission">
            <el-radio-button value="VIEW">只读</el-radio-button>
            <el-radio-button value="EDIT">可编辑</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="有效期">
          <el-date-picker
            v-model="permissionForm.expiresAt"
            type="datetime"
            placeholder="留空表示长期有效"
            value-format="YYYY-MM-DDTHH:mm:ss"
            clearable
            class="expiry-picker"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        知识图谱分享选择「可编辑」后，接收方可增删改分享项目中的知识节点与关系。
      </p>
      <template #footer>
        <el-button @click="permissionVisible = false">取消</el-button>
        <el-button type="primary" :loading="permissionSaving" @click="submitPermission">
          保存
        </el-button>
      </template>
    </el-dialog>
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
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.list-card {
  border-radius: var(--radius-lg);
}

.share-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: var(--space-4);
}

.share-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.share-card:hover {
  border-color: var(--color-border-strong);
}

.share-card__head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.share-card__title {
  margin: 0;
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.share-card__preview {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.share-graph {
  width: 100%;
  height: 140px;
}

.share-graph__edge {
  stroke: var(--color-border-strong);
  stroke-width: 1;
}

.share-graph__node {
  fill: var(--color-bg-surface);
  stroke: var(--color-text-primary);
  stroke-width: 1.2;
}

.share-card__summary {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.share-card__meta {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.share-card__note {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.share-card__actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.dialog-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.expiry-picker {
  width: 100%;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
