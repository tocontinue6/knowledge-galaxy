<script setup lang="ts">
import type { KnowledgeReviewStatus } from '@/types/knowledge'
import { REVIEW_STATUS_LABELS, REVIEW_STATUS_TONES } from '@/utils/knowledge'

interface Props {
  status: KnowledgeReviewStatus
  /** 驳回原因，仅在 REJECTED 且有值时展示 */
  note?: string | null
  /** 是否展示驳回原因，详情页另有独立提示块时置为 false */
  showNote?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  note: null,
  showNote: true,
})
</script>

<template>
  <div class="review-status">
    <el-tag :type="REVIEW_STATUS_TONES[props.status]" size="small" effect="light">
      {{ REVIEW_STATUS_LABELS[props.status] }}
    </el-tag>
    <span v-if="props.status === 'PENDING'" class="review-hint review-hint--warning">
      待审核，暂不参与 AI 检索
    </span>
    <span
      v-else-if="props.status === 'REJECTED' && props.showNote && props.note"
      class="review-hint review-hint--danger"
      :title="props.note"
    >
      驳回原因：{{ props.note }}
    </span>
  </div>
</template>

<style scoped>
.review-status {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-1);
}

.review-hint {
  max-width: 100%;
  overflow: hidden;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-tight);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.review-hint--warning {
  color: var(--color-warning);
}

.review-hint--danger {
  color: var(--color-danger);
}
</style>
