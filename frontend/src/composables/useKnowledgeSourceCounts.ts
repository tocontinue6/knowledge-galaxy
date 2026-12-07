import { ref } from 'vue'
import { fetchKnowledgeSources } from '@/api/knowledge'
import type { KnowledgeItem } from '@/types/knowledge'

/**
 * 知识来源数：列表接口的 sources 恒为空数组，只能按行查来源接口补齐。
 * 只补当前页缺失的行，失败时保持占位，不影响列表主流程。
 */
export function useKnowledgeSourceCounts() {
  const sourceCounts = ref<Record<number, number>>({})

  async function loadSourceCounts(records: KnowledgeItem[]): Promise<void> {
    const missing = records.filter((item) => sourceCounts.value[item.id] === undefined)
    if (missing.length === 0) {
      return
    }
    const results = await Promise.all(
      missing.map(async (item) => {
        try {
          const sources = await fetchKnowledgeSources(item.id)
          return { id: item.id, count: sources.length }
        } catch {
          return null
        }
      }),
    )
    const patch: Record<number, number> = { ...sourceCounts.value }
    results.forEach((result) => {
      if (result) {
        patch[result.id] = result.count
      }
    })
    sourceCounts.value = patch
  }

  function resetSourceCounts(): void {
    sourceCounts.value = {}
  }

  return { sourceCounts, loadSourceCounts, resetSourceCounts }
}
