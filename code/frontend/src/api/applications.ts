import { csrfHeaders, http } from "./http";
import type {
  ApplicationDetails,
  ApplicationSummary,
  AttachmentView,
  DraftWriteResult,
  HandledTask,
  Page,
  PendingTask,
  PublishedTemplate,
  ReimbursementDraftRequest,
  ReimbursementSourceOption,
  TravelCompanionOption,
  TravelDraftRequest,
} from "./types";
import { notificationsApi } from "./notifications";

export const attachmentsApi = {
  upload: async (file: File) => {
    const body = new FormData();
    body.append("file", file);
    return (
      await http.post<AttachmentView>("/attachments", body, {
        headers: await csrfHeaders(),
      })
    ).data;
  },
  download: async (id: number) =>
    (
      await http.get<Blob>(`/attachments/${id}/content`, {
        responseType: "blob",
      })
    ).data,
};

export const applicationsApi = {
  mine: async (
    page = 0,
    size = 20,
    filters?: {
      status?: string;
      applicationType?: string;
      keyword?: string;
      submittedFrom?: string;
      submittedTo?: string;
    },
  ) =>
    (
      await http.get<Page<ApplicationSummary>>("/applications/mine", {
        params: { page, size, ...filters },
      })
    ).data,
  completed: async (
    page = 0,
    size = 20,
    filters?: { status?: string; applicationType?: string; keyword?: string },
  ) =>
    (
      await http.get<Page<ApplicationSummary>>("/applications/completed", {
        params: { page, size, ...filters },
      })
    ).data,
  details: async (id: number) =>
    (await http.get<ApplicationDetails>(`/applications/${id}`)).data,
  templates: async () =>
    (await http.get<PublishedTemplate[]>("/applications/templates/published"))
      .data,
  createProcurement: async (body: unknown) =>
    (
      await http.post<DraftWriteResult>("/applications/procurement", body, {
        headers: await csrfHeaders(),
      })
    ).data,
  createCustom: async (body: unknown) =>
    (
      await http.post<DraftWriteResult>("/applications/custom", body, {
        headers: await csrfHeaders(),
      })
    ).data,
  createTravel: async (body: TravelDraftRequest) =>
    (
      await http.post<DraftWriteResult>("/applications/travel", body, {
        headers: await csrfHeaders(),
      })
    ).data,
  createReimbursement: async (body: ReimbursementDraftRequest) =>
    (
      await http.post<DraftWriteResult>("/applications/reimbursement", body, {
        headers: await csrfHeaders(),
      })
    ).data,
  updateProcurement: async (id: number, rowVersion: number, body: unknown) =>
    (
      await http.put<DraftWriteResult>(
        `/applications/${id}/procurement`,
        body,
        {
          params: { expectedDraftVersion: rowVersion },
          headers: await csrfHeaders(),
        },
      )
    ).data,
  updateCustom: async (id: number, rowVersion: number, body: unknown) =>
    (
      await http.put<DraftWriteResult>(`/applications/${id}/custom`, body, {
        params: { expectedDraftVersion: rowVersion },
        headers: await csrfHeaders(),
      })
    ).data,
  updateTravel: async (
    id: number,
    rowVersion: number,
    body: TravelDraftRequest,
  ) =>
    (
      await http.put<DraftWriteResult>(`/applications/${id}/travel`, body, {
        params: { expectedDraftVersion: rowVersion },
        headers: await csrfHeaders(),
      })
    ).data,
  updateReimbursement: async (
    id: number,
    rowVersion: number,
    body: ReimbursementDraftRequest,
  ) =>
    (
      await http.put<DraftWriteResult>(
        `/applications/${id}/reimbursement`,
        body,
        {
          params: { expectedDraftVersion: rowVersion },
          headers: await csrfHeaders(),
        },
      )
    ).data,
  reimbursementSources: async () =>
    (
      await http.get<ReimbursementSourceOption[]>(
        "/applications/reimbursement-sources",
      )
    ).data,
  travelCompanionOptions: async (keyword?: string) =>
    (
      await http.get<TravelCompanionOption[]>(
        "/applications/travel-companion-options",
        { params: { keyword: keyword || undefined } },
      )
    ).data,
  deleteDraft: async (id: number, rowVersion: number) =>
    (
      await http.delete(`/applications/${id}`, {
        params: { expectedDraftVersion: rowVersion },
        headers: await csrfHeaders(),
      })
    ).data,
  submit: async (id: number, rowVersion: number) => {
    const result = (
      await http.post(
        `/applications/${id}/submit`,
        {
          expectedDraftVersion: rowVersion,
          idempotencyKey: crypto.randomUUID(),
        },
        { headers: await csrfHeaders() },
      )
    ).data;
    void notificationsApi.refreshUnreadCount().catch(() => undefined);
    return result;
  },
  withdraw: async (id: number, rowVersion: number) => {
    const result = (
      await http.post(
        `/applications/${id}/withdraw`,
        {
          expectedApplicationVersion: rowVersion,
          idempotencyKey: crypto.randomUUID(),
        },
        { headers: await csrfHeaders() },
      )
    ).data;
    void notificationsApi.refreshUnreadCount().catch(() => undefined);
    return result;
  },
  copyToDraft: async (id: number) =>
    (
      await http.post<DraftWriteResult>(`/applications/${id}/copies`, null, {
        headers: await csrfHeaders(),
      })
    ).data,
  pending: async (
    page = 0,
    size = 20,
    filters?: {
      applicationType?: string;
      applicant?: string;
      keyword?: string;
      createdFrom?: string;
      createdTo?: string;
    },
  ) =>
    (
      await http.get<Page<PendingTask>>("/workflow/tasks/pending", {
        params: { page, size, ...filters },
      })
    ).data,
  completedTasks: async (
    page = 0,
    size = 20,
    filters?: {
      applicationType?: string;
      result?: string;
      keyword?: string;
      actedFrom?: string;
      actedTo?: string;
    },
  ) =>
    (
      await http.get<Page<HandledTask>>("/workflow/tasks/completed", {
        params: { page, size, ...filters },
      })
    ).data,
  act: async (taskId: number, action: "APPROVE" | "REJECT", comment: string) =>
    (
      await http.post(
        `/workflow/tasks/${taskId}/actions`,
        {
          action,
          comment: comment || null,
          idempotencyKey: crypto.randomUUID(),
        },
        { headers: await csrfHeaders() },
      )
    ).data,
};

export interface ReceiptOcrJob {
  id: number;
  attachmentId: number;
  status: string;
  extractedFields: Record<string, unknown>;
  confirmedFields: Record<string, unknown>;
  errorCode: string | null;
  requestedAt: string;
  recognizedAt: string | null;
  confirmedAt: string | null;
}
export interface ReceiptOcrConfirmation {
  receiptNo: string;
  invoiceDate: string | null;
  amount: string | null;
  invoiceCode: string | null;
  sellerName: string | null;
  buyerName: string | null;
}
export const receiptOcrApi = {
  request: async (applicationId: number, attachmentId: number) =>
    (
      await http.post<ReceiptOcrJob>(
        `/applications/${applicationId}/receipt-ocr/attachments/${attachmentId}`,
        null,
        { headers: await csrfHeaders() },
      )
    ).data,
  get: async (applicationId: number, jobId: number) =>
    (
      await http.get<ReceiptOcrJob>(
        `/applications/${applicationId}/receipt-ocr/${jobId}`,
      )
    ).data,
  confirm: async (
    applicationId: number,
    jobId: number,
    body: ReceiptOcrConfirmation,
  ) =>
    (
      await http.post<ReceiptOcrJob>(
        `/applications/${applicationId}/receipt-ocr/${jobId}/confirm`,
        body,
        { headers: await csrfHeaders() },
      )
    ).data,
  reject: async (applicationId: number, jobId: number) =>
    (
      await http.post<ReceiptOcrJob>(
        `/applications/${applicationId}/receipt-ocr/${jobId}/reject`,
        null,
        { headers: await csrfHeaders() },
      )
    ).data,
};
