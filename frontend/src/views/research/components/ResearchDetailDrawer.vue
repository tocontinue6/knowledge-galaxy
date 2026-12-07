<script setup lang="ts">
import { computed, ref } from 'vue'
import { formatDateTime } from '@/utils/format'
import type { ResearchRecord } from '@/types/research'
import type { ShareResourceType } from '@/types/share'
import ShareResourceDialog from '@/components/share/ShareResourceDialog.vue'
import { fieldText, type ResearchResourceConfig } from '../researchResources'

const SHARE_TYPE_MAP: Record<string, ShareResourceType> = {
  ideas: 'IDEA',
  datasets: 'DATASET',
  models: 'MODEL',
  experiments: 'EXPERIMENT',
  achievements: 'ACHIEVEMENT',
}

interface Props {
  visible: boolean
  config: ResearchResourceConfig
  record: ResearchRecord | null
}

const props = defineProps<Props>()

const emit = defineEmits<{ 'update:visible': [value: boolean] }>()

const drawerVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const drawerTitle = computed(() => `${props.config.singular}详情`)
const shareVisible = ref(false)
const shareType = computed<ShareResourceType>(
  () => SHARE_TYPE_MAP[props.config.key] ?? 'PROJECT',
)
const shareTitle = computed(() => {
  if (!props.record) {
    return ''
  }
  const raw = (props.record as unknown as Record<string, unknown>)[props.config.titleKey]
  return typeof raw === 'string' ? raw : props.config.singular
})

const createdAtText = computed(() =>
  props.record ? formatDateTime(props.record.createdAt) : '—',
)

const updatedAtText = computed(() =>
  props.record ? formatDateTime(props.record.updatedAt) : '—',
)

/** 联合类型的记录在这里统一按字段名取值，渲染逻辑复用字段配置 */
function fieldValue(key: string): unknown {
  if (!props.record) {
    return null
  }
  return (props.record as unknown as Record<string, unknown>)[key]
}

function displayText(key: string): string {
  const field = props.config.fields.find((item) => item.key === key)
  return field ? fieldText(field, fieldValue(key)) : '—'
}
</script>

<template>
  <el-drawer v-model="drawerVisible" :title="drawerTitle" size="480px">
    <div v-if="record" class="detail-body">
      <div class="detail-actions">
        <el-button size="small" @click="shareVisible = true">分享</el-button>
      </div>
      <el-descriptions :column="1" border>
        <el-descriptions-item
          v-for="field in config.fields"
          :key="field.key"
          :label="field.label"
        >
          <span class="detail-value">{{ displayText(field.key) }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="创建时间">
          {{ createdAtText }}
        </el-descriptions-item>
        <el-descriptions-item label="更新时间">
          {{ updatedAtText }}
        </el-descriptions-item>
      </el-descriptions>
    </div>

    <ShareResourceDialog
      v-if="record"
      v-model:visible="shareVisible"
      :resource-type="shareType"
      :resource-id="record.id"
      :resource-title="shareTitle"
    />
  </el-drawer>
</template>

<style scoped>
.detail-body {
  padding-bottom: var(--space-6);
}

.detail-actions {
  display: flex;
  justify-content: flex-end;
  margin-bottom: var(--space-3);
}

.detail-value {
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
