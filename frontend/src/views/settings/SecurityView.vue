<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { changePassword } from '@/api/settings'
import { isApiError } from '@/request/error'
import SettingsNav from '@/components/settings/SettingsNav.vue'

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const submitting = ref(false)

async function handleSubmit(): Promise<void> {
  if (!oldPassword.value) {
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
    await changePassword(oldPassword.value, newPassword.value)
    ElMessage.success('密码已修改，请使用新密码登录')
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
      <p class="page-desc">修改登录密码。修改成功后当前会话保持有效，其他设备需重新登录。</p>
    </header>

    <el-card shadow="never" class="settings-card">
      <template #header>修改密码</template>
      <el-form label-width="96px" class="password-form" @submit.prevent>
        <el-form-item label="原密码">
          <el-input v-model="oldPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="newPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="confirmPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">提交修改</el-button>
        </el-form-item>
      </el-form>
      <p class="card-hint">密码长度 8-64 位；请勿使用与演示账号相同的弱口令。</p>
    </el-card>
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

.card-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
