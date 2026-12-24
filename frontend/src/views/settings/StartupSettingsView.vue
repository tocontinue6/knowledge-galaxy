<script setup lang="ts">
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import { useSessionStore } from '@/stores/session'
import { useStartupStore, type StartupMode } from '@/stores/startup'

const router = useRouter()
const session = useSessionStore()
const startup = useStartupStore()

const options: Array<{ value: StartupMode; title: string; desc: string }> = [
  {
    value: 'AUTO_FAST',
    title: '快速进入',
    desc: '登录成功后直接进入科研工作台（首次登录仍会完整播放产品介绍）。',
  },
  {
    value: 'SHOW_INTRO',
    title: '展示产品介绍',
    desc: '每次登录成功后播放产品介绍，可随时跳过。',
  },
  {
    value: 'ASK_EACH_TIME',
    title: '每次询问',
    desc: '每次登录成功后轻量询问：快速进入或观看产品介绍。',
  },
]

function userId(): number | null {
  return session.user?.id ?? null
}

onMounted(async () => {
  const id = userId()
  startup.load(id)
  await startup.syncFromServer(id)
})

async function selectMode(mode: StartupMode): Promise<void> {
  try {
    await startup.setMode(mode, userId())
    ElMessage.success('启动方式已更新')
  } catch {
    ElMessage.error('启动方式更新失败，请稍后重试')
  }
}

async function toggleReduceMotion(value: boolean): Promise<void> {
  try {
    await startup.setReduceMotion(value, userId())
    ElMessage.success(value ? '已开启减少动态效果' : '已关闭减少动态效果')
  } catch {
    ElMessage.error('动态效果设置更新失败，请稍后重试')
  }
}

function replayIntro(): void {
  router.push({
    path: '/startup',
    query: { mode: 'full', replay: '1', next: '/settings/startup' },
  })
}
</script>

<template>
  <div class="startup-settings">
    <SettingsNav />
    <section class="settings-card">
      <header class="card-head">
        <h2 class="card-title">启动体验</h2>
        <p class="card-desc">
          登录认证成功后的品牌与产品展示方式。首次登录会完整播放产品介绍，第二次起按以下偏好执行；认证、权限检查和必要数据加载不会被跳过。
        </p>
      </header>

      <div class="mode-options" role="radiogroup" aria-label="启动方式">
        <button
          v-for="option in options"
          :key="option.value"
          type="button"
          role="radio"
          class="mode-option"
          :class="{ 'is-active': startup.startupMode === option.value }"
          :aria-checked="startup.startupMode === option.value"
          @click="selectMode(option.value)"
        >
          <span class="option-radio" aria-hidden="true"></span>
          <span class="option-text">
            <span class="option-title">{{ option.title }}</span>
            <span class="option-desc">{{ option.desc }}</span>
          </span>
        </button>
      </div>

      <div class="reduce-row">
        <div class="reduce-text">
          <span class="option-title">减少动态效果</span>
          <span class="option-desc">
            使用静态或低动态版本；系统开启「减少动态效果」时也会自动生效。
          </span>
        </div>
        <el-switch
          :model-value="startup.reduceMotion"
          aria-label="减少动态效果"
          @update:model-value="toggleReduceMotion"
        />
      </div>

      <div class="replay-row">
        <div class="reduce-text">
          <span class="option-title">重新观看产品介绍</span>
          <span class="option-desc">立即播放品牌开场、知识网络、科研空白发现、论文对比阅读与品牌收尾，可随时跳过。</span>
        </div>
        <el-button @click="replayIntro">重新观看</el-button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.startup-settings {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-4);
}

.settings-card {
  width: 100%;
  max-width: 760px;
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.card-head {
  margin-bottom: var(--space-5);
}

.card-title {
  margin: 0 0 6px;
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.card-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.mode-options {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.mode-option {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  width: 100%;
  padding: 14px 16px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color 160ms ease,
    background-color 160ms ease;
}

.mode-option:hover {
  border-color: var(--color-primary-light-5);
}

.mode-option.is-active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-3);
}

.option-radio {
  flex: none;
  width: 16px;
  height: 16px;
  margin-top: 2px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border-strong);
  border-radius: 50%;
}

.mode-option.is-active .option-radio {
  border: 5px solid var(--color-primary);
}

.option-text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.option-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.option-desc {
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.reduce-row,
.replay-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding-top: var(--space-4);
  margin-top: var(--space-4);
  border-top: 1px solid var(--color-border);
}

.reduce-text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
</style>
