<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchGraphOutboxEvents,
  fetchGraphProjection,
  fetchGraphProjections,
  fetchGraphRouteLogs,
  rebuildGraphProjection,
  reconcileGraphProjection,
  replayGraphOutboxEvent,
  updateGraphEmergencyFallback,
} from '@/api/graphProjection'
import { fetchPlatformConfig } from '@/api/config'
import { isApiError } from '@/request/error'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'
import {
  GRAPH_EMERGENCY_FALLBACK_KEY,
  GRAPH_FALLBACK_REASON_LABELS,
  GRAPH_OUTBOX_STATUS_LABELS,
  GRAPH_PROJECTION_STATUS_LABELS,
  type GraphOutboxEventRow,
  type GraphOutboxStatus,
  type GraphProjectionRow,
  type GraphProjectionStatus,
  type GraphRouteLogRow,
} from '@/types/graphProjection'

const PAGE_SIZE = 10

const emergencyEnabled = ref(false)
const emergencyLoading = ref(false)
const emergencySaving = ref(false)

const projects = ref<GraphProjectionRow[]>([])
const projectsLoading = ref(false)
const projectsError = ref('')
const projectStatusFilter = ref<GraphProjectionStatus | ''>('')
const projectPage = ref(1)
const projectTotal = ref(0)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailRow = ref<GraphProjectionRow | null>(null)

const events = ref<GraphOutboxEventRow[]>([])
const eventsLoading = ref(false)
const eventsError = ref('')
const eventStatusFilter = ref<GraphOutboxStatus | ''>('')
const eventProjectInput = ref('')
const eventPage = ref(1)
const eventTotal = ref(0)

const routeLogs = ref<GraphRouteLogRow[]>([])
const routeLogsLoading = ref(false)
const routeLogsError = ref('')
const routeProjectInput = ref('')
const routePage = ref(1)
const routeTotal = ref(0)

const actionBusyKey = ref('')

const projectsEmpty = computed(
  () => !projectsLoading.value && !projectsError.value && projects.value.length === 0,
)
const eventsEmpty = computed(
  () => !eventsLoading.value && !eventsError.value && events.value.length === 0,
)
const routeLogsEmpty = computed(
  () => !routeLogsLoading.value && !routeLogsError.value && routeLogs.value.length === 0,
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function formatTime(value: string | null): string {
  return value ? formatDateTime(value) : '—'
}

function parseProjectId(raw: string): number | undefined {
  const value = raw.trim()
  if (!value) {
    return undefined
  }
  const parsed = Number.parseInt(value, 10)
  return Number.isFinite(parsed) && parsed > 0 ? parsed : undefined
}

function statusLabel(status: GraphProjectionStatus): string {
  return GRAPH_PROJECTION_STATUS_LABELS[status] ?? status
}

function statusTagType(status: GraphProjectionStatus): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'READY') {
    return 'success'
  }
  if (status === 'FAILED') {
    return 'danger'
  }
  if (status === 'BACKFILLING' || status === 'CATCHING_UP' || status === 'REBUILDING') {
    return 'warning'
  }
  return 'info'
}

function outboxLabel(status: GraphOutboxStatus): string {
  return GRAPH_OUTBOX_STATUS_LABELS[status] ?? status
}

function outboxTagType(status: GraphOutboxStatus): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCEEDED') {
    return 'success'
  }
  if (status === 'DEAD' || status === 'FAILED') {
    return 'danger'
  }
  if (status === 'PROCESSING') {
    return 'warning'
  }
  return 'info'
}

function fallbackReasonLabel(reason: string | null): string {
  if (!reason) {
    return '—'
  }
  return GRAPH_FALLBACK_REASON_LABELS[reason] ?? reason
}

async function loadEmergency(): Promise<void> {
  emergencyLoading.value = true
  try {
    const values = await fetchPlatformConfig()
    emergencyEnabled.value = values[GRAPH_EMERGENCY_FALLBACK_KEY] === '1'
  } catch (error) {
    ElMessage.error(messageOf(error, '紧急回退开关读取失败'))
  } finally {
    emergencyLoading.value = false
  }
}

async function handleEmergencyChange(value: string | number | boolean): Promise<void> {
  const next = Boolean(value)
  try {
    await ElMessageBox.confirm(
      next
        ? '开启后所有项目的图查询将强制回退 MySQL，Neo4j 暂不参与正式查询，确定开启？'
        : '关闭后 READY 项目将恢复按投影状态路由，确定关闭？',
      '全局紧急回退开关',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  emergencySaving.value = true
  try {
    const result = await updateGraphEmergencyFallback(next)
    emergencyEnabled.value = result.enabled
    ElMessage.success(result.enabled ? '已开启全局紧急回退' : '已关闭全局紧急回退')
  } catch (error) {
    ElMessage.error(messageOf(error, '紧急回退开关更新失败'))
  } finally {
    emergencySaving.value = false
  }
}

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  projectsError.value = ''
  try {
    const result = await fetchGraphProjections({
      status: projectStatusFilter.value,
      pageNum: projectPage.value,
      pageSize: PAGE_SIZE,
    })
    projects.value = result.records
    projectTotal.value = result.total
    projectPage.value = result.pageNum
  } catch (error) {
    projects.value = []
    projectTotal.value = 0
    projectsError.value = messageOf(error, '项目投影状态加载失败，请稍后重试')
  } finally {
    projectsLoading.value = false
  }
}

function handleProjectStatusChange(): void {
  projectPage.value = 1
  void loadProjects()
}

function handleProjectPageChange(value: number): void {
  projectPage.value = value
  void loadProjects()
}

async function openDetail(row: GraphProjectionRow): Promise<void> {
  detailRow.value = row
  detailVisible.value = true
  detailLoading.value = true
  try {
    detailRow.value = await fetchGraphProjection(row.projectId)
  } catch (error) {
    ElMessage.error(messageOf(error, '项目投影详情加载失败'))
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetailIfOpen(projectId: number): Promise<void> {
  if (!detailVisible.value || detailRow.value?.projectId !== projectId) {
    return
  }
  try {
    detailRow.value = await fetchGraphProjection(projectId)
  } catch {
    // 详情刷新失败不阻断列表操作结果提示
  }
}

async function handleRebuild(row: GraphProjectionRow): Promise<void> {
  const name = row.projectName || `项目 ${row.projectId}`
  try {
    await ElMessageBox.confirm(
      `确定重建「${name}」的图投影？将清空 Neo4j 中该项目子图并重新全量回填，期间查询走 MySQL。`,
      '重建图投影',
      { type: 'warning', confirmButtonText: '确定重建', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  actionBusyKey.value = `rebuild-${row.projectId}`
  try {
    await rebuildGraphProjection(row.projectId)
    ElMessage.success('重建任务已创建，回填完成后自动进入就绪状态')
    await loadProjects()
    await refreshDetailIfOpen(row.projectId)
  } catch (error) {
    ElMessage.error(messageOf(error, '重建任务创建失败'))
  } finally {
    actionBusyKey.value = ''
  }
}

async function handleReconcile(row: GraphProjectionRow): Promise<void> {
  actionBusyKey.value = `reconcile-${row.projectId}`
  try {
    const result = await reconcileGraphProjection(row.projectId)
    const summary = [
      `差异总数：${result.totalDiff}`,
      `已修复：${result.repaired}`,
      `剩余差异：${result.remainingDiff}`,
      `自检：${result.selfCheckPassed ? '通过' : '未通过'}`,
      `节点缺失/多余/属性：${result.nodeMissing}/${result.nodeExtra}/${result.nodeAttrMismatch}`,
      `关系缺失/多余/属性/端点：${result.relationMissing}/${result.relationExtra}/${result.relationAttrMismatch}/${result.relationEndpointMismatch}`,
      `版本落后：${result.versionLag}，墓碑残留：${result.tombstoneResidual}，孤立关系：${result.orphanRelations}`,
    ].join('\n')
    await ElMessageBox.alert(summary, '对账结果', {
      type: result.remainingDiff === 0 && result.selfCheckPassed ? 'success' : 'warning',
      confirmButtonText: '知道了',
    })
    await loadProjects()
    await refreshDetailIfOpen(row.projectId)
  } catch (error) {
    ElMessage.error(messageOf(error, '对账执行失败'))
  } finally {
    actionBusyKey.value = ''
  }
}

async function loadEvents(): Promise<void> {
  eventsLoading.value = true
  eventsError.value = ''
  try {
    const result = await fetchGraphOutboxEvents({
      status: eventStatusFilter.value,
      projectId: parseProjectId(eventProjectInput.value) ?? null,
      pageNum: eventPage.value,
      pageSize: PAGE_SIZE,
    })
    events.value = result.records
    eventTotal.value = result.total
    eventPage.value = result.pageNum
  } catch (error) {
    events.value = []
    eventTotal.value = 0
    eventsError.value = messageOf(error, '失败事件加载失败，请稍后重试')
  } finally {
    eventsLoading.value = false
  }
}

function handleEventFilterChange(): void {
  eventPage.value = 1
  void loadEvents()
}

function handleEventPageChange(value: number): void {
  eventPage.value = value
  void loadEvents()
}

async function handleReplay(row: GraphOutboxEventRow): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确定重放事件 #${row.id}（${row.eventType}，版本 ${row.aggregateVersion}）？将按批次整体重置为待处理并重新消费。`,
      '重放投影事件',
      { type: 'warning', confirmButtonText: '确定重放', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  actionBusyKey.value = `replay-${row.id}`
  try {
    await replayGraphOutboxEvent(row.id)
    ElMessage.success('事件已重放，Worker 将重新消费该批次')
    await loadEvents()
    await loadProjects()
  } catch (error) {
    ElMessage.error(messageOf(error, '事件重放失败'))
  } finally {
    actionBusyKey.value = ''
  }
}

async function loadRouteLogs(): Promise<void> {
  routeLogsLoading.value = true
  routeLogsError.value = ''
  try {
    const result = await fetchGraphRouteLogs({
      projectId: parseProjectId(routeProjectInput.value) ?? null,
      pageNum: routePage.value,
      pageSize: PAGE_SIZE,
    })
    routeLogs.value = result.records
    routeTotal.value = result.total
    routePage.value = result.pageNum
  } catch (error) {
    routeLogs.value = []
    routeTotal.value = 0
    routeLogsError.value = messageOf(error, '路由日志加载失败，请稍后重试')
  } finally {
    routeLogsLoading.value = false
  }
}

function handleRouteFilterChange(): void {
  routePage.value = 1
  void loadRouteLogs()
}

function handleRoutePageChange(value: number): void {
  routePage.value = value
  void loadRouteLogs()
}

async function refreshAll(): Promise<void> {
  await Promise.all([
    loadEmergency(),
    loadProjects(),
    loadEvents(),
    loadRouteLogs(),
  ])
}

onMounted(() => {
  void refreshAll()
})
</script>

<template>
  <section class="graph-projection-admin">
    <header class="page-header">
      <div>
        <h2 class="page-title">图投影监控</h2>
        <p class="page-desc">
          监控项目图谱投影状态、Outbox 事件积压、失败重放与查询路由回退记录；READY 项目默认走 Neo4j，其余状态走 MySQL。
        </p>
      </div>
      <el-button
        type="primary"
        plain
        :loading="projectsLoading || eventsLoading || routeLogsLoading"
        data-feature="admin.graph-projection.refresh"
        @click="refreshAll"
      >
        刷新全部
      </el-button>
    </header>

    <el-card shadow="never" class="monitor-card">
      <template #header>
        <div class="card-header">
          <span>全局紧急回退开关</span>
          <el-tag :type="emergencyEnabled ? 'danger' : 'success'" size="small">
            {{ emergencyEnabled ? '已开启 · 全部强制 MySQL' : '已关闭 · 按项目状态路由' }}
          </el-tag>
        </div>
      </template>
      <div class="emergency-row">
        <p class="card-hint">
          开启后所有项目的图查询强制回退 MySQL（含 READY 项目），用于 Neo4j 故障应急；操作会写入审计日志。
        </p>
        <el-switch
          :model-value="emergencyEnabled"
          :loading="emergencyLoading || emergencySaving"
          active-text="开启"
          inactive-text="关闭"
          data-feature="admin.graph-projection.emergency"
          @change="handleEmergencyChange"
        />
      </div>
    </el-card>

    <el-card shadow="never" class="monitor-card">
      <template #header>
        <div class="card-header">
          <span>项目投影状态</span>
          <div class="toolbar">
            <el-select
              v-model="projectStatusFilter"
              clearable
              placeholder="全部状态"
              class="status-select"
              @change="handleProjectStatusChange"
            >
              <el-option
                v-for="(label, value) in GRAPH_PROJECTION_STATUS_LABELS"
                :key="value"
                :label="label"
                :value="value"
              />
            </el-select>
            <el-button size="small" :loading="projectsLoading" @click="loadProjects">刷新</el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="projectsError"
        :title="projectsError"
        type="error"
        :closable="false"
        show-icon
      />

      <template v-else>
        <el-table
          v-loading="projectsLoading"
          :data="projects"
          stripe
          row-key="projectId"
          class="monitor-table"
        >
          <el-table-column label="项目" min-width="180">
            <template #default="{ row }">
              <div class="cell-primary">{{ row.projectName || '未命名项目' }}</div>
              <div class="cell-sub">ID {{ row.projectId }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" size="small">
                {{ statusLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="回填进度" min-width="170">
            <template #default="{ row }">
              <div class="cell-sub">
                节点 {{ row.processedNodes }}/{{ row.totalNodes }} · 关系
                {{ row.processedRelations }}/{{ row.totalRelations }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="事件积压" width="120">
            <template #default="{ row }">
              <span :class="{ 'text-danger': row.failedEvents > 0 || row.pendingEvents > 0 }">
                待处理 {{ row.pendingEvents }} · 死信 {{ row.failedEvents }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="最近对账" min-width="160">
            <template #default="{ row }">
              <div class="cell-sub">{{ formatTime(row.lastReconciledAt) }}</div>
              <div class="cell-sub">
                差异 {{ row.lastReconcileDiff === null ? '—' : row.lastReconcileDiff }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="150">
            <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="220" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button
                  link
                  type="primary"
                  data-feature="admin.graph-projection.detail"
                  @click="openDetail(row)"
                >
                  详情
                </el-button>
                <el-button
                  link
                  type="warning"
                  :loading="actionBusyKey === `rebuild-${row.projectId}`"
                  data-feature="admin.graph-projection.rebuild"
                  @click="handleRebuild(row)"
                >
                  重建
                </el-button>
                <el-button
                  link
                  type="primary"
                  :loading="actionBusyKey === `reconcile-${row.projectId}`"
                  data-feature="admin.graph-projection.reconcile"
                  @click="handleReconcile(row)"
                >
                  对账
                </el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              v-if="projectsEmpty"
              title="暂无投影记录"
              description="当前筛选条件下没有项目，调整状态筛选或刷新后重试"
            />
          </template>
        </el-table>

        <div class="pagination-row">
          <el-pagination
            background
            layout="total, prev, pager, next"
            :total="projectTotal"
            :page-size="PAGE_SIZE"
            :current-page="projectPage"
            @current-change="handleProjectPageChange"
          />
        </div>
      </template>
    </el-card>

    <el-card shadow="never" class="monitor-card">
      <template #header>
        <div class="card-header">
          <span>失败与死信事件</span>
          <div class="toolbar">
            <el-input
              v-model="eventProjectInput"
              placeholder="项目 ID"
              clearable
              class="project-input"
              @keyup.enter="handleEventFilterChange"
              @clear="handleEventFilterChange"
            />
            <el-select
              v-model="eventStatusFilter"
              clearable
              placeholder="失败与死信"
              class="status-select"
              @change="handleEventFilterChange"
            >
              <el-option label="失败与死信" value="" />
              <el-option label="失败重试" value="FAILED" />
              <el-option label="死信" value="DEAD" />
              <el-option label="待处理" value="PENDING" />
              <el-option label="已成功" value="SUCCEEDED" />
            </el-select>
            <el-button size="small" @click="handleEventFilterChange">查询</el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="eventsError"
        :title="eventsError"
        type="error"
        :closable="false"
        show-icon
      />

      <template v-else>
        <el-table
          v-loading="eventsLoading"
          :data="events"
          stripe
          row-key="id"
          class="monitor-table"
        >
          <el-table-column label="ID" width="80" prop="id" />
          <el-table-column label="项目" width="90" prop="projectId" />
          <el-table-column label="事件类型" width="150" prop="eventType" />
          <el-table-column label="聚合对象" min-width="140">
            <template #default="{ row }">
              <div class="cell-primary">{{ row.aggregateType }} #{{ row.aggregateId }}</div>
              <div class="cell-sub">版本 {{ row.aggregateVersion }}</div>
            </template>
          </el-table-column>
          <el-table-column label="批次" min-width="180">
            <template #default="{ row }">
              <div class="cell-sub">{{ row.batchId }}</div>
              <div class="cell-sub">{{ row.batchSequence }} / {{ row.batchSize }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="outboxTagType(row.status)" size="small">
                {{ outboxLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="重试" width="80">
            <template #default="{ row }">{{ row.retryCount }}/{{ row.maxRetry }}</template>
          </el-table-column>
          <el-table-column label="错误信息" min-width="200">
            <template #default="{ row }">
              <span class="cell-sub">{{ row.errorMessage || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="150">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="row.status === 'FAILED' || row.status === 'DEAD'"
                link
                type="primary"
                :loading="actionBusyKey === `replay-${row.id}`"
                data-feature="admin.graph-projection.replay"
                @click="handleReplay(row)"
              >
                重放
              </el-button>
              <span v-else class="cell-sub">—</span>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              v-if="eventsEmpty"
              title="暂无失败事件"
              description="当前筛选条件下没有失败或死信事件"
            />
          </template>
        </el-table>

        <div class="pagination-row">
          <el-pagination
            background
            layout="total, prev, pager, next"
            :total="eventTotal"
            :page-size="PAGE_SIZE"
            :current-page="eventPage"
            @current-change="handleEventPageChange"
          />
        </div>
      </template>
    </el-card>

    <el-card shadow="never" class="monitor-card">
      <template #header>
        <div class="card-header">
          <span>路由与回退日志</span>
          <div class="toolbar">
            <el-input
              v-model="routeProjectInput"
              placeholder="项目 ID"
              clearable
              class="project-input"
              @keyup.enter="handleRouteFilterChange"
              @clear="handleRouteFilterChange"
            />
            <el-button size="small" @click="handleRouteFilterChange">查询</el-button>
            <el-button size="small" :loading="routeLogsLoading" @click="loadRouteLogs">
              刷新
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="routeLogsError"
        :title="routeLogsError"
        type="error"
        :closable="false"
        show-icon
      />

      <template v-else>
        <el-table
          v-loading="routeLogsLoading"
          :data="routeLogs"
          stripe
          row-key="id"
          class="monitor-table"
        >
          <el-table-column label="ID" width="70" prop="id" />
          <el-table-column label="项目" width="80" prop="projectId" />
          <el-table-column label="查询类型" width="120" prop="queryType" />
          <el-table-column label="请求模式" width="120" prop="requestedMode" />
          <el-table-column label="实际引擎" width="100">
            <template #default="{ row }">
              <el-tag :type="row.actualEngine === 'NEO4J' ? 'success' : 'info'" size="small">
                {{ row.actualEngine }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="回退" width="130">
            <template #default="{ row }">
              <el-tag v-if="row.fallback" type="warning" size="small">
                {{ fallbackReasonLabel(row.fallbackReason) }}
              </el-tag>
              <span v-else class="cell-sub">{{ fallbackReasonLabel(row.fallbackReason) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="结果" width="130">
            <template #default="{ row }">
              节点 {{ row.resultNodes }} · 边 {{ row.resultEdges }}
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="90">
            <template #default="{ row }">{{ row.durationMs }} ms</template>
          </el-table-column>
          <el-table-column label="Shadow 差异" width="110">
            <template #default="{ row }">
              <span :class="{ 'text-danger': (row.shadowDiffCount ?? 0) > 0 }">
                {{ row.shadowDiffCount === null ? '—' : row.shadowDiffCount }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <template #empty>
            <EmptyState
              v-if="routeLogsEmpty"
              title="暂无路由日志"
              description="执行一次图谱查询后即可在这里看到路由与回退记录"
            />
          </template>
        </el-table>

        <div class="pagination-row">
          <el-pagination
            background
            layout="total, prev, pager, next"
            :total="routeTotal"
            :page-size="PAGE_SIZE"
            :current-page="routePage"
            @current-change="handleRoutePageChange"
          />
        </div>
      </template>
    </el-card>

    <el-dialog v-model="detailVisible" title="项目投影详情" width="720px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detailRow" :column="2" border>
          <el-descriptions-item label="项目">
            {{ detailRow.projectName || '未命名项目' }}（ID {{ detailRow.projectId }}）
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="statusTagType(detailRow.status)" size="small">
              {{ statusLabel(detailRow.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="回填任务 ID">
            {{ detailRow.backfillTaskId ?? '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="起点事件 ID">
            {{ detailRow.checkpointEventId ?? '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="节点进度">
            {{ detailRow.processedNodes }} / {{ detailRow.totalNodes }}
          </el-descriptions-item>
          <el-descriptions-item label="关系进度">
            {{ detailRow.processedRelations }} / {{ detailRow.totalRelations }}
          </el-descriptions-item>
          <el-descriptions-item label="待处理事件">
            {{ detailRow.pendingEvents }}
          </el-descriptions-item>
          <el-descriptions-item label="死信事件">
            {{ detailRow.failedEvents }}
          </el-descriptions-item>
          <el-descriptions-item label="最近同步">
            {{ formatTime(detailRow.lastSyncedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="就绪时间">
            {{ formatTime(detailRow.readyAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="最近对账">
            {{ formatTime(detailRow.lastReconciledAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="对账差异">
            {{ detailRow.lastReconcileDiff === null ? '—' : detailRow.lastReconcileDiff }}
          </el-descriptions-item>
          <el-descriptions-item label="降级原因" :span="2">
            {{ detailRow.degradedReason || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="错误信息" :span="2">
            {{ detailRow.errorMessage || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="更新时间" :span="2">
            {{ formatTime(detailRow.updatedAt) }}
          </el-descriptions-item>
        </el-descriptions>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button
          v-if="detailRow"
          type="primary"
          :loading="actionBusyKey === `reconcile-${detailRow.projectId}`"
          data-feature="admin.graph-projection.detail-reconcile"
          @click="handleReconcile(detailRow)"
        >
          对账
        </el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.graph-projection-admin {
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

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 820px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.monitor-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-hint {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.emergency-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.status-select {
  width: 150px;
}

.project-input {
  width: 120px;
}

.monitor-table {
  width: 100%;
}

.cell-primary {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.cell-sub {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  word-break: break-all;
}

.text-danger {
  color: var(--color-danger);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
}

.pagination-row {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}
</style>
