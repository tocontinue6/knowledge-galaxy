/**
 * Agent 功能标记注册表。
 *
 * 约定：新增的 Agent 入口或文档动作必须在模板元素上加 `data-feature="..."`，
 * 并在本文件登记；页面美化与功能裁剪时按标记定位，后端接口不依赖具体页面结构。
 */
export const AGENT_FEATURES = {
  summarize: 'agent.summarize',
  translate: 'agent.translate',
  selectionAsk: 'agent.selectionAsk',
  collectLinks: 'agent.collectLinks',
  modelSwitcher: 'model.switcher',
  modelByok: 'model.byok',
  modelAdd: 'model.add',
  modelTemplate: 'model.template',
  modelProbe: 'model.probe',
  modelApiDemo: 'model.apiDemo',
  modelDemoMode: 'model.demoMode',
  glossaryPanel: 'glossary.panel',
  usageBadge: 'usage.badge',
  usageBill: 'usage.bill',
  modelCatalog: 'model.catalog',
  modelObservability: 'model.observability',
  modelStatus: 'model.status',
  answerFeedback: 'feedback.answer',
  memory: 'agent.memory',
  memoryAdd: 'memory.add',
  memoryEdit: 'memory.edit',
  memorySave: 'memory.save',
  memoryStatus: 'memory.status',
  memoryDelete: 'memory.delete',
  memoryHistory: 'memory.history',
  memoryAccept: 'memory.candidate.accept',
  memoryReject: 'memory.candidate.reject'
} as const

export type AgentFeature = (typeof AGENT_FEATURES)[keyof typeof AGENT_FEATURES]

export interface FeatureMarker {
  'data-feature': AgentFeature
}

/** 生成可直接 v-bind 到元素上的功能标记。 */
export function featureMarker(feature: AgentFeature): FeatureMarker {
  return { 'data-feature': feature }
}
