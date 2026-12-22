<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { changePassword } from '@/api/settings'
import { fetchZoteroIdentities } from '@/api/zotero'
import { isApiError } from '@/request/error'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import ZoteroConnectionCard from '@/components/settings/ZoteroConnectionCard.vue'
import OAuthIdentityCard from '@/components/settings/OAuthIdentityCard.vue'

const route = useRoute()

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const submitting = ref(false)
/** 是否已设置密码：Zotero 首次登录自动创建的账号尚无密码，可直接设置 */
const hasPassword = ref(true)

function providerLabel(raw: unknown): string {
  if (raw === 'google') {
    return 'Google'
  }
  if (raw === 'github') {
    return 'GitHub'
  }
  return '第三方'
}

onMounted(async () => {
  const zotero = route.query.zotero
  if (zotero === 'connected') {
    ElMessage.success('Zotero 文献库已连接')
  } else if (zotero === 'bound') {
    ElMessage.success('Zotero 登录身份已绑定')
  } else if (zotero === 'error') {
    const message = route.query.message
    ElMessage.error(
      typeof message === 'string' && message ? message : 'Zotero 授权失败，请稍后重试',
    )
  }
  const oauth = route.query.oauth
  if (oauth === 'bound') {
    ElMessage.success(`${providerLabel(route.query.provider)} 登录身份已绑定`)
  } else if (oauth === 'error') {
    const message = route.query.message
    ElMessage.error(
      typeof message === 'string' && message ? message : '第三方登录授权失败，请稍后重试',
    )
  }
  try {
    const result = await fetchZoteroIdentities()
    hasPassword.value = result.hasPassword
  } catch {
    // 加载失败时按已有密码处理，不影响改密表单
  }
})

async function handleSubmit(): Promise<void> {
  if (hasPassword.value && !oldPassword.value) {
    ElMessage.warning('请输入原密码')
    return
  }
  if (newPassword.value.length < 8 || newPassword.value.length > 64) {
    ElMessage.warning('新密码长度需为 8-64 位')
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  submitting.value = true
  try {
    await changePassword(hasPassword.value ? oldPassword.value : '', newPassword.value)
    ElMessage.success(hasPassword.value ? '密码已修改，请使用新密码登录' : '登录密码已设置')
    hasPassword.value = true
    oldPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '修改密码失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <h2 class="page-title">安全设置</h2>
      <p class="page-desc">修改登录密码、管理第三方登录方式与 Zotero 第三方服务连接。</p>
    </header>

    <el-card shadow="never" class="settings-card">
      <template #header>修改密码</template>
      <p v-if="!hasPassword" class="card-hint first-password-hint">
        当前账号尚未设置登录密码（如通过 Zotero 首次登录自动创建），可直接设置。
      </p>
      <el-form label-width="96px" class="password-form" @submit.prevent>
        <el-form-item v-if="hasPassword" label="原密码">
          <el-input v-model="oldPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="newPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="confirmPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">
            {{ hasPassword ? '提交修改' : '设置密码' }}
          </el-button>
        </el-form-item>
      </el-form>
      <p class="card-hint">密码长度 8-64 位；请勿使用与演示账号相同的弱口令。</p>
    </el-card>

    <OAuthIdentityCard />

    <ZoteroConnectionCard />
  </section>
</template>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.settings-card {
  max-width: 560px;
  border-radius: var(--radius-lg);
}

.password-form {
  padding-top: var(--space-2);
}

.first-password-hint {
  margin-bottom: var(--space-2);
}

.card-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
