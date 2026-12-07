<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchPublicProfile } from '@/api/profile'
import { isApiError } from '@/request/error'
import type { PublicProfile } from '@/types/profile'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const route = useRoute()

/** 成果类型与状态中文名，未收录的枚举原样展示，避免新增取值丢失信息 */
const ACHIEVEMENT_TYPE_LABELS: Record<string, string> = {
  PAPER: '论文',
  PATENT: '专利',
  COMPETITION: '竞赛',
  SOFTWARE: '软件著作',
}

const ACHIEVEMENT_STATUS_LABELS: Record<string, string> = {
  IN_PROGRESS: '进行中',
  SUBMITTED: '已提交',
  PUBLISHED: '已发表',
  ACHIEVED: '已达成',
}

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

const hasAchievements = computed(() => (profile.value?.publicAchievements.length ?? 0) > 0)
const hasGroups = computed(() => (profile.value?.publicGroups.length ?? 0) > 0)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function achievementTypeLabel(value: string): string {
  return ACHIEVEMENT_TYPE_LABELS[value] ?? value
}

function achievementStatusLabel(value: string): string {
  return ACHIEVEMENT_STATUS_LABELS[value] ?? value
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
            个人公开主页只展示用户主动公开的成果与小组，不包含邮箱等联系信息。
          </p>
        </header>

        <el-alert
          v-if="!profile.profilePublic"
          title="该用户尚未公开个人主页"
          :description="
            hasAchievements || hasGroups
              ? '以下内容为公开成果与公开小组，其余档案信息未公开。'
              : '仅展示基础信息，研究档案、成果与小组对外隐藏。'
          "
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

          <el-card shadow="never" class="profile-card">
            <template #header>
              <div class="card-header">
                <span>公开成果</span>
                <span class="card-count">{{ profile.publicAchievements.length }} 条</span>
              </div>
            </template>
            <EmptyState
              v-if="!hasAchievements"
              title="暂无公开成果"
              description="该用户的成果尚未设为公开，或暂未录入科研成果"
            />
            <ul v-else class="record-list">
              <li v-for="item in profile.publicAchievements" :key="item.id" class="record-item">
                <div class="record-title">
                  <span>{{ item.title }}</span>
                  <el-tag size="small" type="info">{{ achievementTypeLabel(item.achievementType) }}</el-tag>
                </div>
                <p class="record-meta">
                  {{ achievementStatusLabel(item.status) }}
                  <span v-if="item.venue"> · {{ item.venue }}</span>
                  <span v-if="item.achievedAt"> · {{ item.achievedAt }}</span>
                </p>
                <p v-if="item.description" class="record-desc">{{ item.description }}</p>
              </li>
            </ul>
          </el-card>
        </div>

        <el-card shadow="never" class="profile-card">
          <template #header>
            <div class="card-header">
              <span>公开科研小组</span>
              <span class="card-count">{{ profile.publicGroups.length }} 个</span>
            </div>
          </template>
          <EmptyState
            v-if="!hasGroups"
            title="暂无公开小组"
            description="该用户暂未作为导师带领公开小组，或小组尚未对外开放"
          />
          <div v-else class="group-grid">
            <article v-for="group in profile.publicGroups" :key="group.id" class="group-card">
              <div class="group-card__head">
                <h3 class="group-card__name">{{ group.name }}</h3>
                <el-tag size="small" :type="group.recruitStatus === 'OPEN' ? 'success' : 'info'">
                  {{ group.recruitStatus === 'OPEN' ? '招募中' : '已截止' }}
                </el-tag>
              </div>
              <p class="group-card__meta">
                导师：{{ group.mentorName || profile.displayName }}
                <span v-if="group.maxMembers"> · 上限 {{ group.maxMembers }} 人</span>
              </p>
              <p class="group-card__desc">{{ group.description || '该小组暂未填写简介' }}</p>
              <div v-if="group.keywords.length > 0" class="group-card__tags">
                <el-tag v-for="word in group.keywords" :key="word" size="small" type="info">
                  {{ word }}
                </el-tag>
              </div>
              <div class="group-card__foot">
                <RouterLink :to="`/groups/${group.id}`">
                  <el-button size="small">查看小组</el-button>
                </RouterLink>
              </div>
            </article>
          </div>
        </el-card>

        <p class="profile-foot">数据来源：Knowledge Galaxy 公开资源，仅呈现用户主动公开的内容。</p>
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

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-count {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-tertiary);
}

.interest-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.muted {
  color: var(--color-text-tertiary);
}

.record-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.record-item {
  padding-bottom: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.record-item:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.record-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.record-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.record-desc {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: var(--space-4);
}

.group-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.group-card:hover {
  border-color: var(--color-border-strong);
}

.group-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.group-card__name {
  margin: 0;
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.group-card__meta {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.group-card__desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.group-card__tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.group-card__foot {
  display: flex;
  justify-content: flex-end;
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.profile-foot {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
