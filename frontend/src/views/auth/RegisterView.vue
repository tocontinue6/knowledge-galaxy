<script setup lang="ts">
import { reactive, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { useStartupFlow } from '@/composables/useStartupFlow'
import { isApiError } from '@/request/error'
import type { RegisterPayload } from '@/types/auth'

/** 注册表单：确认密码只在本地校验，不提交给后端 */
interface RegisterForm extends RegisterPayload {
  confirmPassword: string
}

const HOME_PATH = '/dashboard'

const session = useSessionStore()
const { continueAfterAuth } = useStartupFlow()

const formRef = ref<FormInstance>()
const submitting = ref(false)
const errorMessage = ref('')

const form = reactive<RegisterForm>({
  email: '',
  displayName: '',
  password: '',
  confirmPassword: '',
})

/** 两次密码一致性校验，避免把不一致的请求发到后端 */
function validateConfirmPassword(
  _rule: unknown,
  value: string,
  callback: (error?: string | Error) => void,
): void {
  if (value !== form.password) {
    callback(new Error('两次输入的密码不一致'))
    return
  }
  callback()
}

const rules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  displayName: [
    { required: true, message: '请输入显示名', trigger: 'blur' },
    { min: 2, max: 32, message: '显示名长度需为 2-32 个字符', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 8, message: '密码至少 8 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' },
  ],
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
    // 注册接口直接返回令牌，等同于自动登录
    await session.register({
      email: form.email.trim(),
      displayName: form.displayName.trim(),
      password: form.password,
    })
    await continueAfterAuth(HOME_PATH, { firstTime: true })
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '注册失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-form">
    <h2 class="form-title">注册</h2>
    <p class="form-desc">创建账号后即可使用项目、文献与知识库能力。</p>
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
      <el-form-item label="显示名" prop="displayName">
        <el-input v-model="form.displayName" placeholder="用于界面展示的名称" clearable />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="form.password"
          type="password"
          placeholder="至少 8 位"
          autocomplete="new-password"
          show-password
        />
      </el-form-item>
      <el-form-item label="确认密码" prop="confirmPassword">
        <el-input
          v-model="form.confirmPassword"
          type="password"
          placeholder="请再次输入密码"
          autocomplete="new-password"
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
        {{ submitting ? '注册中' : '注册' }}
      </el-button>
    </el-form>
    <RouterLink class="form-link" to="/auth/login">已有账号？去登录</RouterLink>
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

.form-link {
  display: inline-block;
  margin-top: var(--space-4);
  font-size: var(--font-size-sm);
}
</style>
