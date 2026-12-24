<script setup lang="ts">
import { computed, markRaw, onBeforeUnmount, onErrorCaptured, onMounted, ref, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { prefetchDashboardSummary } from '@/api/dashboard'
import { useSessionStore } from '@/stores/session'
import { useStartupStore } from '@/stores/startup'
import BrandIntroScene from './components/BrandIntroScene.vue'
import HierarchicalGraphScene from './components/HierarchicalGraphScene.vue'
import ResearchGapScene from './components/ResearchGapScene.vue'
import PaperCompareScene from './components/PaperCompareScene.vue'
import BrandOutroScene from './components/BrandOutroScene.vue'

interface StartupScene {
  id: string
  duration: number
  component: Component
  title: string
  desc: string
}

/** 产品介绍：品牌开场 → 知识网络 → 科研空白发现 → 论文对比阅读 → 品牌收尾 */
const FULL_SCENES: StartupScene[] = [
  {
    id: 'brand',
    duration: 1700,
    component: markRaw(BrandIntroScene),
    title: '',
    desc: '',
  },
  {
    id: 'network',
    duration: 3400,
    component: markRaw(HierarchicalGraphScene),
    title: '知识网络',
    desc: '从多篇论文中提取知识点与关系，建立层次化的科研知识组织。',
  },
  {
    id: 'gap',
    duration: 2600,
    component: markRaw(ResearchGapScene),
    title: '科研空白发现',
    desc: '关联研究方向、已有成果与局限，辅助发现值得进一步验证的空白。',
  },
  {
    id: 'compare',
    duration: 2600,
    component: markRaw(PaperCompareScene),
    title: '论文对比阅读',
    desc: '并列比较研究方法、实验数据与结论局限，建立系统性认识。',
  },
  {
    id: 'outro',
    duration: 1700,
    component: markRaw(BrandOutroScene),
    title: '',
    desc: '',
  },
]

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const startup = useStartupStore()

function resolveNext(): string {
  if (route.query.replay === '1') {
    const nextRaw = route.query.next
    if (typeof nextRaw === 'string' && nextRaw.startsWith('/') && !nextRaw.startsWith('//')) {
      return nextRaw
    }
    return '/settings/startup'
  }
  const raw = route.query.next
  if (typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//')) {
    return raw
  }
  return '/dashboard'
}

const nextPath = ref(resolveNext())
const isAskMode = ref(route.query.mode === 'ask')
const showScenes = ref(!isAskMode.value)
const firstOnboarding = ref(false)
const replay = computed(() => route.query.replay === '1')
const reducedMode = ref(false)
const scenes = ref<StartupScene[]>(FULL_SCENES)
const currentIndex = ref(0)
const elapsed = ref(0)
const finished = ref(false)
let timer: number | undefined

const currentScene = computed(() => scenes.value[currentIndex.value] ?? scenes.value[0])
const currentDuration = computed(() => Math.max(1, currentScene.value?.duration ?? 1))
const canSkip = computed(() => showScenes.value && !isAskMode.value && !firstOnboarding.value)
const progress = computed(() => {
  const total = scenes.value.length || 1
  const within = Math.min(1, elapsed.value / currentDuration.value)
  return Math.min(100, Math.round(((currentIndex.value + within) / total) * 100))
})

function stopTimer(): void {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

async function finish(): Promise<void> {
  if (finished.value) {
    return
  }
  finished.value = true
  stopTimer()
  void startup.markIntroCompleted(session.user?.id ?? null)
  await router.replace(nextPath.value)
}

/** 「每次询问」模式下选择快速进入：不改写用户偏好，直接进入工作台 */
function enterWorkbench(): void {
  if (finished.value) {
    return
  }
  finished.value = true
  stopTimer()
  void router.replace(nextPath.value)
}

/** 「每次询问」模式下选择观看介绍：切换为完整产品介绍场景（允许跳过） */
function chooseWatch(): void {
  isAskMode.value = false
  showScenes.value = true
  firstOnboarding.value = false
  finished.value = false
  currentIndex.value = 0
  elapsed.value = 0
  startTimer()
}

function nextScene(): void {
  elapsed.value = 0
  if (currentIndex.value >= scenes.value.length - 1) {
    void finish()
    return
  }
  currentIndex.value += 1
}

function startTimer(): void {
  stopTimer()
  timer = window.setInterval(() => {
    // 页面进入后台时暂停场景时间线，回到前台继续
    if (document.visibilityState !== 'visible' || finished.value) {
      return
    }
    elapsed.value += 80
    if (elapsed.value >= currentDuration.value) {
      nextScene()
    }
  }, 80)
}

function handleKeydown(event: KeyboardEvent): void {
  if (!canSkip.value) {
    return
  }
  if (event.key === 'Escape' || event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    void finish()
  }
}

onMounted(() => {
  const userId = session.user?.id ?? null
  startup.load(userId)
  reducedMode.value = startup.shouldReduceMotion
  firstOnboarding.value = !replay.value && (route.query.onboarding === '1' || !startup.onboardingCompleted)

  if (reducedMode.value) {
    scenes.value = [{ ...FULL_SCENES[0], duration: 900 }]
  } else {
    scenes.value = FULL_SCENES
  }
  currentIndex.value = 0
  elapsed.value = 0

  // 工作台数据与资源并行预取；不因动画未结束而等待，未就绪时由工作台展示加载态
  void prefetchDashboardSummary(userId).catch(() => undefined)
  void import('@/views/dashboard/DashboardView.vue').catch(() => undefined)
  void import('@/views/settings/StartupSettingsView.vue').catch(() => undefined)

  window.addEventListener('keydown', handleKeydown)
  if (!isAskMode.value) {
    startTimer()
  }
})

onErrorCaptured(() => {
  // 场景渲染异常时静态降级，直接进入工作台
  if (isAskMode.value) {
    enterWorkbench()
  } else {
    void finish()
  }
  return false
})

onBeforeUnmount(() => {
  stopTimer()
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <!-- 每次询问：轻量选择界面，不使用大型弹窗 -->
  <div
    v-if="isAskMode"
    class="startup-ask"
    data-feature="startup.quick-entry"
    role="region"
    aria-label="ResearchOS 启动选择"
  >
    <div class="ask-card">
      <span class="ask-mark">KG</span>
      <h1 class="ask-title">准备好进入科研工作台了吗？</h1>
      <p class="ask-desc">可以直接进入科研工作台，也可以先观看简短的产品介绍。</p>
      <div class="ask-actions">
        <el-button type="primary" size="large" class="ask-primary" @click="enterWorkbench">
          快速进入科研工作台
        </el-button>
        <el-button size="large" class="ask-secondary" @click="chooseWatch">
          观看产品介绍
        </el-button>
      </div>
      <p class="ask-hint">你可以随时在「设置 → 启动体验」中修改启动方式。</p>
    </div>
  </div>

  <div
    v-else
    class="startup"
    :class="{ 'is-reduced': reducedMode }"
    data-feature="startup.experience"
    role="region"
    aria-label="ResearchOS 启动体验"
  >
    <div class="startup-backdrop" aria-hidden="true">
      <span class="backdrop-paper paper-left"></span>
      <span class="backdrop-paper paper-right"></span>
      <span class="backdrop-orbit"></span>
    </div>

    <header class="startup-top">
      <div class="startup-brand">
        <span class="brand-mark">KG</span>
        <span class="brand-name">ResearchOS</span>
      </div>
      <div class="startup-actions">
        <span class="scene-counter">{{ currentIndex + 1 }} / {{ scenes.length }}</span>
        <button v-if="canSkip" type="button" class="skip-btn" @click="finish">跳过</button>
      </div>
    </header>

    <main class="startup-stage">
      <Transition name="scene-fade" mode="out-in">
        <component :is="currentScene.component" :key="currentScene.id" />
      </Transition>
    </main>

    <footer class="startup-caption">
      <div class="caption-text" :class="{ 'is-empty': !currentScene.title }">
        <template v-if="currentScene.title">
          <h2 class="caption-title">{{ currentScene.title }}</h2>
          <p class="caption-desc">{{ currentScene.desc }}</p>
        </template>
      </div>
      <div class="caption-progress">
        <div class="progress-track">
          <span class="progress-fill" :style="{ width: `${progress}%` }"></span>
        </div>
        <div class="progress-dots" aria-hidden="true">
          <span
            v-for="(scene, index) in scenes"
            :key="scene.id"
            class="progress-dot"
            :class="{ 'is-active': index === currentIndex, 'is-done': index < currentIndex }"
          ></span>
        </div>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.startup-ask {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px 16px;
  background:
    radial-gradient(1000px 620px at 14% 10%, rgba(113, 142, 175, 0.14), transparent 62%),
    radial-gradient(820px 580px at 86% 88%, rgba(148, 134, 182, 0.11), transparent 66%),
    var(--ros-bg);
}

.ask-card {
  width: min(440px, 100%);
  padding: 32px 30px 26px;
  text-align: center;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: var(--radius-xl);
  box-shadow: var(--ros-panel-shadow);
}

.ask-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 46px;
  height: 46px;
  margin-bottom: 16px;
  font-family: var(--font-family-display);
  font-size: 15px;
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: #ffffff;
  background-color: var(--ros-primary);
  border-radius: 12px;
}

.ask-title {
  margin: 0 0 8px;
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  color: var(--ros-text-primary);
}

.ask-desc {
  margin: 0 0 22px;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--ros-text-secondary);
}

.ask-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ask-primary,
.ask-secondary {
  width: 100%;
  margin-left: 0 !important;
}

.ask-hint {
  margin: 18px 0 0;
  font-size: var(--font-size-xs);
  color: var(--ros-text-muted);
}

.startup {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100vh;
  min-height: 560px;
  overflow: hidden;
  background-color: var(--ros-bg);
}

.startup-backdrop {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.backdrop-paper {
  position: absolute;
  width: 160px;
  height: 206px;
  background-color: rgba(255, 255, 255, 0.45);
  border: 1px solid var(--ros-border);
  border-radius: 12px;
  opacity: 0.7;
}

.paper-left {
  top: 14%;
  left: 6%;
  transform: rotate(-8deg);
}

.paper-right {
  right: 5%;
  bottom: 12%;
  transform: rotate(7deg);
}

.backdrop-orbit {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 720px;
  height: 720px;
  border: 1px solid var(--ros-border);
  border-radius: 50%;
  opacity: 0.5;
  transform: translate(-50%, -50%);
}

.startup-top {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 20px 28px;
}

.startup-brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  font-family: var(--font-family-display);
  font-size: 11px;
  font-weight: var(--font-weight-bold);
  color: #ffffff;
  background-color: var(--ros-primary);
  border-radius: 8px;
}

.brand-name {
  font-family: var(--font-family-display);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--ros-text-primary);
}

.startup-actions {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.scene-counter {
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--ros-text-muted);
}

.skip-btn {
  padding: 6px 14px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--ros-text-secondary);
  cursor: pointer;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 8px;
  transition:
    color 160ms ease,
    border-color 160ms ease;
}

.skip-btn:hover {
  color: var(--ros-primary);
  border-color: var(--ros-primary-light-5);
}

.startup-stage {
  position: relative;
  z-index: 1;
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  min-height: 0;
  padding: 12px 32px;
}

.startup-stage > :deep(*) {
  width: 100%;
  height: 100%;
  max-height: 520px;
}

.scene {
  position: relative;
  width: 100%;
  height: 100%;
}

.startup-caption {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  min-height: 116px;
  padding: 10px 28px 24px;
  text-align: center;
}

.caption-text {
  /* 固定文案区高度，确保品牌/收尾等无文案阶段与其余阶段进度条位置一致 */
  min-height: 48px;
  max-width: 620px;
}

.caption-title {
  margin: 0 0 4px;
  font-family: var(--font-family-display);
  font-size: 18px;
  font-weight: var(--font-weight-bold);
  line-height: 1.3;
  color: var(--ros-text-primary);
}

.caption-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--ros-text-secondary);
}

.caption-progress {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  width: min(420px, 80%);
}

.progress-track {
  width: 100%;
  height: 3px;
  overflow: hidden;
  background-color: var(--ros-border);
  border-radius: 999px;
}

.progress-fill {
  display: block;
  height: 100%;
  background-color: var(--ros-primary);
  border-radius: 999px;
  transition: width 120ms linear;
}

.progress-dots {
  display: flex;
  gap: 6px;
}

.progress-dot {
  width: 6px;
  height: 6px;
  background-color: var(--ros-border-strong);
  border-radius: 50%;
  transition:
    background-color 200ms ease,
    transform 200ms ease;
}

.progress-dot.is-done {
  background-color: var(--ros-primary-light-5);
}

.progress-dot.is-active {
  background-color: var(--ros-primary);
  transform: scale(1.25);
}

.scene-fade-enter-active,
.scene-fade-leave-active {
  transition: opacity 450ms cubic-bezier(0.22, 1, 0.36, 1);
}

.scene-fade-enter-from,
.scene-fade-leave-to {
  opacity: 0;
}

.startup.is-reduced :deep(*) {
  animation: none !important;
  transition: none !important;
}

@media (max-width: 760px) {
  .startup-top {
    padding: 14px 16px;
  }

  .startup-stage {
    padding: 8px 16px;
  }

  .startup-caption {
    min-height: 96px;
    padding: 8px 16px 16px;
  }

  .backdrop-paper {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .startup :deep(*) {
    animation: none !important;
    transition: none !important;
  }
}
</style>
