<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { changePassword, fetchSettingsProfile, updateSettingsProfile } from '@/api/settings'
import { fetchZoteroIdentities } from '@/api/zotero'
import { isApiError } from '@/request/error'
import { useSessionStore } from '@/stores/session'
import { formatDateTime } from '@/utils/format'
import type { SettingsProfile } from '@/types/settings'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import SettingsNav from '@/components/settings/SettingsNav.vue'

const session = useSessionStore()
const loading = ref(true)
const errorMessage = ref('')
const profile = ref<SettingsProfile | null>(null)
const saving = ref(false)

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const passwordSubmitting = ref(false)
const passwordDialogVisible = ref(false)
/** 是否已设置密码：Zotero 首次登录自动创建的账号尚无密码，可直接设置 */
const hasPassword = ref(true)

const form = reactive({
  displayName: '',
  researchField: '',
  researchInterests: '',
  bio: '',
  profilePublic: false,
})


async function loadProfile(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    profile.value = await fetchSettingsProfile()
    const data = profile.value
    form.displayName = data.displayName
    form.researchField = data.researchField ?? ''
    form.researchInterests = data.researchInterests ?? ''
    form.bio = data.bio ?? ''
    form.profilePublic = data.profilePublic
  } catch (error) {
    profile.value = null
    errorMessage.value = isApiError(error) && error.message ? error.message : '账户资料加载失败'
  } finally {
    loading.value = false
  }
}

async function handleSave(): Promise<void> {
  const name = form.displayName.trim()
  if (!name) {
    ElMessage.warning('显示名称不能为空')
    return
  }
  saving.value = true
  try {
    const updated = await updateSettingsProfile({
      displayName: name,
      researchField: form.researchField.trim() || null,
      researchInterests: form.researchInterests.trim() || null,
      bio: form.bio.trim() || null,
      profilePublic: form.profilePublic,
    })
    profile.value = updated
    const current = session.user
    if (current) {
      session.applyUser({
        ...current,
        displayName: updated.displayName,
        researchField: updated.researchField,
        researchInterests: updated.researchInterests,
        bio: updated.bio,
        profilePublic: updated.profilePublic,
        mentorVerified: updated.mentorVerified,
      })
    }
    ElMessage.success('个人科研档案已更新')
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '保存失败，请稍后重试')
  } finally {
    saving.value = false
  }
}

async function loadPasswordStatus(): Promise<void> {
  try {
    const result = await fetchZoteroIdentities()
    hasPassword.value = result.hasPassword
  } catch {
    // 加载失败时按已有密码处理，不影响改密表单
  }
}

function openPasswordDialog(): void {
  oldPassword.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  passwordDialogVisible.value = true
}

async function handleSubmitPassword(): Promise<void> {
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
  passwordSubmitting.value = true
  try {
    await changePassword(hasPassword.value ? oldPassword.value : '', newPassword.value)
    ElMessage.success(hasPassword.value ? '密码已修改，请使用新密码登录' : '登录密码已设置')
    hasPassword.value = true
    passwordDialogVisible.value = false
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '修改密码失败')
  } finally {
    passwordSubmitting.value = false
  }
}

onMounted(() => {
  void loadProfile()
  void loadPasswordStatus()
})
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <p class="eyebrow">Account</p>
      <h2 class="page-title">个人科研档案</h2>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadProfile">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadProfile" />
      </template>
      <div v-if="profile" class="settings-grid">
        <el-card shadow="never" class="settings-card">
          <template #header>账号信息</template>
          <dl class="info-list">
            <div class="info-row">
              <dt>邮箱</dt>
              <dd>{{ profile.email }}</dd>
            </div>
            <div class="info-row">
              <dt>登录密码</dt>
              <dd>
                <el-button size="small" @click="openPasswordDialog">
                  {{ hasPassword ? '修改密码' : '设置登录密码' }}
                </el-button>
              </dd>
            </div>
            <div class="info-row">
              <dt>账号状态</dt>
              <dd>{{ profile.status === 'ACTIVE' ? '正常' : '已禁用' }}</dd>
            </div>
            <div class="info-row">
              <dt>注册时间</dt>
              <dd>{{ formatDateTime(profile.createdAt) }}</dd>
            </div>
            <div class="info-row">
              <dt>最近登录</dt>
              <dd>{{ profile.lastLoginAt ? formatDateTime(profile.lastLoginAt) : '—' }}</dd>
            </div>
          </dl>
        </el-card>

        <el-card shadow="never" class="settings-card">
          <template #header>科研档案</template>
          <el-form label-position="top" @submit.prevent>
            <el-form-item label="显示名称">
              <el-input v-model="form.displayName" maxlength="64" show-word-limit />
            </el-form-item>
            <el-form-item label="研究领域">
              <el-input v-model="form.researchField" maxlength="128" placeholder="例如：人工智能 / 计算生物学" />
            </el-form-item>
            <el-form-item label="关注方向">
              <el-input
                v-model="form.researchInterests"
                maxlength="500"
                placeholder="用逗号分隔，例如：大模型应用, 知识图谱, 科研知识管理"
              />
            </el-form-item>
            <el-form-item label="个人简介">
              <el-input v-model="form.bio" type="textarea" :rows="3" maxlength="1000" show-word-limit />
            </el-form-item>
            <el-form-item class="profile-actions">
              <el-button type="primary" :loading="saving" @click="handleSave">保存档案</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </div>
    </StateWrapper>

    <el-dialog
      v-model="passwordDialogVisible"
      :title="hasPassword ? '修改密码' : '设置登录密码'"
      width="440px"
      append-to-body
      :close-on-click-modal="false"
    >
      <p v-if="!hasPassword" class="password-dialog-hint">
        当前账号尚未设置登录密码（如通过 Zotero 首次登录自动创建），可直接设置。
      </p>
      <el-form label-position="top" @submit.prevent>
        <el-form-item v-if="hasPassword" label="原密码">
          <el-input
            v-model="oldPassword"
            type="password"
            show-password
            autocomplete="current-password"
          />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input
            v-model="newPassword"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input
            v-model="confirmPassword"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
      </el-form>
      <p class="password-dialog-note">密码长度 8-64 位；请勿使用与演示账号相同的弱口令。</p>
      <template #footer>
        <el-button @click="passwordDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSubmitting" @click="handleSubmitPassword">
          {{ hasPassword ? '提交修改' : '设置密码' }}
        </el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  width: 100%;
}

.eyebrow {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  color: var(--color-text-primary);
}

.settings-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: stretch;
  gap: var(--space-4);
}

.settings-card {
  height: 100%;
  border-radius: var(--radius-lg);
}

.info-list {
  margin: 0;
}

.info-row {
  display: flex;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-3) 0;
  border-bottom: 1px solid var(--color-border);
}

.info-row:last-child {
  border-bottom: none;
}

.info-row dt {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.info-row dd {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: right;
}

.profile-actions :deep(.el-form-item__content) {
  justify-content: flex-end;
}

.password-dialog-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.password-dialog-note {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

@media (max-width: 900px) {
  .settings-grid {
    grid-template-columns: 1fr;
  }
}
</style>
