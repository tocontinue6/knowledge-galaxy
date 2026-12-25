<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  authorizeZoteroBind,
  authorizeZoteroConnection,
  connectZoteroApiKey,
  disconnectZotero,
  fetchZoteroConnections,
  fetchZoteroIdentities,
  reauthorizeZoteroConnection,
  syncZoteroConnection,
  unbindZoteroIdentity,
} from '@/api/zotero'
import { setLoginEmail } from '@/api/settings'
import { isApiError } from '@/request/error'
import type { ZoteroConnection, ZoteroConnectionStatus, ZoteroIdentitiesResult } from '@/types/zotero'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 第三方服务 · Zotero 卡片：
 * - 文献库连接：发起授权连接、重新授权、断开连接、开发环境 API Key 连接；
 * - 登录方式：绑定/解绑 Zotero 登录身份，无邮箱账号可补设登录邮箱。
 * 凭据仅保存在服务端，本组件不接触也不展示任何明文或密文。
 */
const loading = ref(false)
const error = ref('')
const connections = ref<ZoteroConnection[]>([])
const devApiKeyEnabled = ref(false)
const identityResult = ref<ZoteroIdentitiesResult | null>(null)
const busyAction = ref('')
const apiKeyInput = ref('')
const apiKeySubmitting = ref(false)
const emailInput = ref('')
const emailSubmitting = ref(false)
const syncingId = ref<number | null>(null)
let syncPollTimer = 0

const identities = computed(() => identityResult.value?.identities ?? [])
const hasEmail = computed(() => identityResult.value?.hasEmail ?? false)
const hasPassword = computed(() => identityResult.value?.hasPassword ?? false)
const missingLoginHint = computed(() => {
  if (identities.value.length === 0 || (hasEmail.value && hasPassword.value)) {
    return ''
  }
  const parts: string[] = []
  if (!hasEmail.value) {
    parts.push('登录邮箱')
  }
  if (!hasPassword.value) {
    parts.push('登录密码')
  }
  return `当前账号缺少${parts.join('与')}，解绑 Zotero 登录前需先补齐其他登录方式。`
})

function statusLabel(status: ZoteroConnectionStatus): string {
  switch (status) {
    case 'ACTIVE':
      return '已连接'
    case 'EXPIRED':
      return '授权已过期'
    case 'REVOKED':
      return '已断开'
    case 'ERROR':
      return '连接异常'
    default:
      return status
  }
}

function statusClass(status: ZoteroConnectionStatus): string {
  if (status === 'ACTIVE') {
    return 'is-active'
  }
  if (status === 'ERROR' || status === 'EXPIRED') {
    return 'is-warn'
  }
  return 'is-muted'
}

function scopeLabel(scope: string | null): string {
  if (!scope) {
    return '读取文献库'
  }
  const labels: Record<string, string> = {
    'library:read': '读取文献库',
    'library:write': '写入文献库',
    files: '读取附件',
  }
  return scope
    .split(',')
    .map((item) => labels[item.trim()] ?? item.trim())
    .join('、')
}

function formatTime(value: string | null): string {
  if (!value) {
    return '暂无'
  }
  return value.replace('T', ' ').slice(0, 16)
}

function syncStatusLabel(status: string | null): string {
  switch (status) {
    case 'RUNNING':
      return '同步中'
    case 'SYNCED':
      return '已同步'
    case 'FAILED':
      return '同步失败'
    default:
      return status ?? ''
  }
}

function stopSyncPoll(): void {
  if (syncPollTimer) {
    window.clearTimeout(syncPollTimer)
    syncPollTimer = 0
  }
}

/** 同步为异步任务：轮询连接列表直到本次同步刷新了 lastSyncAt 或状态变为失败 */
function pollSync(integrationId: number, previousSyncAt: string | null, deadline: number): void {
  stopSyncPoll()
  syncPollTimer = window.setTimeout(async () => {
    try {
      const result = await fetchZoteroConnections()
      connections.value = result.connections
      devApiKeyEnabled.value = result.devApiKeyEnabled
      const current = result.connections.find((item) => item.id === integrationId)
      const status = current?.lastSyncStatus
      const syncAtChanged =
        Boolean(current?.lastSyncAt) && current?.lastSyncAt !== previousSyncAt
      if (status === 'SYNCED' && syncAtChanged) {
        syncingId.value = null
        ElMessage.success(current?.lastSyncMessage || '同步完成')
        return
      }
      if (status === 'FAILED') {
        syncingId.value = null
        ElMessage.warning(current?.lastSyncMessage || '同步失败，请稍后重试')
        return
      }
      if (Date.now() > deadline) {
        syncingId.value = null
        ElMessage.info('同步仍在进行，可稍后点击刷新查看结果')
        return
      }
      pollSync(integrationId, previousSyncAt, deadline)
    } catch {
      syncingId.value = null
    }
  }, 1500)
}

async function handleSync(item: ZoteroConnection): Promise<void> {
  if (syncingId.value || busyAction.value) {
    return
  }
  const previousSyncAt = item.lastSyncAt
  syncingId.value = item.id
  try {
    await syncZoteroConnection(item.id)
    ElMessage.success('同步任务已创建')
    pollSync(item.id, previousSyncAt, Date.now() + 60000)
  } catch (err) {
    syncingId.value = null
    ElMessage.error(resolveError(err, '发起同步失败，请稍后重试'))
  }
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [connectionResult, identityData] = await Promise.all([
      fetchZoteroConnections(),
      fetchZoteroIdentities(),
    ])
    connections.value = connectionResult.connections
    devApiKeyEnabled.value = connectionResult.devApiKeyEnabled
    identityResult.value = identityData
  } catch (err) {
    error.value = isApiError(err) && err.message ? err.message : '加载 Zotero 连接信息失败'
  } finally {
    loading.value = false
  }
}

function resolveError(err: unknown, fallback: string): string {
  return isApiError(err) && err.message ? err.message : fallback
}

/** 跳转到 Zotero 授权页 */
function redirectToAuthorize(authorizeUrl: string): void {
  window.location.href = authorizeUrl
}

async function handleConnect(): Promise<void> {
  if (busyAction.value) {
    return
  }
  busyAction.value = 'connect'
  try {
    const result = await authorizeZoteroConnection()
    redirectToAuthorize(result.authorizeUrl)
  } catch (err) {
    ElMessage.error(resolveError(err, '无法发起 Zotero 授权，请稍后重试'))
    busyAction.value = ''
  }
}

async function handleReauthorize(item: ZoteroConnection): Promise<void> {
  if (busyAction.value) {
    return
  }
  busyAction.value = `reauth-${item.id}`
  try {
    const result = await reauthorizeZoteroConnection(item.id)
    redirectToAuthorize(result.authorizeUrl)
  } catch (err) {
    ElMessage.error(resolveError(err, '无法发起重新授权，请稍后重试'))
    busyAction.value = ''
  }
}

async function handleDisconnect(item: ZoteroConnection): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '断开后不再读取该 Zotero 账号的文献库；已导入的论文、文件与批注会保留，不受影响。',
      '断开 Zotero 连接',
      { type: 'warning', confirmButtonText: '断开连接', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  busyAction.value = `disconnect-${item.id}`
  try {
    await disconnectZotero(item.id)
    ElMessage.success('已断开 Zotero 连接')
    await load()
  } catch (err) {
    ElMessage.error(resolveError(err, '断开连接失败，请稍后重试'))
  } finally {
    busyAction.value = ''
  }
}

async function handleApiKeyConnect(): Promise<void> {
  const apiKey = apiKeyInput.value.trim()
  if (!apiKey) {
    ElMessage.warning('请输入 Zotero API Key')
    return
  }
  if (apiKeySubmitting.value) {
    return
  }
  apiKeySubmitting.value = true
  try {
    await connectZoteroApiKey(apiKey)
    ElMessage.success('已使用 API Key 连接 Zotero')
    apiKeyInput.value = ''
    await load()
  } catch (err) {
    ElMessage.error(resolveError(err, 'API Key 连接失败，请检查 Key 是否有效'))
  } finally {
    apiKeySubmitting.value = false
  }
}

async function handleBind(): Promise<void> {
  if (busyAction.value) {
    return
  }
  busyAction.value = 'bind'
  try {
    const result = await authorizeZoteroBind()
    redirectToAuthorize(result.authorizeUrl)
  } catch (err) {
    ElMessage.error(resolveError(err, '无法发起 Zotero 绑定，请稍后重试'))
    busyAction.value = ''
  }
}

async function handleUnbind(): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '解绑后将不能再使用该 Zotero 身份登录 ResearchOS；文献库连接与已导入数据不受影响。',
      '解绑 Zotero 登录',
      { type: 'warning', confirmButtonText: '解绑', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  busyAction.value = 'unbind'
  try {
    await unbindZoteroIdentity()
    ElMessage.success('已解绑 Zotero 登录身份')
    await load()
  } catch (err) {
    ElMessage.error(resolveError(err, '解绑失败，请稍后重试'))
  } finally {
    busyAction.value = ''
  }
}

async function handleSetEmail(): Promise<void> {
  const email = emailInput.value.trim()
  if (!email) {
    ElMessage.warning('请输入登录邮箱')
    return
  }
  if (emailSubmitting.value) {
    return
  }
  emailSubmitting.value = true
  try {
    await setLoginEmail(email)
    ElMessage.success('登录邮箱已设置')
    emailInput.value = ''
    await load()
  } catch (err) {
    ElMessage.error(resolveError(err, '设置登录邮箱失败，请稍后重试'))
  } finally {
    emailSubmitting.value = false
  }
}

onMounted(() => {
  void load()
})

onBeforeUnmount(() => {
  stopSyncPoll()
})
</script>

<template>
  <el-card shadow="never" class="settings-card zotero-card" data-feature="zotero.connection.card">
    <template #header>
      <div class="zotero-card-head">
        <span>第三方服务 · Zotero</span>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </template>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="zotero-alert" />
    <p class="card-hint">
      连接 Zotero 后可读取你的文献库并导入论文与批注；连接是可选项，不影响本地上传、阅读与批注。凭据仅保存在服务端，不会回显。
    </p>

    <div class="zotero-section">
      <div class="section-head">
        <h3 class="section-title">文献库连接</h3>
        <el-button
          size="small"
          type="primary"
          :loading="busyAction === 'connect'"
          data-feature="zotero.connection.connect"
          @click="handleConnect"
        >
          连接 Zotero 文献库
        </el-button>
      </div>
      <LoadingSkeleton v-if="loading && connections.length === 0" :rows="2" />
      <p v-else-if="connections.length === 0" class="empty-line">尚未连接 Zotero 文献库</p>
      <ul v-else class="connection-list">
        <li v-for="item in connections" :key="item.id" class="connection-item">
          <div class="connection-main">
            <div class="connection-title">
              <span class="connection-name">
                {{ item.externalUsername || `Zotero 用户 ${item.externalUserId}` }}
              </span>
              <span class="status-badge" :class="statusClass(item.status)">
                {{ statusLabel(item.status) }}
              </span>
              <span v-if="item.credentialType === 'API_KEY'" class="status-badge is-dev">
                开发 API Key
              </span>
            </div>
            <p class="connection-meta">
              授权范围：{{ scopeLabel(item.permissionScope) }} · 最近同步：{{
                formatTime(item.lastSyncAt)
              }}<template v-if="item.lastSyncStatus">
                （{{ syncStatusLabel(item.lastSyncStatus) }}）</template
              >
            </p>
            <p v-if="item.lastSyncMessage" class="connection-meta">{{ item.lastSyncMessage }}</p>
          </div>
          <div v-if="item.status !== 'REVOKED'" class="connection-actions">
            <el-button
              v-if="item.status === 'ACTIVE'"
              link
              type="primary"
              size="small"
              :loading="syncingId === item.id"
              data-feature="zotero.sync"
              @click="handleSync(item)"
            >
              立即同步
            </el-button>
            <el-button
              link
              type="primary"
              size="small"
              :loading="busyAction === `reauth-${item.id}`"
              @click="handleReauthorize(item)"
            >
              重新授权
            </el-button>
            <el-button
              link
              type="danger"
              size="small"
              :loading="busyAction === `disconnect-${item.id}`"
              @click="handleDisconnect(item)"
            >
              断开连接
            </el-button>
          </div>
        </li>
      </ul>

      <div v-if="devApiKeyEnabled" class="api-key-box" data-feature="zotero.connection.api-key">
        <p class="field-label">开发环境 API Key 连接</p>
        <div class="inline-form">
          <el-input
            v-model="apiKeyInput"
            size="small"
            type="password"
            show-password
            maxlength="255"
            placeholder="粘贴 Zotero API Key（仅开发/测试环境）"
          />
          <el-button size="small" :loading="apiKeySubmitting" @click="handleApiKeyConnect">
            使用 API Key 连接
          </el-button>
        </div>
        <p class="card-hint">该入口仅在 dev/test 且开启开关时可用，生产环境已关闭。</p>
      </div>
    </div>

    <div class="zotero-section">
      <div class="section-head">
        <h3 class="section-title">Zotero 登录方式</h3>
        <el-button
          v-if="identities.length === 0"
          size="small"
          :loading="busyAction === 'bind'"
          data-feature="zotero.identity.bind"
          @click="handleBind"
        >
          绑定 Zotero 登录
        </el-button>
        <el-button v-else size="small" :loading="busyAction === 'unbind'" @click="handleUnbind">
          解绑 Zotero 登录
        </el-button>
      </div>
      <p v-if="identities.length === 0" class="empty-line">
        未绑定 Zotero 登录身份；绑定后可使用 Zotero 账号登录 ResearchOS（登录不授予文献库读取权限）
      </p>
      <ul v-else class="identity-list">
        <li v-for="identity in identities" :key="identity.id" class="identity-item">
          <span>Zotero：{{ identity.providerUsername || identity.providerUserId }}</span>
          <span class="identity-meta">绑定于 {{ formatTime(identity.createdAt) }}</span>
        </li>
      </ul>
      <p v-if="missingLoginHint" class="unbind-hint">{{ missingLoginHint }}</p>
      <div v-if="identities.length > 0 && !hasEmail" class="email-box">
        <p class="field-label">补设登录邮箱</p>
        <div class="inline-form">
          <el-input
            v-model="emailInput"
            size="small"
            maxlength="128"
            placeholder="name@example.com"
          />
          <el-button size="small" :loading="emailSubmitting" @click="handleSetEmail">
            保存邮箱
          </el-button>
        </div>
      </div>
      <p v-if="identities.length > 0 && !hasPassword" class="card-hint">
        当前账号尚未设置密码，可在「账户」设置的账号信息中设置登录密码。
      </p>
    </div>
  </el-card>
</template>

<style scoped>
.zotero-card {
  border-radius: var(--radius-lg);
}

.zotero-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.zotero-alert {
  margin-bottom: var(--space-3);
}

.card-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.zotero-section {
  padding-top: var(--space-4);
  margin-top: var(--space-4);
  border-top: 1px solid var(--color-border);
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.section-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.empty-line {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.connection-list,
.identity-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: var(--space-2) 0 0;
  list-style: none;
}

.connection-item {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.connection-main {
  min-width: 0;
}

.connection-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.connection-name {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.connection-meta {
  margin: 4px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.status-badge {
  padding: 1px 6px;
  font-size: 10px;
  line-height: 1.5;
  border-radius: 999px;
}

.status-badge.is-active {
  color: var(--color-success);
  background-color: var(--color-success-soft);
}

.status-badge.is-warn {
  color: var(--color-danger);
  background-color: var(--color-danger-soft);
}

.status-badge.is-muted,
.status-badge.is-dev {
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
}

.connection-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: var(--space-1);
}

.api-key-box,
.email-box {
  padding: var(--space-3);
  margin-top: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.field-label {
  margin: 0 0 6px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.inline-form {
  display: flex;
  gap: var(--space-2);
}

.inline-form .el-input {
  flex: 1;
}

.identity-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.identity-meta {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.unbind-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-warning);
}
</style>
