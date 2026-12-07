import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { NotificationItem, NotificationListQuery } from '@/types/notification'

/** 我的通知列表，unreadOnly 为 true 时只返回未读 */
export function fetchNotifications(
  query: NotificationListQuery,
): Promise<PageResult<NotificationItem>> {
  return http.get<PageResult<NotificationItem>>('/v1/notifications', {
    unreadOnly: query.unreadOnly,
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  })
}

/** 未读通知数量，用于列表页角标 */
export function fetchUnreadNotificationCount(): Promise<number> {
  return http.get<number>('/v1/notifications/unread-count')
}

/** 标记单条通知已读 */
export function markNotificationRead(notificationId: number): Promise<null> {
  return http.post<null>(`/v1/notifications/${notificationId}/read`, {})
}

/** 全部标记已读，返回本次更新条数 */
export function markAllNotificationsRead(): Promise<number> {
  return http.post<number>('/v1/notifications/read-all', {})
}

/** 删除通知（软删除） */
export function deleteNotification(notificationId: number): Promise<null> {
  return http.delete<null>(`/v1/notifications/${notificationId}`)
}
