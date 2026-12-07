<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteNotification,
  fetchNotifications,
  fetchUnreadNotificationCount,
  markAllNotificationsRead,
  markNotificationRead,
} from '@/api/notification'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { formatDateTime } from '@/utils/format'
import type { NotificationItem, NotificationType } from '@/types/notification'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const router = useRouter()

const records = ref<NotificationItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const unreadOnly = ref(false)
const unreadCount = ref(0)
const markingAll = ref(false)

const { pageNum, pageSize, total, applyPage } = usePagination(20)

const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)
const hasUnread = computed(() => unreadCount.value > 0)

const TYPE_LABELS: Record<NotificationType, string> = {
  GROUP_APPLICATION: '加入申请',
  GROUP_APPROVED: '申请通过',
  GROUP_REJECTED: '申请驳回',
  GROUP_DISCUSSION: '小组讨论',
  GROUP_ANNOUNCEMENT: '小组公告',
  GROUP_EXIT: '退出小组',
  RESOURCE_SHARED: '资源分享',
  QUOTA_ALERT: '额度提醒',
  SYSTEM: '系统通知',
}

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function typeLabel(type: NotificationType): string {
  return TYPE_LABELS[type] ?? '系统通知'
}

/** 只有按小组或分享维度产生的通知可以直接跳转 */

async function loadUnreadCount(): Promise<void> {
  try {
    unreadCount.value = await fetchUnreadNotificationCount()
  } catch {
    unreadCount.value = 0
  }
}

async function loadNotifications(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchNotifications({
      unreadOnly: unreadOnly.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '通知加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(unreadOnly, () => {
  pageNum.value = 1
  void loadNotifications()
})

onMounted(() => {
  void loadUnreadCount()
  void loadNotifications()
})

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadNotifications()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadNotifications()
}

async function handleRead(item: NotificationItem): Promise<void> {
  if (item.read) {
    return
  }
  try {
    await markNotificationRead(item.id)
    item.read = true
    unreadCount.value = Math.max(unreadCount.value - 1, 0)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '标记失败，请稍后重试'))
  }
}

async function handleReadAll(): Promise<void> {
  if (markingAll.value) {
    return
  }
  markingAll.value = true
  try {
    await markAllNotificationsRead()
    ElMessage.success('已全部标记为已读')
    await loadUnreadCount()
    if (unreadOnly.value) {
      pageNum.value = 1
    }
    await loadNotifications()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '操作失败，请稍后重试'))
  } finally {
    markingAll.value = false
  }
}

async function handleDelete(item: NotificationItem): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除通知「${item.title}」吗？删除后不可恢复。`, '删除通知', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteNotification(item.id)
    ElMessage.success('通知已删除')
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadUnreadCount()
    await loadNotifications()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

function canOpenBusiness(item: NotificationItem): boolean {
  if (item.businessId === null) {
    return false
  }
  return item.businessType === 'GROUP' || item.businessType === 'SHARE'
}

function openBusiness(item: NotificationItem): void {
  if (item.businessId === null) {
    return
  }
  if (!item.read) {
    void handleRead(item)
  }
  if (item.businessType === 'SHARE') {
    void router.push('/shared')
    return
  }
  const query = item.notifyType === 'GROUP_EXIT' ? { tab: 'exit-requests' } : {}
  void router.push({ path: `/groups/${item.businessId}`, query })
}
</script>

<template>
  <section class="notification-list">
    <header class="page-header">
      <div>
        <h2 class="page-title">站内通知</h2>
        <p class="page-desc">
          小组申请、审核结果、组内讨论与公告都会在这里提醒；未读通知会随处理自动消减。
        </p>
      </div>
      <el-button type="primary" :disabled="!hasUnread" :loading="markingAll" @click="handleReadAll">
        全部已读
      </el-button>
    </header>

    <el-card shadow="never" class="list-card">
      <div class="toolbar">
        <el-radio-group v-model="unreadOnly">
          <el-radio-button :value="false">全部</el-radio-button>
          <el-radio-button :value="true">仅未读</el-radio-button>
        </el-radio-group>
        <span class="toolbar-hint">未读 {{ unreadCount }} 条</span>
      </div>

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadNotifications">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadNotifications" />
        </template>
        <template #empty>
          <EmptyState
            :title="unreadOnly ? '没有未读通知' : '暂无通知'"
            :description="
              unreadOnly ? '切换到「全部」可以查看历史通知' : '加入小组并参与讨论后，相关提醒会出现在这里'
            "
          />
        </template>

        <ul class="notification-items">
          <li v-for="item in records" :key="item.id" class="notification-item" :class="{ 'is-unread': !item.read }">
            <div class="notification-item__head">
              <span v-if="!item.read" class="unread-dot" aria-hidden="true" />
              <span class="notification-item__title">{{ item.title }}</span>
              <el-tag size="small" type="info">{{ typeLabel(item.notifyType) }}</el-tag>
              <span class="notification-item__time">{{ formatDateTime(item.createdAt) }}</span>
            </div>
            <p v-if="item.content" class="notification-item__content">{{ item.content }}</p>
            <div class="notification-item__actions">
              <el-button v-if="canOpenBusiness(item)" link type="primary" @click="openBusiness(item)">
                查看小组
              </el-button>
              <el-button v-if="!item.read" link type="primary" @click="handleRead(item)">标记已读</el-button>
              <el-button link type="danger" @click="handleDelete(item)">删除</el-button>
            </div>
          </li>
        </ul>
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
  max-width: 720px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.list-card {
  border-radius: var(--radius-lg);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.notification-items {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.notification-item {
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.notification-item:hover {
  border-color: var(--color-border-strong);
}

.notification-item.is-unread {
  background-color: var(--color-bg-subtle);
}

.notification-item__head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.unread-dot {
  width: 6px;
  height: 6px;
  border-radius: var(--radius-pill);
  background-color: var(--color-primary);
}

.notification-item__title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.notification-item__time {
  margin-left: auto;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.notification-item__content {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}

.notification-item__actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
