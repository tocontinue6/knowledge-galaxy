<script setup lang="ts">
import { computed, markRaw, onBeforeUnmount, onErrorCaptured, onMounted, ref, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useSessionStore } from '@/stores/session'
import { useStartupStore } from '@/stores/startup'
import BrandIntroScene from './components/BrandIntroScene.vue'
import PaperBornScene from './components/PaperBornScene.vue'
import HierarchicalGraphScene from './components/HierarchicalGraphScene.vue'
import ResearchGapScene from './components/ResearchGapScene.vue'
import PaperCompareScene from './components/PaperCompareScene.vue'
import EvidenceTraceScene from './components/EvidenceTraceScene.vue'
import BrandOutroScene from './components/BrandOutroScene.vue'

interface StartupScene {
  id: string
  duration: number
  component: Component
  title: string
  desc: string
}

const FULL_SCENES: StartupScene[] = [
  {
    id: 'brand',
    duration: 1700,
    component: markRaw(BrandIntroScene),
    title: '',
    desc: '',
  },
  {
    id: 'paper',
    duration: 2500,
    component: markRaw(PaperBornScene),
    title: '从一篇论文开始',
    desc: '解析文献内容，识别研究问题、方法、实验与结论。',
  },
  {
    id: 'graph',
    duration: 3400,
    component: markRaw(HierarchicalGraphScene),
    title: '让知识形成结构',
    desc: '从论文中提取概念、方法、结果与局限，建立可追溯的知识关联。',
  },
  {
    id: 'gap',
    duration: 2600,
    component: markRaw(ResearchGapScene),
    title: '从已有研究中寻找新的问题',
    desc: '关联研究方法、结论与局限，辅助发现值得进一步验证的方向。',
  },
  {
    id: 'compare',
    duration: 2600,
    component: markRaw(PaperCompareScene),
    title: '连接不同论文的研究发现',
    desc: '比较方法、数据集与结论，理解研究之间的联系与差异。',
  },
  {
    id: 'evidence',
    duration: 2200,
    component: markRaw(EvidenceTraceScene),
    title: '每个结论，都尽可能回到证据',
    desc: '从知识关系追溯论文来源与原文位置，让研究过程更透明。',
  },
  {
    id: 'outro',
    duration: 1700,
    component: markRaw(BrandOutroScene),
    title: '',
    desc: '',
  },
]

const STANDARD_IDS = ['brand', 'paper', 'graph', 'evidence', 'outro']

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
const reducedMode = ref(false)
const scenes = ref<StartupScene[]>(FULL_SCENES)
const currentIndex = ref(0)
const elapsed = ref(0)
const finished = ref(false)
let timer: number | undefined

const currentScene = computed(() => scenes.value[currentIndex.value] ?? scenes.value[0])
const currentDuration = computed(() => Math.max(1, currentScene.value?.duration ?? 1))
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
  startup.markIntroCompleted(session.user?.id ?? null)
  await router.replace(nextPath.value)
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
  if (event.key === 'Escape' || event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    void finish()
  }
}

onMounted(() => {
  const userId = session.user?.id ?? null
  startup.load(userId)
  reducedMode.value = startup.shouldReduceMotion
  const requested = route.query.mode === 'standard' ? 'standard' : 'full'
  if (reducedMode.value) {
    scenes.value = [FULL_SCENES[0]]
  } else if (route.query.replay === '1' || requested === 'full') {
    scenes.value = FULL_SCENES
  } else {
    scenes.value = FULL_SCENES.filter((scene) => STANDARD_IDS.includes(scene.id))
  }
  currentIndex.value = 0
  elapsed.value = 0

  // 动画与工作台首屏资源并行准备；资源加载失败不阻塞进入工作台
  void import('@/views/dashboard/DashboardView.vue').catch(() => undefined)
  void import('@/views/settings/StartupSettingsView.vue').catch(() => undefined)

  window.addEventListener('keydown', handleKeydown)
  startTimer()
})

onErrorCaptured(() => {
  // 场景渲染异常时静态降级，直接进入工作台
  void finish()
  return false
})

onBeforeUnmount(() => {
  stopTimer()
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div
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
        <button type="button" class="skip-btn" @click="finish">跳过</button>
      </div>
    </header>

    <main class="startup-stage">
      <Transition name="scene-fade" mode="out-in">
        <component :is="currentScene.component" :key="currentScene.id" />
      </Transition>
    </main>

    <footer class="startup-caption">
      <div v-if="currentScene.title" class="caption-text">
        <h2 class="caption-title">{{ currentScene.title }}</h2>
        <p class="caption-desc">{{ currentScene.desc }}</p>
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
  max-width: 620px;
}

.caption-title {
  margin: 0 0 4px;
  font-family: var(--font-family-display);
  font-size: 18px;
  font-weight: var(--font-weight-bold);
  color: var(--ros-text-primary);
}

.caption-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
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
