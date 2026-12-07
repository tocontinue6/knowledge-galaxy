/** 小组可见性，与后端 biz_research_group.visibility 取值一致 */
export type GroupVisibility = 'PUBLIC' | 'PRIVATE'

/** 招募状态，与后端 biz_research_group.recruit_status 取值一致 */
export type GroupRecruitStatus = 'OPEN' | 'CLOSED'

/** 当前用户在小组成员的身份；MENTOR 来自 group.mentorId，NONE 表示非成员 */
export type GroupMyRole = 'MENTOR' | 'LEADER' | 'MEMBER' | 'NONE'

/** 加入申请状态 */
export type GroupApplicationStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

/** 科研小组，字段与后端 GroupResponse 一一对应 */
export interface ResearchGroup {
  id: number
  name: string
  mentorId: number
  mentorName: string | null
  description: string | null
  researchFields: string | null
  keywords: string[]
  recruitStatus: GroupRecruitStatus
  recruitCount: number
  recruitRequirements: string | null
  teamFeatures: string | null
  achievements: string | null
  mentorIntro: string | null
  visibility: GroupVisibility
  maxMembers: number
  status: string
  memberCount: number
  myRole: GroupMyRole
  /** 后端判定的管理权限（导师或管理员） */
  canManage: boolean
  createdAt: string
  updatedAt: string
}

/** 小组列表查询参数，pageNum 从 1 开始 */
export interface GroupListQuery {
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 创建/编辑小组请求体 */
export interface GroupPayload {
  name: string
  description: string | null
  researchFields: string | null
  keywords: string[]
  recruitStatus: GroupRecruitStatus
  recruitCount: number
  recruitRequirements: string | null
  teamFeatures: string | null
  achievements: string | null
  mentorIntro: string | null
  visibility: GroupVisibility
  maxMembers: number
}

/** 小组成员 */
export interface GroupMember {
  id: number
  groupId: number
  userId: number
  displayName: string
  memberRole: 'LEADER' | 'MEMBER'
  status: string
  joinedAt: string | null
}

/** 加入申请请求体 */
export interface GroupApplicationPayload {
  name: string
  major: string | null
  grade: string | null
  intro: string | null
  researchExperience: string | null
  interests: string | null
  skills: string | null
  attachmentUrl: string | null
}

/** 加入申请，字段与后端 GroupApplicationResponse 一一对应 */
export interface GroupApplication {
  id: number
  groupId: number
  applicantId: number
  applicantName: string
  name: string
  major: string | null
  grade: string | null
  intro: string | null
  researchExperience: string | null
  interests: string | null
  skills: string | null
  attachmentUrl: string | null
  status: GroupApplicationStatus
  rejectReason: string | null
  reviewedBy: number | null
  reviewedAt: string | null
  createdAt: string
}

/** 小组共享文献 */
export interface GroupPaper {
  id: number
  groupId: number
  paperId: number
  paperTitle: string
  sharedBy: number
  sharedByName: string
  note: string | null
  createdAt: string
}

/** 共享文献请求体 */
export interface GroupPaperPayload {
  paperId: number
  note: string | null
}

/** 小组讨论 */
export interface GroupDiscussion {
  id: number
  groupId: number
  paperId: number | null
  userId: number
  userName: string
  parentId: number | null
  content: string
  createdAt: string
}

/** 发起讨论请求体 */
export interface GroupDiscussionPayload {
  content: string
  paperId: number | null
  parentId: number | null
}

/** 小组公告 */
export interface GroupAnnouncement {
  id: number
  groupId: number
  title: string
  content: string
  pinned: boolean
  publishedBy: number
  publishedByName: string
  createdAt: string
  updatedAt: string
  /** 当前用户是否已读 */
  readByMe: boolean
  /** 已读人数 */
  readCount: number
}

/** 发布/编辑公告请求体 */
export interface GroupAnnouncementPayload {
  title: string
  content: string
  pinned: boolean
}

/** 公告已读成员明细 */
export interface AnnouncementReader {
  userId: number
  displayName: string
  readAt: string
}

/** 公告已读统计，导师查看已读/未读人数 */
export interface AnnouncementReadStatus {
  announcementId: number
  readCount: number
  unreadCount: number
  totalMembers: number
  readers: AnnouncementReader[]
}

/** 退出申请状态 */
export type GroupExitRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

/** 小组退出申请，字段与后端 GroupExitRequestResponse 一一对应 */
export interface GroupExitRequest {
  id: number
  groupId: number
  groupName: string
  userId: number
  userName: string
  reason: string | null
  status: GroupExitRequestStatus
  reviewedBy: number | null
  reviewedAt: string | null
  rejectReason: string | null
  createdAt: string
}
