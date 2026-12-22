import type { ApiResponse } from '@/types/api'
import { ApiError, ResultCode } from '@/request/error'
import { createTraceId } from '@/utils/format'
import { getDashboardSummary, resetDashboardMock } from './dashboard'
import {
  createProjectMock,
  deleteProjectMock,
  getProjectMock,
  getProjectOverviewMock,
  listProjectsMock,
  resetProjectMock,
  updateProjectMock,
} from './project'
import {
  createFolderMock,
  deleteFileMock,
  deleteFolderMock,
  getFileMock,
  listFoldersMock,
  listProjectFilesMock,
  moveFileMock,
  resetFileMock,
  retryFileMock,
  updateFolderMock,
  uploadProjectFileMock,
} from './file'
import {
  cancelTaskMock,
  getTaskMock,
  listTasksMock,
  resetTaskMock,
  retryTaskMock,
} from './task'
import {
  getPaperByFileMock,
  getPaperMock,
  getPaperOutlineMock,
  getPaperPageMock,
  linkPaperToProjectMock,
  listGlobalPapersMock,
  listProjectPapersMock,
  resetPaperMock,
  unlinkProjectPaperMock,
  updatePaperMetadataMock,
  updateProjectPaperMock,
} from './paper'
import {
  currentUserMock,
  loginMock,
  logoutMock,
  refreshMock,
  registerMock,
  resetAuthMock,
} from './auth'
import {
  comparePapersMock,
  getSummaryMock,
  requestSummaryMock,
  resetAnalysisMock,
} from './analysis'
import {
  approveKnowledgeMock,
  createKnowledgeMock,
  deleteKnowledgeMock,
  getKnowledgeMock,
  listGlobalKnowledgeMock,
  listKnowledgeSourcesMock,
  listProjectKnowledgeMock,
  rejectKnowledgeMock,
  requestKnowledgeExtractionMock,
  resetKnowledgeMock,
  updateKnowledgeMock,
} from './knowledge'

/** Mock 请求描述，字段与真实请求同构 */
export interface MockRequest {
  method: string
  url: string
  params?: Record<string, unknown>
  data?: unknown
}

type MockHandler = (request: MockRequest) => unknown

/** 带路径参数的 Mock 路由，匹配 /v1/projects/{id} 这类接口 */
interface MockPatternRoute {
  method: string
  pattern: RegExp
  handler: (request: MockRequest, matches: RegExpMatchArray) => unknown
}

/** Mock 路由表：键为 “METHOD 路径”，与真实接口路径完全一致 */
const MOCK_ROUTES: Record<string, MockHandler> = {
  'GET /v1/dashboard/summary': () => getDashboardSummary(),
  'GET /v1/projects': (request) => listProjectsMock(request.params),
  'POST /v1/projects': (request) => createProjectMock(request.data),
  'GET /v1/tasks': (request) => listTasksMock(request.params),
  // 全局文献列表：keyword 匹配标题，分页参数与真实接口一致
  'GET /v1/papers': (request) => listGlobalPapersMock(request.params),
  // 全局知识列表：跨项目聚合，筛选参数与真实接口一致
  'GET /v1/knowledge': (request) => listGlobalKnowledgeMock(request.params),
  // 多文献比较：与 /v1/papers/{id} 路径不冲突，走精确匹配
  'POST /v1/papers/compare': (request) => comparePapersMock(request.data),
  // 认证接口：路径与真实后端 /api/v1 同构，返回体结构也保持一致
  'POST /v1/auth/register': (request) => registerMock(request.data),
  'POST /v1/auth/login': (request) => loginMock(request.data),
  'POST /v1/auth/refresh': (request) => refreshMock(request.data),
  'POST /v1/auth/logout': (request) => logoutMock(request.data),
  'GET /v1/users/me': () => currentUserMock(),
  // Zotero 集成：离线演示模式返回空连接与登录方式，授权类入口明确提示需真实后端
  'GET /v1/zotero/connections': () => ({ connections: [], devApiKeyEnabled: false }),
  'GET /v1/auth/zotero/identities': () => ({ identities: [], hasPassword: true, hasEmail: true }),
  // 第三方登录：离线演示模式仅邮箱密码可用，其余入口关闭
  'GET /v1/auth/providers': () => ({
    password: true,
    emailCode: false,
    zotero: false,
    google: false,
    github: false,
  }),
  'GET /v1/auth/identities': () => ({ identities: [], hasPassword: true, hasEmail: true }),
  'POST /v1/auth/oauth/google/bind': () => zoteroMockUnsupported(),
  'POST /v1/auth/oauth/github/bind': () => zoteroMockUnsupported(),
  'GET /v1/auth/oauth/google/authorize': () => zoteroMockUnsupported(),
  'GET /v1/auth/oauth/github/authorize': () => zoteroMockUnsupported(),
  'POST /v1/auth/oauth/exchange': () => zoteroMockUnsupported(),
  'DELETE /v1/auth/identities/GOOGLE': () => zoteroMockUnsupported(),
  'DELETE /v1/auth/identities/GITHUB': () => zoteroMockUnsupported(),
  'GET /v1/auth/zotero/authorize': () => zoteroMockUnsupported(),
  'POST /v1/auth/zotero/exchange': () => zoteroMockUnsupported(),
  'POST /v1/auth/zotero/bind': () => zoteroMockUnsupported(),
  'DELETE /v1/auth/zotero/bind': () => zoteroMockUnsupported(),
  'POST /v1/zotero/connections/authorize': () => zoteroMockUnsupported(),
  'POST /v1/zotero/connections/api-key': () => zoteroMockUnsupported(),
}

/** 离线演示模式不支持真实 Zotero OAuth 授权，给出明确可读提示 */
function zoteroMockUnsupported(): never {
  throw new ApiError({
    code: ResultCode.BUSINESS_RULE_VIOLATION,
    message: '离线演示模式不支持 Zotero 授权，请连接真实后端服务后使用',
    status: 422,
    traceId: createTraceId(),
    data: null,
  })
}

/** 路径参数路由：各方法的前缀均做完整锚定，匹配顺序不影响结果 */
const MOCK_PATTERN_ROUTES: MockPatternRoute[] = [
  // 文献阅读：路径均完整锚定，与文件路由互不影响
  {
    method: 'GET',
    pattern: /^\/v1\/papers\/(\d+)\/pages\/(\d+)$/,
    handler: (_request, matches) => getPaperPageMock(Number(matches[1]), Number(matches[2])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/papers\/(\d+)\/outline$/,
    handler: (_request, matches) => getPaperOutlineMock(Number(matches[1])),
  },
  // 文献智能分析：发起摘要返回异步任务，查询摘要未生成时返回 404 / 40400
  {
    method: 'POST',
    pattern: /^\/v1\/papers\/(\d+)\/analysis$/,
    handler: (_request, matches) => requestSummaryMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/papers\/(\d+)\/analysis$/,
    handler: (_request, matches) => getSummaryMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/files\/(\d+)\/paper$/,
    handler: (_request, matches) => getPaperByFileMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/papers\/(\d+)$/,
    handler: (_request, matches) => getPaperMock(Number(matches[1])),
  },
  {
    method: 'PUT',
    pattern: /^\/v1\/papers\/(\d+)$/,
    handler: (request, matches) => updatePaperMetadataMock(Number(matches[1]), request.data),
  },
  // 项目文献：列表、关联、阅读属性与解除关联
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)\/papers$/,
    handler: (request, matches) => listProjectPapersMock(Number(matches[1]), request.params),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/projects\/(\d+)\/papers$/,
    handler: (request, matches) => linkPaperToProjectMock(Number(matches[1]), request.data),
  },
  // 项目知识：列表、手工新建、AI 抽取；带子路径的路由排在纯 /knowledge 之前
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)\/knowledge$/,
    handler: (request, matches) => listProjectKnowledgeMock(Number(matches[1]), request.params),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/projects\/(\d+)\/knowledge$/,
    handler: (request, matches) => createKnowledgeMock(Number(matches[1]), request.data),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/projects\/(\d+)\/knowledge\/extract$/,
    handler: (request, matches) =>
      requestKnowledgeExtractionMock(Number(matches[1]), request.data),
  },
  // 知识详情、编辑、删除、审核与来源证据
  {
    method: 'GET',
    pattern: /^\/v1\/knowledge\/(\d+)\/sources$/,
    handler: (_request, matches) => listKnowledgeSourcesMock(Number(matches[1])),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/knowledge\/(\d+)\/approve$/,
    handler: (request, matches) => approveKnowledgeMock(Number(matches[1]), request.data),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/knowledge\/(\d+)\/reject$/,
    handler: (request, matches) => rejectKnowledgeMock(Number(matches[1]), request.data),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/knowledge\/(\d+)$/,
    handler: (_request, matches) => getKnowledgeMock(Number(matches[1])),
  },
  {
    method: 'PUT',
    pattern: /^\/v1\/knowledge\/(\d+)$/,
    handler: (request, matches) => updateKnowledgeMock(Number(matches[1]), request.data),
  },
  {
    method: 'DELETE',
    pattern: /^\/v1\/knowledge\/(\d+)$/,
    handler: (_request, matches) => deleteKnowledgeMock(Number(matches[1])),
  },
  {
    method: 'PUT',
    pattern: /^\/v1\/projects\/(\d+)\/papers\/(\d+)$/,
    handler: (request, matches) =>
      updateProjectPaperMock(Number(matches[1]), Number(matches[2]), request.data),
  },
  {
    method: 'DELETE',
    pattern: /^\/v1\/projects\/(\d+)\/papers\/(\d+)$/,
    handler: (_request, matches) => unlinkProjectPaperMock(Number(matches[1]), Number(matches[2])),
  },
  // 文件与目录：带子路径的路由排在纯 /files/{id} 之前，避免被宽泛规则抢先匹配
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)\/files$/,
    handler: (request, matches) => listProjectFilesMock(Number(matches[1]), request.params),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/projects\/(\d+)\/files$/,
    handler: (request, matches) => uploadProjectFileMock(Number(matches[1]), request.data),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)\/folders$/,
    handler: (_request, matches) => listFoldersMock(Number(matches[1])),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/projects\/(\d+)\/folders$/,
    handler: (request, matches) => createFolderMock(Number(matches[1]), request.data),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/files\/(\d+)\/retry$/,
    handler: (_request, matches) => retryFileMock(Number(matches[1])),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/files\/(\d+)\/move$/,
    handler: (request, matches) => moveFileMock(Number(matches[1]), request.data),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/files\/(\d+)$/,
    handler: (_request, matches) => getFileMock(Number(matches[1])),
  },
  {
    method: 'DELETE',
    pattern: /^\/v1\/files\/(\d+)$/,
    handler: (_request, matches) => deleteFileMock(Number(matches[1])),
  },
  {
    method: 'PUT',
    pattern: /^\/v1\/folders\/(\d+)$/,
    handler: (request, matches) => updateFolderMock(Number(matches[1]), request.data),
  },
  {
    method: 'DELETE',
    pattern: /^\/v1\/folders\/(\d+)$/,
    handler: (_request, matches) => deleteFolderMock(Number(matches[1])),
  },
  // 任务：列表走精确路由，其余按 id 处理
  {
    method: 'POST',
    pattern: /^\/v1\/tasks\/(\d+)\/retry$/,
    handler: (_request, matches) => retryTaskMock(Number(matches[1])),
  },
  {
    method: 'POST',
    pattern: /^\/v1\/tasks\/(\d+)\/cancel$/,
    handler: (_request, matches) => cancelTaskMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/tasks\/(\d+)$/,
    handler: (_request, matches) => getTaskMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)\/overview$/,
    handler: (_request, matches) => getProjectOverviewMock(Number(matches[1])),
  },
  {
    method: 'GET',
    pattern: /^\/v1\/projects\/(\d+)$/,
    handler: (_request, matches) => getProjectMock(Number(matches[1])),
  },
  {
    method: 'PUT',
    pattern: /^\/v1\/projects\/(\d+)$/,
    handler: (request, matches) => updateProjectMock(Number(matches[1]), request.data),
  },
  {
    method: 'DELETE',
    pattern: /^\/v1\/projects\/(\d+)$/,
    handler: (_request, matches) => deleteProjectMock(Number(matches[1])),
  },
]

const MOCK_DELAY_MS = 180

/** Mock 开关，与 http.ts 使用同一份环境变量 */
export const isMockEnabled = import.meta.env.VITE_USE_MOCK === 'true'

/** 按路由表返回与真实后端同构的响应体（不另建 axios 实例） */
export async function requestMock<T>(request: MockRequest): Promise<ApiResponse<T>> {
  const method = request.method.toUpperCase()
  const routeKey = `${method} ${request.url}`
  await delay(MOCK_DELAY_MS)

  const exactHandler = MOCK_ROUTES[routeKey]
  if (exactHandler) {
    return buildResponse<T>(exactHandler(request))
  }

  const matched = MOCK_PATTERN_ROUTES.find(
    (route) => route.method === method && route.pattern.test(request.url),
  )
  const matches = matched ? request.url.match(matched.pattern) : null
  if (matched && matches) {
    return buildResponse<T>(matched.handler(request, matches))
  }

  throw new ApiError({
    code: ResultCode.NOT_FOUND,
    message: `Mock 层未实现该接口：${routeKey}`,
    status: 404,
    traceId: createTraceId(),
    data: null,
  })
}

function buildResponse<T>(data: unknown): ApiResponse<T> {
  return {
    code: ResultCode.OK,
    message: 'success',
    data: data as T,
    traceId: createTraceId(),
  }
}

/** 一键重置全部 Mock 数据，供开发调试使用 */
export function resetMockData(): void {
  resetProjectMock()
  resetDashboardMock()
  resetAuthMock()
  resetFileMock()
  resetTaskMock()
  resetPaperMock()
  resetAnalysisMock()
  resetKnowledgeMock()
}

declare global {
  interface Window {
    /** 开发环境暴露的重置入口，控制台执行 __resetMockData() 即可还原假数据 */
    __resetMockData?: () => void
  }
}

if (isMockEnabled && import.meta.env.DEV) {
  window.__resetMockData = resetMockData
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => {
    window.setTimeout(resolve, ms)
  })
}
