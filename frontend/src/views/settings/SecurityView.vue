<script setup lang="ts">
import { onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import ZoteroConnectionCard from '@/components/settings/ZoteroConnectionCard.vue'
import OAuthIdentityCard from '@/components/settings/OAuthIdentityCard.vue'

const route = useRoute()

function providerLabel(raw: unknown): string {
  if (raw === 'google') {
    return 'Google'
  }
  if (raw === 'github') {
    return 'GitHub'
  }
  return '第三方'
}

onMounted(() => {
  const zotero = route.query.zotero
  if (zotero === 'connected') {
    ElMessage.success('Zotero 文献库已连接')
  } else if (zotero === 'bound') {
    ElMessage.success('Zotero 登录身份已绑定')
  } else if (zotero === 'error') {
    const message = route.query.message
    ElMessage.error(
      typeof message === 'string' && message ? message : 'Zotero 授权失败，请稍后重试',
    )
  }
  const oauth = route.query.oauth
  if (oauth === 'bound') {
    ElMessage.success(`${providerLabel(route.query.provider)} 登录身份已绑定`)
  } else if (oauth === 'error') {
    const message = route.query.message
    ElMessage.error(
      typeof message === 'string' && message ? message : '第三方登录授权失败，请稍后重试',
    )
  }
})
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <h2 class="page-title">安全设置</h2>
      <p class="page-desc">管理 Zotero 第三方服务连接与 Google / GitHub 第三方登录方式。</p>
    </header>

    <div class="security-grid">
      <ZoteroConnectionCard />
      <OAuthIdentityCard />
    </div>
  </section>
</template>

<style scoped>
.settings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.security-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4);
  align-items: stretch;
}

@media (max-width: 1080px) {
  .security-grid {
    grid-template-columns: 1fr;
  }
}
</style>
