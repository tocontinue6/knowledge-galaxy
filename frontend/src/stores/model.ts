import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  fetchAiPreference,
  fetchModelProfiles,
  setAiDemoMode,
  setAiFallback,
} from '@/api/modelProfile'
import { fetchModelCatalog } from '@/api/modelCatalog'
import { fetchModelStatus } from '@/api/observability'
import type { AiPreference, ModelProfile } from '@/types/modelProfile'
import type { ModelCatalogItem } from '@/types/modelCatalog'
import type { ModelStatusItem } from '@/types/observability'

/**
 * 模型状态：档案列表与账号默认模型统一收口，供对话页与 AI 设置页共用。
 * 新建/设默认后统一刷新，避免各入口各自请求导致"某些入口仍用默认模型"。
 */
export const useModelStore = defineStore('model', () => {
  const profiles = ref<ModelProfile[]>([])
  const loading = ref(false)
  const loaded = ref(false)
  const error = ref('')
  /** 当前生效模型：0 表示平台默认；新会话默认取账号默认模型 */
  const selectedProfileId = ref(0)
  /** 演示模式：开启后所有 Agent 调用强制离线 Mock */
  const demoMode = ref(false)
  /** 演示模式是否由用户手动设置，手动开启时自动解除规则不覆盖 */
  const demoModeManual = ref(false)
  /** 主模型失败时自动回退平台模型 */
  const fallbackEnabled = ref(false)
  /** 平台模型目录（启用条目），用于展示倍率与免费标签 */
  const catalog = ref<ModelCatalogItem[]>([])
  /** 最近 24h 模型状态：成功率与平均延迟 */
  const modelStatus = ref<ModelStatusItem[]>([])
  const platformProvider = ref('')
  const defaultDemoMode = ref(false)
  /** 当前账号是否允许使用平台默认模型与服务端平台 Key（仅演示账号） */
  const platformAllowed = ref(true)
  const preferenceLoaded = ref(false)
  const preferenceLoading = ref(false)

  const defaultProfile = computed(
    () => profiles.value.find((profile) => profile.isDefault) ?? null,
  )
  const accountProfileId = computed(() => defaultProfile.value?.id ?? 0)
  /** 已配置的真实模型（排除平台共享与 mock），用于首次配置引导 */
  const realProfiles = computed(
    () => profiles.value.filter((profile) => !profile.platform && profile.provider !== 'mock'),
  )

  /** 拉取可见档案；失败时保留空列表并记录错误文案，由页面决定是否提示 */
  async function refresh(): Promise<void> {
    loading.value = true
    error.value = ''
    try {
      profiles.value = await fetchModelProfiles()
      loaded.value = true
      // 选择失效（档案被删除/停用）或尚未选择时，回落到账号默认
      const selected = profiles.value.find((profile) => profile.id === selectedProfileId.value)
      if (!selected || selected.status !== 'ACTIVE') {
        selectedProfileId.value = accountProfileId.value
      }
    } catch {
      profiles.value = []
      error.value = '模型档案加载失败'
    } finally {
      loading.value = false
    }
  }

  /** 首次进入弹窗等场景按需加载，避免重复请求 */
  async function ensureLoaded(): Promise<void> {
    if (!loaded.value && !loading.value) {
      await refresh()
    }
  }

  /** 拉取演示模式偏好；失败时保持当前展示，开关仍可手动操作 */
  async function loadPreference(): Promise<void> {
    preferenceLoading.value = true
    try {
      applyPreference(await fetchAiPreference())
    } catch {
      // 偏好加载失败不阻断对话，用户仍可手动切换
    } finally {
      preferenceLoading.value = false
    }
  }

  /** 首次进入页面按需加载偏好 */
  async function ensurePreference(): Promise<void> {
    if (!preferenceLoaded.value && !preferenceLoading.value) {
      await loadPreference()
    }
  }

  /** 拉取平台模型目录；失败时保持空列表，面板不展示倍率即可 */
  async function loadCatalog(): Promise<void> {
    try {
      catalog.value = await fetchModelCatalog()
    } catch {
      catalog.value = []
    }
  }

  /** 拉取最近 24h 模型状态；失败时保持空列表，面板回退到最近测试延迟 */
  async function loadModelStatus(): Promise<void> {
    try {
      modelStatus.value = await fetchModelStatus(24)
    } catch {
      modelStatus.value = []
    }
  }

  /** 手动切换演示模式：后端记录为手动设置，自动解除规则不再覆盖 */
  async function toggleDemoMode(enabled: boolean): Promise<AiPreference> {
    const preference = await setAiDemoMode(enabled)
    applyPreference(preference)
    return preference
  }

  /** 切换主模型失败自动回退平台 */
  async function toggleFallback(enabled: boolean): Promise<AiPreference> {
    const preference = await setAiFallback(enabled)
    applyPreference(preference)
    return preference
  }

  function applyPreference(preference: AiPreference): void {
    demoMode.value = preference.demoMode
    demoModeManual.value = preference.manualOverride
    fallbackEnabled.value = preference.fallbackEnabled
    platformProvider.value = preference.platformProvider
    defaultDemoMode.value = preference.defaultDemoMode
    platformAllowed.value = preference.platformAllowed ?? true
    preferenceLoaded.value = true
  }

  /** 显式选择模型：0 表示平台默认 */
  function select(id: number): void {
    selectedProfileId.value = id
  }

  /** 新会话回到账号默认模型 */
  function resetToAccountDefault(): void {
    selectedProfileId.value = accountProfileId.value
  }

  return {
    profiles,
    loading,
    loaded,
    error,
    selectedProfileId,
    demoMode,
    demoModeManual,
    fallbackEnabled,
    catalog,
    modelStatus,
    platformProvider,
    defaultDemoMode,
    platformAllowed,
    preferenceLoaded,
    preferenceLoading,
    defaultProfile,
    accountProfileId,
    realProfiles,
    refresh,
    ensureLoaded,
    loadPreference,
    ensurePreference,
    toggleDemoMode,
    toggleFallback,
    loadCatalog,
    loadModelStatus,
    select,
    resetToAccountDefault,
  }
})
