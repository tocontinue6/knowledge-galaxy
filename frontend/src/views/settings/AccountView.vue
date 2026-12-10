<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchSettingsProfile, updateSettingsProfile } from '@/api/settings'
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

const form = reactive({
  displayName: '',
  researchField: '',
  researchInterests: '',
  bio: '',
  profilePublic: false,
})

const ROLE_TEXT: Record<string, string> = { USER: '普通用户', ADMIN: '系统管理员' }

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

onMounted(loadProfile)
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <p class="eyebrow">Account</p>
      <h2 class="page-title">个人科研档案</h2>
      <p class="page-desc">
        维护研究领域、关注方向与个人简介；导师认证由平台授予，认证后可创建科研小组。
      </p>
      <RouterLink to="/settings/quota" class="quota-link">查看 AI 额度与用量 →</RouterLink>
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
              <dt>角色</dt>
              <dd>
                {{ ROLE_TEXT[profile.roleCode] ?? profile.roleCode }}
                <span v-if="profile.mentorVerified" class="inline-badge">导师已认证</span>
              </dd>
            </div>
            <div class="info-row">
              <dt>账号状态</dt>
              <dd>{{ profile.status === 'ACTIVE' ? '正常' : '已禁用' }}</dd>
            </div>
            <div class="info-row">
              <dt>个人主页</dt>
              <dd>{{ profile.profilePublic ? '公开' : '仅自己可见' }}</dd>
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
            <el-form-item label="个人主页公开">
              <el-switch v-model="form.profilePublic" />
              <span class="switch-hint">公开后其他用户可在个人主页查看你的研究方向与公开成果</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="saving" @click="handleSave">保存档案</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </div>
    </StateWrapper>
  </section>
</template>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  max-width: 1080px;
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

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.quota-link {
  display: inline-block;
  margin-top: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  border-bottom: 1px solid var(--color-border-strong);
}

.quota-link:hover {
  color: var(--color-text-primary);
}

.settings-grid {
  display: grid;
  grid-template-columns: minmax(280px, 0.8fr) minmax(360px, 1.2fr);
  gap: var(--space-4);
}

.settings-card {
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

.inline-badge {
  display: inline-block;
  margin-left: var(--space-2);
  padding: 0 var(--space-2);
  font-size: 11px;
  color: var(--color-text-inverse);
  background-color: var(--color-text-primary);
  border-radius: var(--radius-pill);
}

.switch-hint {
  margin-left: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

@media (max-width: 900px) {
  .settings-grid {
    grid-template-columns: 1fr;
  }
}
</style>
