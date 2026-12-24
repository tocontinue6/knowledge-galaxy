<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { useStartupFlow } from '@/composables/useStartupFlow'
import { authorizeOAuthLogin, authorizeZoteroLogin, fetchAuthProviders, sendEmailLoginCode } from '@/api/auth'
import { isApiError } from '@/request/error'
import type { AuthProviders, LoginPayload, OAuth2Provider } from '@/types/auth'

/** 演示账号，与后端 seed 数据一致，仅开发环境展示 */
const DEMO_EMAIL = 'demo@research.local'
const DEMO_PASSWORD = 'Demo@123456'
const HOME_PATH = '/dashboard'

const route = useRoute()
const session = useSessionStore()
const { continueAfterAuth } = useStartupFlow()

const formRef = ref<FormInstance>()
const submitting = ref(false)
const loginMode = ref<'password' | 'code'>('password')
const errorMessage = ref('')
const showDemoHint = import.meta.env.DEV

/** 第三方登录可用性：未配置凭证时禁用对应按钮 */
const providers = ref<AuthProviders>({
  password: true,
  emailCode: true,
  zotero: false,
  google: false,
  github: false,
})
const providersLoaded = ref(false)
const thirdPartyLoading = ref<'' | 'zotero' | OAuth2Provider>('')
const anyThirdPartyUnavailable = computed(
  () => providersLoaded.value && (!providers.value.zotero || !providers.value.google || !providers.value.github),
)

/** 邮箱验证码登录状态 */
const codeFormRef = ref<FormInstance>()
const codeSubmitting = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
const debugCode = ref<string | null>(null)
let countdownTimer = 0

const form = reactive<LoginPayload>({ email: '', password: '' })
const codeForm = reactive({ email: '', code: '' })

const rules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 8, message: '密码至少 8 位', trigger: 'blur' },
  ],
}

const codeRules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  code: [
    { required: true, message: '请输入验证码', trigger: 'blur' },
    { pattern: /^\d{6}$/, message: '验证码为 6 位数字', trigger: 'blur' },
  ],
}

/** 第三方登录失败时后端以 query 携带可读原因，这里直接展示 */
onMounted(async () => {
  const flag = route.query.zotero === 'error' || route.query.oauth === 'error'
  if (flag) {
    const message = route.query.message
    errorMessage.value =
      typeof message === 'string' && message ? message : '第三方登录失败，请重试'
  }
  try {
    providers.value = await fetchAuthProviders()
  } catch {
    // 可用性读取失败时保持第三方入口禁用，不影响邮箱密码登录
  } finally {
    providersLoaded.value = true
  }
})

onBeforeUnmount(() => {
  if (countdownTimer) {
    window.clearInterval(countdownTimer)
  }
})

/** 只接受站内相对路径，避免 redirect 参数被用于开放重定向 */
function resolveRedirect(): string {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect
  }
  return HOME_PATH
}

function busy(): boolean {
  return submitting.value || codeSubmitting.value || thirdPartyLoading.value !== ''
}

async function handleSubmit(): Promise<void> {
  if (busy() || !formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    await session.login({ email: form.email.trim(), password: form.password })
    await continueAfterAuth(resolveRedirect())
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '登录失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

function fillDemoAccount(): void {
  form.email = DEMO_EMAIL
  form.password = DEMO_PASSWORD
}

function startCountdown(): void {
  countdown.value = 60
  if (countdownTimer) {
    window.clearInterval(countdownTimer)
  }
  countdownTimer = window.setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      window.clearInterval(countdownTimer)
      countdownTimer = 0
    }
  }, 1000)
}

async function handleSendCode(): Promise<void> {
  if (sendingCode.value || countdown.value > 0 || busy()) {
    return
  }
  const email = codeForm.email.trim()
  if (!email) {
    errorMessage.value = '请先输入邮箱'
    return
  }
  sendingCode.value = true
  errorMessage.value = ''
  debugCode.value = null
  try {
    const result = await sendEmailLoginCode(email)
    debugCode.value = result.debugCode
    startCountdown()
    ElMessage.success(result.message)
  } catch (error) {
    errorMessage.value =
      isApiError(error) && error.message ? error.message : '验证码发送失败，请稍后重试'
  } finally {
    sendingCode.value = false
  }
}

async function handleCodeLogin(): Promise<void> {
  if (busy() || !codeFormRef.value) {
    return
  }
  const valid = await codeFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  codeSubmitting.value = true
  errorMessage.value = ''
  try {
    await session.loginWithEmailCode({ email: codeForm.email.trim(), code: codeForm.code.trim() })
    await continueAfterAuth(resolveRedirect())
  } catch (error) {
    errorMessage.value =
      isApiError(error) && error.message ? error.message : '登录失败，请稍后重试'
  } finally {
    codeSubmitting.value = false
  }
}

/** 使用 Zotero 登录：获取 Zotero 授权地址后整页跳转 */
async function handleZoteroLogin(): Promise<void> {
  if (busy() || !providers.value.zotero) {
    return
  }
  thirdPartyLoading.value = 'zotero'
  errorMessage.value = ''
  try {
    const result = await authorizeZoteroLogin()
    window.location.href = result.authorizeUrl
  } catch (error) {
    errorMessage.value =
      isApiError(error) && error.message ? error.message : '无法发起 Zotero 登录，请稍后重试'
    thirdPartyLoading.value = ''
  }
}

/** 使用 Google / GitHub 登录：获取授权地址后整页跳转 */
async function handleOAuthLogin(provider: OAuth2Provider): Promise<void> {
  if (busy() || !providers.value[provider]) {
    return
  }
  thirdPartyLoading.value = provider
  errorMessage.value = ''
  try {
    const result = await authorizeOAuthLogin(provider)
    window.location.href = result.authorizeUrl
  } catch (error) {
    const label = provider === 'google' ? 'Google' : 'GitHub'
    errorMessage.value =
      isApiError(error) && error.message ? error.message : `无法发起 ${label} 登录，请稍后重试`
    thirdPartyLoading.value = ''
  }
}
</script>

<template>
  <div class="auth-form">
    <h2 class="form-title">欢迎回到 ResearchOS</h2>
    <p class="form-desc">
      {{ loginMode === 'password' ? '让文献、知识与证据，在同一个研究空间中连接。' : '使用邮箱验证码登录，未注册邮箱验证通过后将自动创建账号。' }}
    </p>

    <div class="mode-tabs" role="tablist">
      <button
        type="button"
        class="mode-tab"
        :class="{ 'is-active': loginMode === 'password' }"
        role="tab"
        :aria-selected="loginMode === 'password'"
        @click="loginMode = 'password'"
      >
        密码登录
      </button>
      <button
        type="button"
        class="mode-tab"
        :class="{ 'is-active': loginMode === 'code' }"
        role="tab"
        :aria-selected="loginMode === 'code'"
        @click="loginMode = 'code'"
      >
        验证码登录
      </button>
    </div>

    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-alert
      v-if="debugCode"
      class="form-alert"
      :title="`开发环境验证码：${debugCode}`"
      type="info"
      :closable="false"
      show-icon
    />

    <el-form
      v-if="loginMode === 'password'"
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      @submit.prevent="handleSubmit"
    >
      <el-form-item label="邮箱" prop="email">
        <el-input
          v-model="form.email"
          placeholder="name@example.com"
          autocomplete="username"
          clearable
        />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="form.password"
          type="password"
          placeholder="请输入密码"
          autocomplete="current-password"
          show-password
        />
      </el-form-item>
      <el-button
        type="primary"
        native-type="submit"
        class="form-action"
        :loading="submitting"
        :disabled="busy()"
      >
        {{ submitting ? '登录中' : '登录' }}
      </el-button>
    </el-form>

    <el-form
      v-else
      ref="codeFormRef"
      :model="codeForm"
      :rules="codeRules"
      label-position="top"
      @submit.prevent="handleCodeLogin"
    >
      <el-form-item label="邮箱" prop="email">
        <el-input
          v-model="codeForm.email"
          placeholder="name@example.com"
          autocomplete="username"
          clearable
        />
      </el-form-item>
      <el-form-item label="验证码" prop="code">
        <div class="code-row">
          <el-input v-model="codeForm.code" maxlength="6" placeholder="6 位数字验证码" />
          <el-button
            :disabled="countdown > 0 || sendingCode || busy()"
            :loading="sendingCode"
            @click="handleSendCode"
          >
            {{ countdown > 0 ? `${countdown}s 后重发` : '发送验证码' }}
          </el-button>
        </div>
      </el-form-item>
      <el-button
        type="primary"
        native-type="submit"
        class="form-action"
        :loading="codeSubmitting"
        :disabled="busy()"
      >
        {{ codeSubmitting ? '登录中' : '验证码登录' }}
      </el-button>
    </el-form>

    <div class="form-divider"><span>或使用第三方账号登录</span></div>
    <div class="third-party-grid">
      <el-button
        class="third-party-button"
        :loading="thirdPartyLoading === 'zotero'"
        :disabled="busy() || !providers.zotero"
        :title="providers.zotero ? '' : '服务端尚未配置 Zotero OAuth 凭证'"
        data-feature="zotero.login"
        @click="handleZoteroLogin"
      >
        <span class="third-party-label">
          <svg class="third-party-icon" viewBox="0 0 20 20" aria-hidden="true">
            <rect x="0.75" y="0.75" width="18.5" height="18.5" rx="5" fill="#FFFFFF" stroke="#E1E6EE" />
            <path
              d="M6 6.2h8.2v1.9L8.6 13.6h5.6v1.7H6v-1.9l5.6-5.5H6z"
              fill="#CC2936"
            />
          </svg>
          Zotero
        </span>
      </el-button>
      <el-button
        class="third-party-button"
        :loading="thirdPartyLoading === 'google'"
        :disabled="busy() || !providers.google"
        :title="providers.google ? '' : '服务端尚未配置 Google OAuth 凭证'"
        data-feature="oauth.login.google"
        @click="handleOAuthLogin('google')"
      >
        <span class="third-party-label">
          <svg class="third-party-icon" viewBox="0 0 48 48" aria-hidden="true">
            <path
              fill="#EA4335"
              d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
            />
            <path
              fill="#4285F4"
              d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
            />
            <path
              fill="#FBBC05"
              d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
            />
            <path
              fill="#34A853"
              d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
            />
          </svg>
          Google
        </span>
      </el-button>
      <el-button
        class="third-party-button"
        :loading="thirdPartyLoading === 'github'"
        :disabled="busy() || !providers.github"
        :title="providers.github ? '' : '服务端尚未配置 GitHub OAuth 凭证'"
        data-feature="oauth.login.github"
        @click="handleOAuthLogin('github')"
      >
        <span class="third-party-label">
          <svg class="third-party-icon" viewBox="0 0 16 16" aria-hidden="true">
            <path
              fill="#24292F"
              d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z"
            />
          </svg>
          GitHub
        </span>
      </el-button>
    </div>
    <p v-if="anyThirdPartyUnavailable" class="third-party-hint">
      灰色按钮表示服务端尚未配置对应登录凭证，配置后即可使用。
    </p>
    <p v-if="showDemoHint" class="demo-hint">
      演示账号：{{ DEMO_EMAIL }} / {{ DEMO_PASSWORD }}
      <el-button link type="primary" @click="fillDemoAccount">一键填入</el-button>
    </p>
    <RouterLink class="form-link" to="/auth/register">没有账号？去注册</RouterLink>
    <RouterLink class="form-link" to="/auth/forgot-password">忘记密码？通过邮箱重置</RouterLink>
  </div>
</template>

<style scoped>
.form-title {
  margin: 0 0 var(--space-2);
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  text-align: center;
}

.form-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.mode-tabs {
  display: flex;
  gap: var(--space-1);
  padding: 3px;
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.mode-tab {
  flex: 1;
  padding: 7px 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition: background-color 0.2s, color 0.2s;
}

.mode-tab.is-active {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
  background-color: var(--color-bg-card, #fff);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.06);
}

.form-alert {
  margin-bottom: var(--space-4);
}

.form-action {
  width: 100%;
}

.code-row {
  display: flex;
  gap: var(--space-2);
  width: 100%;
}

.form-divider {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin: var(--space-4) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.form-divider::before,
.form-divider::after {
  flex: 1;
  height: 1px;
  content: '';
  background-color: var(--color-border);
}

.third-party-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}

.third-party-button {
  width: 100%;
  height: 42px;
  margin-left: 0 !important;
  color: #3d4c63;
  font-weight: 600;
  background-color: var(--color-bg-surface);
  border-color: var(--color-border);
  border-radius: var(--radius-md);
}

.third-party-label {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  line-height: 1;
}

.third-party-icon {
  flex: none;
  width: 18px;
  height: 18px;
}

.third-party-button:hover:not(.is-disabled) {
  color: var(--color-primary);
  background-color: var(--color-primary-light-9);
  border-color: var(--color-border-strong);
}

.third-party-button.is-disabled {
  color: var(--color-text-secondary);
  background-color: var(--color-bg-surface);
  border-color: var(--color-border);
  opacity: 0.82;
}

.third-party-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.demo-hint {
  margin: var(--space-4) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.form-link {
  display: inline-block;
  margin-top: var(--space-4);
  font-size: var(--font-size-sm);
}
</style>
