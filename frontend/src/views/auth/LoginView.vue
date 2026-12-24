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
        使用 Zotero 登录
      </el-button>
      <el-button
        class="third-party-button"
        :loading="thirdPartyLoading === 'google'"
        :disabled="busy() || !providers.google"
        :title="providers.google ? '' : '服务端尚未配置 Google OAuth 凭证'"
        data-feature="oauth.login.google"
        @click="handleOAuthLogin('google')"
      >
        使用 Google 登录
      </el-button>
      <el-button
        class="third-party-button"
        :loading="thirdPartyLoading === 'github'"
        :disabled="busy() || !providers.github"
        :title="providers.github ? '' : '服务端尚未配置 GitHub OAuth 凭证'"
        data-feature="oauth.login.github"
        @click="handleOAuthLogin('github')"
      >
        使用 GitHub 登录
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
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.third-party-button {
  width: 100%;
  margin-left: 0 !important;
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
