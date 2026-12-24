import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

/** 启动体验模式：完整体验 / 标准体验 / 快速进入 */
export type StartupMode = 'full' | 'standard' | 'fast'

export const INTRO_VERSION = '1.0'
const STORAGE_PREFIX = 'researchos.startup.'

interface StoredStartupPreference {
  hasCompletedIntro?: boolean
  startupMode?: StartupMode
  reduceMotion?: boolean
  lastIntroVersion?: string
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

/**
 * 启动体验偏好：首次体验状态、启动模式与减少动态效果。
 * 当前先按用户 ID 存本地存储作为过渡方案，后续可无缝替换为用户偏好接口。
 */
export const useStartupStore = defineStore('startup', () => {
  const hasCompletedIntro = ref(false)
  const startupMode = ref<StartupMode>('full')
  const reduceMotion = ref(false)
  const lastIntroVersion = ref<string | undefined>(undefined)
  const loadedFor = ref<number | null | undefined>(undefined)

  const systemReducedMotion = computed(() => detectReducedMotion())
  /** 实际是否减少动态效果：用户偏好优先，否则跟随系统设置 */
  const shouldReduceMotion = computed(() => reduceMotion.value || systemReducedMotion.value)

  function load(userId?: number | null): void {
    if (loadedFor.value === userId) {
      return
    }
    loadedFor.value = userId ?? null
    const fallback: StoredStartupPreference = {}
    try {
      const raw = window.localStorage.getItem(storageKey(userId))
      if (raw) {
        Object.assign(fallback, JSON.parse(raw) as StoredStartupPreference)
      }
    } catch {
      // 本地存储损坏时使用默认偏好，不影响登录
    }
    hasCompletedIntro.value = Boolean(fallback.hasCompletedIntro)
    startupMode.value =
      fallback.startupMode === 'standard' || fallback.startupMode === 'fast'
        ? fallback.startupMode
        : 'full'
    reduceMotion.value = Boolean(fallback.reduceMotion)
    lastIntroVersion.value = fallback.lastIntroVersion
  }

  function persist(userId?: number | null): void {
    const id = userId === undefined ? loadedFor.value : userId
    const payload: StoredStartupPreference = {
      hasCompletedIntro: hasCompletedIntro.value,
      startupMode: startupMode.value,
      reduceMotion: reduceMotion.value,
      lastIntroVersion: lastIntroVersion.value,
    }
    try {
      window.localStorage.setItem(storageKey(id), JSON.stringify(payload))
    } catch {
      // 写入失败不阻断体验流程
    }
  }

  function markIntroCompleted(userId?: number | null): void {
    hasCompletedIntro.value = true
    lastIntroVersion.value = INTRO_VERSION
    persist(userId)
  }

  function resetIntro(userId?: number | null): void {
    hasCompletedIntro.value = false
    persist(userId)
  }

  function setMode(mode: StartupMode, userId?: number | null): void {
    startupMode.value = mode
    persist(userId)
  }

  function setReduceMotion(value: boolean, userId?: number | null): void {
    reduceMotion.value = value
    persist(userId)
  }

  return {
    hasCompletedIntro,
    startupMode,
    reduceMotion,
    lastIntroVersion,
    shouldReduceMotion,
    load,
    persist,
    markIntroCompleted,
    resetIntro,
    setMode,
    setReduceMotion,
  }
})
