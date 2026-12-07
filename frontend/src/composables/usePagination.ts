import { computed, ref } from 'vue'
import type { PageResult } from '@/types/api'

/**
 * 列表分页状态，与后端 PageResult 契约对齐（pageNum 从 1 开始，pageSize 上限 100）。
 * 页面只通过本 composable 读写分页，不直接操作组件内部状态。
 */
export function usePagination(initialPageSize = 20) {
  const pageNum = ref(1)
  const pageSize = ref(Math.min(initialPageSize, 100))
  const total = ref(0)

  const pageCount = computed(() => Math.ceil(total.value / pageSize.value) || 1)

  /** 用接口返回的分页信息回写本地状态 */
  function applyPage(result: Pick<PageResult<unknown>, 'total' | 'pageNum' | 'pageSize'>): void {
    total.value = result.total
    pageNum.value = result.pageNum
    pageSize.value = result.pageSize
  }

  function resetPage(): void {
    pageNum.value = 1
  }

  return { pageNum, pageSize, total, pageCount, applyPage, resetPage }
}
