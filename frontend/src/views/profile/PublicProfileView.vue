<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchPublicProfile } from '@/api/profile'
import { isApiError } from '@/request/error'
import type { PublicProfile } from '@/types/profile'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const route = useRoute()

const loading = ref(true)
const errorMessage = ref('')
const profile = ref<PublicProfile | null>(null)

const userId = computed(() => Number(route.params.id))

const interests = computed(() => {
  const raw = profile.value?.researchInterests ?? ''
  return raw
    .split(/[,，;；]/)
    .map((item) => item.trim())
    .filter((item) => item !== '')
})

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProfile(): Promise<void> {
  if (!Number.isInteger(userId.value) || userId.value <= 0) {
    profile.value = null
    loading.value = false
    errorMessage.value = '个人主页地址不合法，请从用户入口重新进入'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    profile.value = await fetchPublicProfile(userId.value)
  } catch (error) {
    profile.value = null
    errorMessage.value = messageOf(error, '个人主页加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(() => route.params.id, loadProfile)
onMounted(loadProfile)
</script>

<template>
  <section class="profile-page">
    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadProfile">
      <template #loading>
        <LoadingSkeleton :rows="5" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadProfile" />
      </template>

      <template v-if="profile">
        <header class="profile-header">
          <div class="profile-identity">
            <h2 class="profile-name">{{ profile.displayName }}</h2>
            <el-tag v-if="profile.mentorVerified" size="small" type="success">认证导师</el-tag>
            <el-tag v-else size="small" type="info">未认证导师</el-tag>
          </div>
          <p class="profile-desc">
            个人公开主页只展示用户主动公开的科研档案，不包含邮箱等联系信息。
          </p>
        </header>

        <el-alert
          v-if="!profile.profilePublic"
          title="该用户尚未公开个人主页"
          description="仅展示基础信息，研究档案对外隐藏。"
          type="info"
          :closable="false"
          show-icon
        />

        <div class="profile-grid">
          <el-card shadow="never" class="profile-card">
            <template #header>科研档案</template>
            <el-descriptions :column="1" border>
              <el-descriptions-item label="研究领域">
                {{ profile.researchField || '未填写' }}
              </el-descriptions-item>
              <el-descriptions-item label="关注方向">
                <div v-if="interests.length > 0" class="interest-tags">
                  <el-tag v-for="item in interests" :key="item" size="small" type="info">
                    {{ item }}
                  </el-tag>
                </div>
                <span v-else class="muted">未填写</span>
              </el-descriptions-item>
              <el-descriptions-item label="个人简介">
                <span :class="{ muted: !profile.bio }">{{ profile.bio || '未填写' }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="主页状态">
                {{ profile.profilePublic ? '已公开' : '未公开' }}
              </el-descriptions-item>
            </el-descriptions>
          </el-card>
        </div>
      </template>
    </StateWrapper>
  </section>
</template>

<style scoped>
.profile-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.profile-header {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.profile-identity {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.profile-name {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.profile-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.profile-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: var(--space-4);
}

.profile-card {
  border-radius: var(--radius-lg);
}

.interest-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.muted {
  color: var(--color-text-tertiary);
}
</style>
