import { ref } from 'vue'
import { fetchGlobalKnowledge } from '@/api/knowledge'
import type { Project } from '@/types/project'

const STORAGE_KEY = 'kg.preferred-project-id'

/**
 * 全局页面的默认项目选择：
 * 1) 优先使用上次选择的项目；
 * 2) 其次选择第一条有知识条目的项目；
 * 3) 最后回退到项目列表第一项。
 */
export function usePreferredProject() {
  const selectedProjectId = ref(0)

  function remember(projectId: number): void {
    if (projectId > 0) {
      window.localStorage.setItem(STORAGE_KEY, String(projectId))
    }
  }

  async function pickDefault(projects: Project[]): Promise<number> {
    if (projects.length === 0) {
      return 0
    }
    const stored = Number(window.localStorage.getItem(STORAGE_KEY) ?? 0)
    if (stored > 0 && projects.some((project) => project.id === stored)) {
      return stored
    }
    try {
      const result = await fetchGlobalKnowledge({ pageNum: 1, pageSize: 1 })
      const candidate = result.records[0]?.projectId
      if (candidate && projects.some((project) => project.id === candidate)) {
        return candidate
      }
    } catch {
      // 知识列表不可用时回退到第一个项目
    }
    return projects[0].id
  }

  return { selectedProjectId, remember, pickDefault }
}
