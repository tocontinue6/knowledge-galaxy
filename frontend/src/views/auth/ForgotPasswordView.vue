<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { requestPasswordReset, resetPassword } from '@/api/auth'
import { isApiError } from '@/request/error'

const router = useRouter()

const step = ref(1)
const sending = ref(false)
const resetting = ref(false)
const errorMessage = ref('')
const debugCode = ref<string | null>(null)
const countdown = ref(0)

const form = reactive({
  email: '',
  code: '',
  newPassword: '',
  confirmPassword: '',
})

let timer = 0

const canSend = computed(() => form.email.trim().length > 0 && countdown.value === 0 && !sending.value)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function startCountdown(): void {
  countdown.value = 60
  timer = window.setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      window.clearInterval(timer)
    }
  }, 1000)
}

async function sendCode(): Promise<void> {
  if (!canSend.value) {
    return
  }
  sending.value = true
  errorMessage.value = ''
  try {
    const result = await requestPasswordReset(form.email.trim())
    debugCode.value = result.debugCode
    step.value = 2
    startCountdown()
    ElMessage.success(result.message)
  } catch (error) {
    errorMessage.value = messageOf(error, '验证码发送失败，请稍后重试')
  } finally {
    sending.value = false
  }
}

async function submitReset(): Promise<void> {
  if (resetting.value) {
    return
  }
  if (!/^\d{6}$/.test(form.code.trim())) {
    errorMessage.value = '请输入 6 位数字验证码'
    return
  }
  if (form.newPassword.length < 8 || form.newPassword.length > 64) {
    errorMessage.value = '新密码长度需在 8-64 之间'
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    errorMessage.value = '两次输入的新密码不一致'
    return
  }
  resetting.value = true
  errorMessage.value = ''
  try {
    await resetPassword({
      email: form.email.trim(),
      code: form.code.trim(),
      newPassword: form.newPassword,
    })
    ElMessage.success('密码已重置，请使用新密码登录')
    await router.push({ name: 'auth-login' })
  } catch (error) {
    errorMessage.value = messageOf(error, '密码重置失败，请检查验证码')
  } finally {
    resetting.value = false
  }
}

onBeforeUnmount(() => {
  if (timer) {
    window.clearInterval(timer)
  }
})
</script>

<template>
  <div class="auth-form">
    <h2 class="form-title">找回密码</h2>
    <p class="form-desc">
      {{ step === 1 ? '输入注册邮箱，我们会发送 6 位验证码。' : '输入验证码并设置新密码。' }}
    </p>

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

    <el-form v-if="step === 1" label-position="top" @submit.prevent="sendCode">
      <el-form-item label="邮箱">
        <el-input v-model="form.email" placeholder="name@example.com" clearable />
      </el-form-item>
      <el-button
        type="primary"
        native-type="submit"
        class="form-action"
        :loading="sending"
        :disabled="!canSend"
      >
        {{ sending ? '发送中' : '发送验证码' }}
      </el-button>
    </el-form>

    <el-form v-else label-position="top" @submit.prevent="submitReset">
      <el-form-item label="邮箱">
        <el-input v-model="form.email" disabled />
      </el-form-item>
      <el-form-item label="验证码">
        <div class="code-row">
          <el-input v-model="form.code" maxlength="6" placeholder="6 位数字验证码" />
          <el-button :disabled="countdown > 0 || sending" @click="sendCode">
            {{ countdown > 0 ? `${countdown}s 后重发` : '重新发送' }}
          </el-button>
        </div>
      </el-form-item>
      <el-form-item label="新密码">
        <el-input
          v-model="form.newPassword"
          type="password"
          show-password
          placeholder="8-64 位新密码"
        />
      </el-form-item>
      <el-form-item label="确认新密码">
        <el-input
          v-model="form.confirmPassword"
          type="password"
          show-password
          placeholder="再次输入新密码"
        />
      </el-form-item>
      <el-button
        type="primary"
        native-type="submit"
        class="form-action"
        :loading="resetting"
      >
        {{ resetting ? '重置中' : '重置密码' }}
      </el-button>
    </el-form>

    <RouterLink class="form-link" to="/auth/login">返回登录</RouterLink>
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

.code-row {
  display: flex;
  gap: var(--space-2);
  width: 100%;
}

.form-link {
  display: inline-block;
  margin-top: var(--space-4);
  font-size: var(--font-size-sm);
}
</style>
