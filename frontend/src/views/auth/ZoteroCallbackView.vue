<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useSessionStore } from '@/stores/session'
import { useStartupFlow } from '@/composables/useStartupFlow'
import { isApiError } from '@/request/error'

/**
 * 第三方登录回调页：Zotero / Google / GitHub 后端 OAuth 回调完成后携带一次性 code 跳转到这里，
 * 前端用 code 换取 ResearchOS 令牌并写入会话，随后进入工作台。
 */
const route = useRoute()
const session = useSessionStore()
const { continueAfterAuth } = useStartupFlow()

const status = ref<'processing' | 'error'>('processing')
const errorMessage = ref('')

onMounted(async () => {
  const raw = route.query.code
  const code = typeof raw === 'string' ? raw : ''
  if (!code) {
    status.value = 'error'
    errorMessage.value = '缺少登录换取码，请重新登录'
    return
  }
  const provider = typeof route.query.provider === 'string' ? route.query.provider : ''
  try {
    if (provider === 'google' || provider === 'github') {
      await session.loginWithOAuthCode(code)
    } else {
      await session.loginWithZotero(code)
    }
    await continueAfterAuth('/dashboard')
  } catch (error) {
    status.value = 'error'
    errorMessage.value = isApiError(error) && error.message ? error.message : '登录失败，请稍后重试'
  }
})
</script>

<template>
  <div class="auth-form zotero-callback">
    <h2 class="form-title">第三方登录</h2>
    <p v-if="status === 'processing'" class="form-desc">正在完成登录，请稍候…</p>
    <template v-else>
      <el-alert
        class="form-alert"
        :title="errorMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <RouterLink class="form-link" to="/auth/login">返回登录页</RouterLink>
    </template>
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

.form-link {
  display: inline-block;
  margin-top: var(--space-4);
  font-size: var(--font-size-sm);
}
</style>
