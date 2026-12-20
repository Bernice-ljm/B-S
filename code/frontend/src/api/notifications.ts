import { reactive } from 'vue'
import { csrfHeaders, http } from './http'
import type { Page } from './types'

export type NotificationType = 'TASK_ASSIGNED' | 'APPLICATION_SUBMITTED' | 'APPLICATION_APPROVED'
  | 'APPLICATION_REJECTED' | 'APPLICATION_WITHDRAWN' | 'TASK_OVERDUE_REMINDER'
  | 'DELEGATION_CREATED' | 'DELEGATION_REVOKED' | 'TASK_DELEGATED' | 'DELEGATED_APPROVAL_COMPLETED'
export interface InAppNotification {
  id:number;notificationType:NotificationType;applicationId:number|null;delegationId:number|null
  applicationNo:string|null;applicationTitle:string|null;createdAt:string;readAt:string|null
}

export const notificationState = reactive({ unreadCount: 0 })

export const notificationsApi = {
  list: async (params: { page:number;size:number;unread?:boolean;type?:string }) =>
    (await http.get<Page<InAppNotification>>('/notifications', { params })).data,
  refreshUnreadCount: async () => {
    const result = (await http.get<{count:number}>('/notifications/unread-count')).data
    notificationState.unreadCount = result.count
    return result.count
  },
  markRead: async (id:number) => {
    await http.post(`/notifications/${id}/read`, null, { headers: await csrfHeaders() })
  },
  markAllRead: async () => {
    const result = (await http.post<{updated:number}>('/notifications/read-all', null,
      { headers: await csrfHeaders() })).data
    notificationState.unreadCount = 0
    return result
  },
}
