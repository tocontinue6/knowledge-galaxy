/** 术语状态：候选 / 已确认 / 已废弃，与后端 biz_project_glossary.status 一致 */
export type GlossaryStatus = 'CANDIDATE' | 'CONFIRMED' | 'DEPRECATED'

/** 项目术语条目 */
export interface GlossaryItem {
  id: number
  projectId: number
  term: string
  aliases: string[]
  definition: string | null
  domain: string | null
  status: GlossaryStatus
  sourcePaperId: number | null
  sourcePaperTitle: string | null
  createdAt: string | null
  updatedAt: string | null
}

export interface GlossaryInput {
  term: string
  aliases?: string[]
  definition?: string | null
  domain?: string | null
  status?: GlossaryStatus
  sourcePaperId?: number | null
}

/** 人工纠正：只提交需要覆盖的字段 */
export interface GlossaryCorrectionInput {
  term?: string
  aliases?: string[]
  definition?: string
  note?: string
}
