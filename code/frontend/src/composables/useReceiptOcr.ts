import { reactive, type Ref } from "vue";
import {
  attachmentsApi,
  receiptOcrApi,
  type ReceiptOcrConfirmation,
  type ReceiptOcrJob,
} from "@/api/applications";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";

export interface ReceiptExpenseEditor {
  receiptNumbers: Record<number, string>;
}

export function useReceiptOcr(draftId: Readonly<Ref<number | undefined>>) {
  const jobs = reactive<Record<number, ReceiptOcrJob>>({});
  const reviews = reactive<Record<number, ReceiptOcrConfirmation>>({});

  async function recognize(attachmentId: number) {
    if (!draftId.value) {
      await showActionFeedback("请先保存报销草稿，再发起 OCR 识别。", {
        type: "warning",
      });
      return;
    }

    try {
      let job = await receiptOcrApi.request(draftId.value, attachmentId);
      jobs[attachmentId] = job;
      for (
        let attempt = 0;
        attempt < 20 && ["OCR_PENDING", "OCR_PROCESSING"].includes(job.status);
        attempt += 1
      ) {
        await new Promise((resolve) => window.setTimeout(resolve, 1_000));
        job = await receiptOcrApi.get(draftId.value, job.id);
        jobs[attachmentId] = job;
      }

      if (job.status === "OCR_REVIEW_REQUIRED") {
        const text = (key: string) =>
          typeof job.extractedFields[key] === "string"
            ? String(job.extractedFields[key])
            : "";
        reviews[attachmentId] = {
          receiptNo: text("receiptNo"),
          invoiceDate: text("invoiceDate") || null,
          amount: text("amount") || null,
          invoiceCode: text("invoiceCode") || null,
          sellerName: text("sellerName") || null,
          buyerName: text("buyerName") || null,
        };
        await showActionFeedback("OCR 识别完成，请对照原票据核对全部字段。");
      } else if (job.status === "OCR_FAILED") {
        await showActionFeedback("OCR 识别失败，仍可手工填写票据号码。", {
          type: "warning",
        });
      }
    } catch (error) {
      await showActionFeedback(readableHttpError(error), { type: "error" });
    }
  }

  async function confirm(expense: ReceiptExpenseEditor, attachmentId: number) {
    const job = jobs[attachmentId];
    if (!draftId.value || !job) return;

    const review = reviews[attachmentId];
    const receiptNo = (
      review?.receiptNo ||
      expense.receiptNumbers[attachmentId] ||
      ""
    ).trim();
    if (!receiptNo) {
      await showActionFeedback("请填写或核对票据号码。", { type: "warning" });
      return;
    }

    try {
      const body: ReceiptOcrConfirmation = {
        receiptNo,
        invoiceDate: review?.invoiceDate || null,
        amount: review?.amount || null,
        invoiceCode: review?.invoiceCode || null,
        sellerName: review?.sellerName || null,
        buyerName: review?.buyerName || null,
      };
      jobs[attachmentId] = await receiptOcrApi.confirm(
        draftId.value,
        job.id,
        body,
      );
      expense.receiptNumbers[attachmentId] = receiptNo;
      await showActionFeedback("OCR 字段已人工核对并确认。");
    } catch (error) {
      await showActionFeedback(readableHttpError(error), { type: "error" });
    }
  }

  async function reject(attachmentId: number) {
    const job = jobs[attachmentId];
    if (!draftId.value || !job) return;
    const approved = await confirmAction(
      "确认拒绝本次 OCR 结果？拒绝后可重新识别或手工填写。",
      "拒绝 OCR 结果",
    );
    if (!approved) return;

    try {
      jobs[attachmentId] = await receiptOcrApi.reject(draftId.value, job.id);
      delete reviews[attachmentId];
      await showActionFeedback("已拒绝本次 OCR 结果。");
    } catch (error) {
      await showActionFeedback(readableHttpError(error), { type: "error" });
    }
  }

  async function view(attachmentId: number) {
    try {
      const blob = await attachmentsApi.download(attachmentId);
      const url = URL.createObjectURL(blob);
      window.open(url, "_blank", "noopener,noreferrer");
      window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
    } catch (error) {
      await showActionFeedback(readableHttpError(error), { type: "error" });
    }
  }

  return { jobs, reviews, recognize, confirm, reject, view };
}
