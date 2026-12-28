/** 通知类型，与后端 biz_notification.notify_type 取值一致 */
export type NotificationType =
  | 'GROUP_APPLICATION'
  | 'GROUP_APPROVED'
  | 'GROUP_REJECTED'
  | 'GROUP_DISCUSSION'
  | 'GROUP_ANNOUNCEMENT'
  | 'GROUP_EXIT'
  | 'RESOURCE_SHARED'
  | 'QUOTA_ALERT'
  | 'PAPER_GRAPH'
  | 'PAPER_MAINLINE'
  | 'SYSTEM'

/** 通知业务对象类型：GROUP 指向小组，SHARE 指向分享记录，FILE 指向文献文件 */
export type NotificationBusinessType =
  | 'GROUP'
  | 'GROUP_APPLICATION'
  | 'SHARE'
  | 'FILE'
  | 'PAPER_GRAPH'
  | 'PAPER_MAINLINE'

/** 站内通知，字段与后端 NotificationResponse 一一对应 */
export interface NotificationItem {
  id: number
  notifyType: NotificationType
  title: string
  content: string | null
  businessType: NotificationBusinessType | null
  businessId: number | null
  /** 后端返回布尔语义，true 表示已读 */
  read: boolean
  createdAt: string
}

/** 通知列表查询参数，unreadOnly 为 true 时只看未读 */
export interface NotificationListQuery {
  unreadOnly: boolean
  pageNum: number
  pageSize: number
}
