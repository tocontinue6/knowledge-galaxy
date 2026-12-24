<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  authorizeOAuthBind,
  fetchAuthProviders,
  fetchLoginIdentities,
  unbindLoginIdentity,
} from '@/api/auth'
import { isApiError } from '@/request/error'
import type {
  AuthProviders,
  LoginIdentitiesResult,
  LoginIdentity,
  OAuth2Provider,
} from '@/types/auth'

/**
 * 第三方登录方式 · Google / GitHub 卡片：
 * 支持绑定与解绑，解绑时保留至少一种登录方式（登录邮箱或其他第三方身份）。
 * Zotero 登录绑定与文献库连接仍由 Zotero 卡片管理。
 */
const loading = ref(false)
const error = ref('')
const providers = ref<AuthProviders | null>(null)
const identitiesResult = ref<LoginIdentitiesResult | null>(null)
const busyAction = ref('')

const identities = computed(() => identitiesResult.value?.identities ?? [])
const hasEmail = computed(() => identitiesResult.value?.hasEmail ?? false)

const providersList: Array<{ key: OAuth2Provider; label: string; env: string }> = [
  { key: 'google', label: 'Google', env: 'GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET' },
  { key: 'github', label: 'GitHub', env: 'GITHUB_CLIENT_ID / GITHUB_CLIENT_SECRET' },
]

function identityOf(provider: OAuth2Provider): LoginIdentity | undefined {
  const key = provider.toUpperCase()
  return identities.value.find((item) => item.provider === key)
}

function providerConfigured(provider: OAuth2Provider): boolean {
  return providers.value ? providers.value[provider] : false
}

function formatTime(value: string | null): string {
  if (!value) {
    return '暂无'
  }
  return value.replace('T', ' ').slice(0, 16)
}

function resolveError(err: unknown, fallback: string): string {
  return isApiError(err) && err.message ? err.message : fallback
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [providerData, identityData] = await Promise.all([
      fetchAuthProviders(),
      fetchLoginIdentities(),
    ])
    providers.value = providerData
    identitiesResult.value = identityData
  } catch (err) {
    error.value = resolveError(err, '加载第三方登录信息失败')
  } finally {
    loading.value = false
  }
}

async function handleBind(provider: OAuth2Provider): Promise<void> {
  if (busyAction.value) {
    return
  }
  busyAction.value = `bind-${provider}`
  try {
    const result = await authorizeOAuthBind(provider)
    window.location.href = result.authorizeUrl
  } catch (err) {
    ElMessage.error(resolveError(err, '无法发起第三方账号绑定，请稍后重试'))
    busyAction.value = ''
  }
}

async function handleUnbind(provider: OAuth2Provider, label: string): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `解绑后将不能再使用该 ${label} 账号登录 ResearchOS；其他登录方式与已导入数据不受影响。`,
      `解绑 ${label} 登录`,
      { type: 'warning', confirmButtonText: '解绑', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  busyAction.value = `unbind-${provider}`
  try {
    await unbindLoginIdentity(provider.toUpperCase())
    ElMessage.success(`已解绑 ${label} 登录身份`)
    await load()
  } catch (err) {
    ElMessage.error(resolveError(err, '解绑失败，请稍后重试'))
  } finally {
    busyAction.value = ''
  }
}

onMounted(() => {
  void load()
})
</script>

<template>
  <el-card shadow="never" class="settings-card oauth-card" data-feature="oauth.identity.card">
    <template #header>
      <div class="oauth-card-head">
        <span>第三方登录 · Google / GitHub</span>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </template>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="oauth-alert" />
    <p class="card-hint">
      绑定后可使用对应第三方账号登录 ResearchOS；解绑前需保留至少一种登录方式（登录邮箱或其他第三方身份）。
    </p>

    <ul class="identity-list">
      <li v-for="item in providersList" :key="item.key" class="identity-row">
        <div class="identity-main">
          <span class="identity-name">{{ item.label }}</span>
          <template v-if="identityOf(item.key)">
            <span class="identity-bound">
              {{ identityOf(item.key)?.providerUsername || identityOf(item.key)?.providerUserId }}
            </span>
            <span class="identity-meta">
              绑定于 {{ formatTime(identityOf(item.key)?.createdAt ?? null) }}
            </span>
          </template>
          <span v-else class="identity-meta">未绑定</span>
        </div>
        <div class="identity-actions">
          <el-button
            v-if="identityOf(item.key)"
            size="small"
            :loading="busyAction === `unbind-${item.key}`"
            :disabled="busyAction !== ''"
            @click="handleUnbind(item.key, item.label)"
          >
            解绑
          </el-button>
          <el-button
            v-else
            size="small"
            type="primary"
            :loading="busyAction === `bind-${item.key}`"
            :disabled="busyAction !== '' || !providerConfigured(item.key)"
            :title="providerConfigured(item.key) ? '' : `服务端尚未配置 ${item.env}`"
            @click="handleBind(item.key)"
          >
            绑定 {{ item.label }}
          </el-button>
        </div>
      </li>
    </ul>

    <p v-if="providers && (!providers.google || !providers.github)" class="card-hint">
      灰色按钮表示服务端尚未配置对应 OAuth 凭证（
      {{ !providers.google ? 'GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET' : 'GITHUB_CLIENT_ID / GITHUB_CLIENT_SECRET' }}
      ），配置后即可绑定。
    </p>
    <p v-if="identitiesResult && !hasEmail" class="unbind-hint">
      当前账号尚未设置登录邮箱，解绑第三方登录前请先设置邮箱或保留其他第三方身份。
    </p>
  </el-card>
</template>

<style scoped>
.oauth-card {
  border-radius: var(--radius-lg);
}

.oauth-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.oauth-alert {
  margin-bottom: var(--space-3);
}

.card-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.identity-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: var(--space-3) 0;
  list-style: none;
}

.identity-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.identity-main {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.identity-name {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.identity-bound {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.identity-meta {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.identity-actions {
  flex: none;
}

.unbind-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-warning);
}
</style>
