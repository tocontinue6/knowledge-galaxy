<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import ChatWorkspace from '@/views/assistant/components/ChatWorkspace.vue'

const route = useRoute()
const projectId = computed(() => Number(route.params.id ?? 0) || undefined)
</script>

<template>
  <ChatWorkspace mode="page" :project-id="projectId" />
</template>
