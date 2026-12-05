import { csrfHeaders, http } from './http'
import type { ApplicationDetails, ApplicationSummary, Page, PendingTask, PublishedTemplate } from './types'

export const applicationsApi = {
  mine: async () => (await http.get<Page<ApplicationSummary>>('/applications/mine')).data,
  details: async (id: number) => (await http.get<ApplicationDetails>(`/applications/${id}`)).data,
  templates: async () => (await http.get<PublishedTemplate[]>('/applications/templates/published')).data,
  createProcurement: async (body: unknown) => (await http.post<{ id: number; rowVersion: number }>(
    '/applications/procurement', body, { headers: await csrfHeaders() })).data,
  createCustom: async (body: unknown) => (await http.post<{ id: number; rowVersion: number }>(
    '/applications/custom', body, { headers: await csrfHeaders() })).data,
  submit: async (id: number, rowVersion: number) => (await http.post(
    `/applications/${id}/submit`, { expectedDraftVersion: rowVersion, idempotencyKey: crypto.randomUUID() },
    { headers: await csrfHeaders() })).data,
  pending: async () => (await http.get<Page<PendingTask>>('/workflow/tasks/pending')).data,
  act: async (taskId: number, action: 'APPROVE' | 'REJECT', comment: string) => (await http.post(
    `/workflow/tasks/${taskId}/actions`, { action, comment: comment || null, idempotencyKey: crypto.randomUUID() },
    { headers: await csrfHeaders() })).data,
}
