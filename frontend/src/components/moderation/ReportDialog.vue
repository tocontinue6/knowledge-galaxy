<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createReport } from '@/api/moderation'
import { isApiError } from '@/request/error'
import type { ReportResourceType } from '@/types/moderation'
import { REPORT_REASON_OPTIONS } from '@/types/moderation'

const props = defineProps<{
  visible: boolean
  resourceType: ReportResourceType
  resourceId: number
  resourceTitle: string
}>()

const emit = defineEmits<{ 'update:visible': [value: boolean] }>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const submitting = ref(false)
const form = reactive({ reason: REPORT_REASON_OPTIONS[0], description: '' })

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      form.reason = REPORT_REASON_OPTIONS[0]
      form.description = ''
    }
  },
)

async function submit(): Promise<void> {
  if (submitting.value) {
    return
  }
  submitting.value = true
  try {
    await createReport({
      resourceType: props.resourceType,
      resourceId: props.resourceId,
      reason: form.reason,
      description: form.description.trim() || null,
    })
    ElMessage.success('举报已提交，管理员会尽快处理')
    dialogVisible.value = false
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '举报提交失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="dialogVisible" title="举报资源" width="480px">
    <p class="dialog-hint">举报对象：{{ resourceTitle }}</p>
    <el-form label-width="80px" label-position="left">
      <el-form-item label="举报原因">
        <el-select v-model="form.reason" class="full-width">
          <el-option v-for="reason in REPORT_REASON_OPTIONS" :key="reason" :label="reason" :value="reason" />
        </el-select>
      </el-form-item>
      <el-form-item label="补充说明">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="4"
          maxlength="1000"
          show-word-limit
          placeholder="可补充具体问题位置或理由"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="danger" :loading="submitting" @click="submit">提交举报</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-hint {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.full-width {
  width: 100%;
}
</style>
