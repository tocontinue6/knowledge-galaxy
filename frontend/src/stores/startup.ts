import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { fetchStartupPreference, updateStartupPreference } from '@/api/settings'
import type { StartupMode, StartupPreference } from '@/types/settings'

export type { StartupMode }

export const INTRO_VERSION = '1.0'
const STORAGE_PREFIX = 'researchos.startup.'

interface CachedStartupPreference {
  startupMode?: string
  onboardingCompleted?: boolean
  /** 旧版本本地缓存字段，读取时做一次兼容映射 */
  hasCompletedIntro?: boolean
  lastIntroVersion?: string | null
  reduceMotion?: boolean
}

function normalizeMode(value: unknown): StartupMode {
  if (value === 'SHOW_INTRO' || value === 'ASK_EACH_TIME' || value === 'AUTO_FAST') {
    return value
  }
  // 兼容旧版 full / standard / fast
  if (value === 'full' || value === 'standard') {
    return 'SHOW_INTRO'
  }
  if (value === 'fast') {
    return 'AUTO_FAST'
  }
  return 'AUTO_FAST'
}

function storageKey(userId: number | null | undefined): string {
  return `${STORAGE_PREFIX}${userId ?? 'guest'}`
}

function detectReducedMotion(): boolean {
  if (typeof window === 'undefined' || !window.matchMedia) {
    return false
  }
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches
}

function readCache(userId: number | null | undefined): CachedStartupPreference {
  try {
    const raw = window.localStorage.getItem(storageKey(userId))
    if (!raw) {
      return {}
    }
    return JSON.parse(raw) as CachedStartupPreference
  } catch {
    return {}
  }
}

/**
 * 启动偏好：服务端持久化 + LocalStorage 缓存加速。
 * 服务端不可用时回落到缓存或默认值，不阻塞登录流程。
 */
export const useStartupStore = defineStore('startup', () => {
  const startupMode = ref<StartupMode>('AUTO_FAST')
  const onboardingCompleted = ref(false)
  const lastIntroVersion = ref<string | null>(null)
  const reduceMotion = ref(false)
  const loadedFor = ref<number | null | undefined>(undefined)

  let syncing: Promise<void> | null = null
  let syncingFor: number | null | undefined = undefined

  const hasCompletedIntro = computed(() => onboardingCompleted.value)
  const systemReducedMotion = computed(() => detectReducedMotion())
  /** 实际是否减少动态效果：用户偏好优先，否则跟随系统设置 */
  const shouldReduceMotion = computed(() => reduceMotion.value || systemReducedMotion.value)

  function applyCached(cached: CachedStartupPreference): void {
    startupMode.value = normalizeMode(cached.startupMode)
    onboardingCompleted.value = Boolean(
      cached.onboardingCompleted ?? cached.hasCompletedIntro ?? false,
    )
    lastIntroVersion.value = cached.lastIntroVersion ?? null
    reduceMotion.value = Boolean(cached.reduceMotion)
  }

  function applyServer(data: StartupPreference): void {
    startupMode.value = normalizeMode(data.startupMode)
    onboardingCompleted.value = Boolean(data.onboardingCompleted)
    lastIntroVersion.value = data.lastIntroVersion ?? null
    reduceMotion.value = Boolean(data.reduceMotion)
  }

  /** 读取本地缓存（同步，用于首屏与设置页立即展示） */
  function load(userId?: number | null): void {
    const id = userId ?? null
    if (loadedFor.value === id) {
      return
    }
    loadedFor.value = id
    applyCached(readCache(id))
  }

  function persistCache(userId?: number | null): void {
    const id = userId === undefined ? loadedFor.value : userId
    const payload: CachedStartupPreference = {
      startupMode: startupMode.value,
      onboardingCompleted: onboardingCompleted.value,
      lastIntroVersion: lastIntroVersion.value,
      reduceMotion: reduceMotion.value,
    }
    try {
      window.localStorage.setItem(storageKey(id), JSON.stringify(payload))
    } catch {
      // 写入失败不阻断体验流程
    }
  }

  /** 从服务端同步启动偏好；失败时保留本地缓存 */
  async function syncFromServer(userId?: number | null): Promise<void> {
    const id = userId ?? null
    load(id)
    if (id == null) {
      return
    }
    if (syncing && syncingFor === id) {
      return syncing
    }
    syncingFor = id
    syncing = (async () => {
      try {
        const data = await fetchStartupPreference()
        applyServer(data)
        persistCache(id)
      } catch {
        // 服务端不可用时保持缓存/默认值，避免阻塞登录
      } finally {
        syncing = null
      }
    })()
    return syncing
  }

  /** 首次产品介绍播放完成：写回服务端与缓存 */
  async function markIntroCompleted(userId?: number | null): Promise<void> {
    const id = userId === undefined ? loadedFor.value : userId
    onboardingCompleted.value = true
    lastIntroVersion.value = INTRO_VERSION
    persistCache(id)
    try {
      const data = await updateStartupPreference({
        onboardingCompleted: true,
        lastIntroVersion: INTRO_VERSION,
      })
      applyServer(data)
      persistCache(id)
    } catch {
      // 服务端写入失败不阻断进入工作台，本地缓存保留完成状态
    }
  }

  function resetIntro(userId?: number | null): void {
    onboardingCompleted.value = false
    persistCache(userId)
  }

  async function setMode(mode: StartupMode, userId?: number | null): Promise<void> {
    const id = userId === undefined ? loadedFor.value : userId
    const previous = startupMode.value
    startupMode.value = mode
    persistCache(id)
    try {
      const data = await updateStartupPreference({ startupMode: mode })
      applyServer(data)
      persistCache(id)
    } catch (error) {
      startupMode.value = previous
      persistCache(id)
      throw error
    }
  }

  async function setReduceMotion(value: boolean, userId?: number | null): Promise<void> {
    const id = userId === undefined ? loadedFor.value : userId
    const previous = reduceMotion.value
    reduceMotion.value = value
    persistCache(id)
    try {
      const data = await updateStartupPreference({ reduceMotion: value })
      applyServer(data)
      persistCache(id)
    } catch (error) {
      reduceMotion.value = previous
      persistCache(id)
      throw error
    }
  }

  return {
    startupMode,
    onboardingCompleted,
    lastIntroVersion,
    reduceMotion,
    loadedFor,
    hasCompletedIntro,
    shouldReduceMotion,
    load,
    syncFromServer,
    persistCache,
    markIntroCompleted,
    resetIntro,
    setMode,
    setReduceMotion,
  }
})
