<script setup lang="ts">
import { reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { isApiError } from '@/request/error'
import type { LoginPayload } from '@/types/auth'

/** 演示账号，与后端 seed 数据一致，仅开发环境展示 */
const DEMO_EMAIL = 'demo@research.local'
const DEMO_PASSWORD = 'Demo@123456'
const HOME_PATH = '/dashboard'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()

const formRef = ref<FormInstance>()
const submitting = ref(false)
const errorMessage = ref('')
const showDemoHint = import.meta.env.DEV

const form = reactive<LoginPayload>({ email: '', password: '' })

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

/** 只接受站内相对路径，避免 redirect 参数被用于开放重定向 */
function resolveRedirect(): string {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect
  }
  return HOME_PATH
}

async function handleSubmit(): Promise<void> {
  if (submitting.value || !formRef.value) {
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
    await router.replace(resolveRedirect())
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
</script>

<template>
  <div class="auth-form">
    <h2 class="form-title">登录</h2>
    <p class="form-desc">使用邮箱与密码进入科研工作台。</p>
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-form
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
        :disabled="submitting"
      >
        {{ submitting ? '登录中' : '登录' }}
      </el-button>
    </el-form>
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
  margin: 0 0 var(--space-5);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.form-alert {
  margin-bottom: var(--space-4);
}

.form-action {
  width: 100%;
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
