import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  AnnouncementReadStatus,
  GroupAnnouncement,
  GroupAnnouncementPayload,
  GroupApplication,
  GroupApplicationPayload,
  GroupApplicationStatus,
  GroupDiscussion,
  GroupDiscussionPayload,
  GroupExitRequest,
  GroupExitRequestStatus,
  GroupListQuery,
  GroupMember,
  GroupPaper,
  GroupPaperPayload,
  GroupPayload,
  ResearchGroup,
} from '@/types/collab'

/** 发现页与我的小组共用 12 条一屏，参数与后端可选参数保持一致 */
function toListParams(query: GroupListQuery): Record<string, unknown> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return params
}

/** 发现公开小组：后端固定过滤 visibility=PUBLIC 且 status=ACTIVE */
export function fetchDiscoverGroups(query: GroupListQuery): Promise<PageResult<ResearchGroup>> {
  return http.get<PageResult<ResearchGroup>>('/v1/groups/discover', toListParams(query))
}

/** 我创建或加入的小组 */
export function fetchMyGroups(query: GroupListQuery): Promise<PageResult<ResearchGroup>> {
  return http.get<PageResult<ResearchGroup>>('/v1/groups/mine', toListParams(query))
}

/** 小组详情：公开小组任何登录用户可看，私密小组仅成员/导师可见 */
export function fetchGroup(groupId: number): Promise<ResearchGroup> {
  return http.get<ResearchGroup>(`/v1/groups/${groupId}`)
}

/** 创建小组，后端校验导师认证或管理员身份 */
export function createGroup(payload: GroupPayload): Promise<ResearchGroup> {
  return http.post<ResearchGroup>('/v1/groups', payload)
}

/** 编辑小组资料：导师、组长或管理员 */
export function updateGroup(groupId: number, payload: GroupPayload): Promise<ResearchGroup> {
  return http.put<ResearchGroup>(`/v1/groups/${groupId}`, payload)
}

/** 解散小组：软删除并向成员发送通知 */
export function deleteGroup(groupId: number): Promise<null> {
  return http.delete<null>(`/v1/groups/${groupId}`)
}

/** 成员列表，仅小组成员可见 */
export function fetchGroupMembers(groupId: number): Promise<GroupMember[]> {
  return http.get<GroupMember[]>(`/v1/groups/${groupId}/members`)
}

/** 移除成员，仅导师或管理员 */
export function removeGroupMember(groupId: number, userId: number): Promise<null> {
  return http.delete<null>(`/v1/groups/${groupId}/members/${userId}`)
}

/** 申请加入公开小组 */
export function applyToGroup(
  groupId: number,
  payload: GroupApplicationPayload,
): Promise<GroupApplication> {
  return http.post<GroupApplication>(`/v1/groups/${groupId}/applications`, payload)
}

/** 申请列表，仅导师或管理员；status 为空表示不筛选 */
export function fetchGroupApplications(
  groupId: number,
  query: { status?: GroupApplicationStatus | ''; pageNum: number; pageSize: number },
): Promise<PageResult<GroupApplication>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<PageResult<GroupApplication>>(`/v1/groups/${groupId}/applications`, params)
}

/** 通过申请，后端会校验人数上限并通知申请人 */
export function approveGroupApplication(
  groupId: number,
  applicationId: number,
): Promise<GroupApplication> {
  return http.post<GroupApplication>(
    `/v1/groups/${groupId}/applications/${applicationId}/approve`,
    {},
  )
}

/** 驳回申请，reason 会随通知发送给申请人 */
export function rejectGroupApplication(
  groupId: number,
  applicationId: number,
  reason: string | null,
): Promise<GroupApplication> {
  return http.post<GroupApplication>(
    `/v1/groups/${groupId}/applications/${applicationId}/reject`,
    { reason },
  )
}

/** 小组共享文献列表 */
export function fetchGroupPapers(
  groupId: number,
  query: { pageNum: number; pageSize: number },
): Promise<PageResult<GroupPaper>> {
  return http.get<PageResult<GroupPaper>>(`/v1/groups/${groupId}/papers`, {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  })
}

/** 共享文献到小组，后端校验文献对当前用户可访问 */
export function shareGroupPaper(
  groupId: number,
  payload: GroupPaperPayload,
): Promise<GroupPaper> {
  return http.post<GroupPaper>(`/v1/groups/${groupId}/papers`, payload)
}

/** 撤销共享，仅共享者或导师 */
export function removeGroupPaper(groupId: number, linkId: number): Promise<null> {
  return http.delete<null>(`/v1/groups/${groupId}/papers/${linkId}`)
}

/** 讨论列表，paperId 可空表示组内泛讨论 */
export function fetchGroupDiscussions(
  groupId: number,
  paperId?: number | null,
): Promise<GroupDiscussion[]> {
  const params: Record<string, unknown> = {}
  if (paperId !== null && paperId !== undefined) {
    params.paperId = paperId
  }
  return http.get<GroupDiscussion[]>(`/v1/groups/${groupId}/discussions`, params)
}

/** 发起讨论或回复，parentId 非空表示回复 */
export function createGroupDiscussion(
  groupId: number,
  payload: GroupDiscussionPayload,
): Promise<GroupDiscussion> {
  return http.post<GroupDiscussion>(`/v1/groups/${groupId}/discussions`, payload)
}

/** 删除讨论：作者或导师 */
export function deleteGroupDiscussion(groupId: number, discussionId: number): Promise<null> {
  return http.delete<null>(`/v1/groups/${groupId}/discussions/${discussionId}`)
}

/** 公告列表，置顶在前 */
export function fetchGroupAnnouncements(groupId: number): Promise<GroupAnnouncement[]> {
  return http.get<GroupAnnouncement[]>(`/v1/groups/${groupId}/announcements`)
}

/** 发布公告，仅导师或管理员 */
export function createGroupAnnouncement(
  groupId: number,
  payload: GroupAnnouncementPayload,
): Promise<GroupAnnouncement> {
  return http.post<GroupAnnouncement>(`/v1/groups/${groupId}/announcements`, payload)
}

/** 编辑公告，仅导师或管理员 */
export function updateGroupAnnouncement(
  groupId: number,
  announcementId: number,
  payload: GroupAnnouncementPayload,
): Promise<GroupAnnouncement> {
  return http.put<GroupAnnouncement>(
    `/v1/groups/${groupId}/announcements/${announcementId}`,
    payload,
  )
}

/** 删除公告，仅导师或管理员 */
export function deleteGroupAnnouncement(
  groupId: number,
  announcementId: number,
): Promise<null> {
  return http.delete<null>(`/v1/groups/${groupId}/announcements/${announcementId}`)
}

/** 标记公告已读，后端幂等处理（重复调用不新增记录） */
export function markGroupAnnouncementRead(
  groupId: number,
  announcementId: number,
): Promise<null> {
  return http.post<null>(`/v1/groups/${groupId}/announcements/${announcementId}/read`, {})
}

/** 公告已读情况，仅导师或管理员 */
export function fetchGroupAnnouncementReadStatus(
  groupId: number,
  announcementId: number,
): Promise<AnnouncementReadStatus> {
  return http.get<AnnouncementReadStatus>(
    `/v1/groups/${groupId}/announcements/${announcementId}/read-status`,
  )
}

/** 提交退出小组申请，重复待审时后端返回 40900 */
export function submitGroupExitRequest(
  groupId: number,
  reason: string | null,
): Promise<GroupExitRequest> {
  return http.post<GroupExitRequest>(`/v1/groups/${groupId}/exit-requests`, { reason })
}

/** 我提交的退出申请，跨小组返回，用于展示「申请退出小组」按钮状态 */
export function fetchMyGroupExitRequests(query: {
  pageNum: number
  pageSize: number
}): Promise<PageResult<GroupExitRequest>> {
  return http.get<PageResult<GroupExitRequest>>('/v1/groups/exit-requests/mine', {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  })
}

/** 小组退出申请列表，仅导师或管理员 */
export function fetchGroupExitRequests(
  groupId: number,
  query: { status?: GroupExitRequestStatus | ''; pageNum: number; pageSize: number },
): Promise<PageResult<GroupExitRequest>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<PageResult<GroupExitRequest>>(`/v1/groups/${groupId}/exit-requests`, params)
}

/** 通过退出申请，后端将成员置为 LEFT 并通知申请人 */
export function approveGroupExitRequest(
  groupId: number,
  requestId: number,
): Promise<GroupExitRequest> {
  return http.post<GroupExitRequest>(
    `/v1/groups/${groupId}/exit-requests/${requestId}/approve`,
    {},
  )
}

/** 驳回退出申请，rejectReason 必填 */
export function rejectGroupExitRequest(
  groupId: number,
  requestId: number,
  rejectReason: string,
): Promise<GroupExitRequest> {
  return http.post<GroupExitRequest>(
    `/v1/groups/${groupId}/exit-requests/${requestId}/reject`,
    { rejectReason },
  )
}
